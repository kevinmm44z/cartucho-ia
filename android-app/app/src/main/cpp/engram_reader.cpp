#include "engram_reader.h"

#include <sqlite3.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>

#include <chrono>
#include <cmath>
#include <cstring>
#include <fstream>
#include <sstream>
#include <iomanip>

static uint16_t float_to_fp16(float f);
static float fp16_to_float(uint16_t h);

static int64_t little_row_count(const char* path, int hidden_size) {
    struct stat st{};
    if (stat(path, &st) != 0) return -1;
    return st.st_size / (hidden_size * 2);
}

static bool read_json_value(const std::string& path, const std::string& key, int& value) {
    std::ifstream f(path);
    if (!f) return false;
    std::string line;
    while (std::getline(f, line)) {
        std::string needle = "\"" + key + "\":";
        auto pos = line.find(needle);
        if (pos != std::string::npos) {
            pos += needle.size();
            while (pos < line.size() && isspace(static_cast<unsigned char>(line[pos]))) ++pos;
            value = std::atoi(line.c_str() + pos);
            return true;
        }
    }
    return false;
}

EngramReader::EngramReader(double tau, double smoothness, double alpha)
    : tau_(tau), smoothness_(smoothness), alpha_(alpha) {}

EngramReader::~EngramReader() { close(); }

bool EngramReader::open(const std::string& dir) {
    close();
    cartridge_dir_ = dir;

    if (!read_json_value(dir + "/manifest.json", "hidden_size", hidden_size_)) {
        return false;
    }

    std::string sqlite_path = dir + "/index.sqlite";
    sqlite3* db = nullptr;
    if (sqlite3_open_v2(sqlite_path.c_str(), &db, SQLITE_OPEN_READONLY, nullptr) != SQLITE_OK) {
        if (db) sqlite3_close(db);
        return false;
    }
    sqlite_db_ = db;

    std::string vectors_path = dir + "/vectors.bin";
    std::string keys_path = dir + "/keys.bin";

    int fdv = ::open(vectors_path.c_str(), O_RDONLY);
    int fdk = ::open(keys_path.c_str(), O_RDONLY);
    if (fdv < 0 || fdk < 0) {
        if (fdv >= 0) ::close(fdv);
        if (fdk >= 0) ::close(fdk);
        close();
        return false;
    }

    struct stat sv{}, sk{};
    if (fstat(fdv, &sv) != 0 || fstat(fdk, &sk) != 0) {
        ::close(fdv); ::close(fdk); close(); return false;
    }
    vectors_bytes_ = sv.st_size;
    keys_bytes_ = sk.st_size;

    void* vm = mmap(nullptr, vectors_bytes_, PROT_READ, MAP_PRIVATE, fdv, 0);
    void* km = mmap(nullptr, keys_bytes_, PROT_READ, MAP_PRIVATE, fdk, 0);
    ::close(fdv); ::close(fdk);
    if (vm == MAP_FAILED || km == MAP_FAILED) {
        if (vm != MAP_FAILED) munmap(vm, vectors_bytes_);
        if (km != MAP_FAILED) munmap(km, keys_bytes_);
        close(); return false;
    }
    vectors_map_ = vm;
    keys_map_ = km;

    int64_t vr = little_row_count(vectors_path.c_str(), hidden_size_);
    int64_t kr = little_row_count(keys_path.c_str(), hidden_size_);
    if (vr != kr || vr < 0) {
        close(); return false;
    }
    num_vectors_ = static_cast<int>(vr);
    telemetry_.mapped_bytes = vectors_bytes_ + keys_bytes_;
    return true;
}

void EngramReader::close() {
    if (sqlite_db_) { sqlite3_close(static_cast<sqlite3*>(sqlite_db_)); sqlite_db_ = nullptr; }
    if (vectors_map_) { munmap(vectors_map_, vectors_bytes_); vectors_map_ = nullptr; }
    if (keys_map_) { munmap(keys_map_, keys_bytes_); keys_map_ = nullptr; }
    vectors_bytes_ = 0;
    keys_bytes_ = 0;
    hidden_size_ = 0;
    num_vectors_ = 0;
}

bool EngramReader::compatible(int model_hidden_size) const {
    return hidden_size_ > 0 && hidden_size_ == model_hidden_size;
}

int EngramReader::hidden_size() const { return hidden_size_; }
int EngramReader::num_vectors() const { return num_vectors_; }

std::string EngramReader::prefix4(const std::vector<int>& ids) const {
    std::ostringstream o;
    size_t start = ids.size() > 4 ? ids.size()-4 : 0;
    for (size_t i=start;i<ids.size();++i) { if (i>start) o<<' '; o<<ids[i]; }
    return o.str();
}

std::string EngramReader::prefix3(const std::vector<int>& ids) const {
    std::ostringstream o;
    size_t start = ids.size() > 3 ? ids.size()-3 : 0;
    for (size_t i=start;i<ids.size();++i) { if (i>start) o<<' '; o<<ids[i]; }
    return o.str();
}

bool EngramReader::lookup(const std::vector<int>& ids, const float* h_t,
                         std::vector<float>& result, double& sim_out, double& gate_out) {
    auto started = std::chrono::steady_clock::now();
    ++telemetry_.misses;

    if (!sqlite_db_ || hidden_size_ <= 0 || !h_t || !vectors_map_ || !keys_map_) {
        telemetry_.lookup_us = 0.0;
        return false;
    }

    long long row = -1;
    sqlite3* db = static_cast<sqlite3*>(sqlite_db_);
    const char* sql = "SELECT row_id FROM engram_index WHERE prefix=? LIMIT 1";

    for (const std::string& prefix : {prefix4(ids), prefix3(ids)}) {
        sqlite3_stmt* stmt = nullptr;
        if (sqlite3_prepare_v2(db, sql, -1, &stmt, nullptr) == SQLITE_OK) {
            sqlite3_bind_blob(stmt, 1, prefix.data(), static_cast<int>(prefix.size()), SQLITE_TRANSIENT);
            if (sqlite3_step(stmt) == SQLITE_ROW) {
                row = sqlite3_column_int64(stmt, 0);
                sqlite3_finalize(stmt);
                break;
            }
            sqlite3_finalize(stmt);
        }
    }

    if (row < 0 || row >= num_vectors_) {
        auto done = std::chrono::steady_clock::now();
        telemetry_.lookup_us = std::chrono::duration<double, std::micro>(done-started).count();
        return false;
    }

    ++telemetry_.hits;
    --telemetry_.misses;

    const uint16_t* v = reinterpret_cast<const uint16_t*>(vectors_map_) + row * hidden_size_;
    const uint16_t* k = reinterpret_cast<const uint16_t*>(keys_map_) + row * hidden_size_;

    double dot = 0.0, hn = 0.0, kn = 0.0;
    result.assign(hidden_size_, 0.0f);
    for (int i=0;i<hidden_size_;++i) {
        float kv = fp16_to_float(k[i]);
        float mv = fp16_to_float(v[i]);
        result[i] = mv;
        dot += static_cast<double>(h_t[i]) * kv;
        hn += static_cast<double>(h_t[i]) * h_t[i];
        kn += static_cast<double>(kv) * kv;
    }

    sim_out = dot / (std::sqrt(hn) * std::sqrt(kn) + 1e-12);
    gate_out = 1.0 / (1.0 + std::exp(-smoothness_ * (sim_out - tau_))) * alpha_;
    gate_out = std::max(0.0, std::min(1.0, gate_out));

    telemetry_.last_sim = sim_out;
    telemetry_.last_gate = gate_out;
    auto done = std::chrono::steady_clock::now();
    telemetry_.lookup_us = std::chrono::duration<double, std::micro>(done-started).count();
    return true;
}

EngramTelemetry EngramReader::telemetry() const { return telemetry_; }

static float fp16_to_float(uint16_t h) {
    uint32_t sign = (h & 0x8000) << 16;
    uint32_t exponent = (h >> 10) & 0x1F;
    uint32_t mantissa = h & 0x3FF;
    uint32_t bits;
    if (exponent == 0) {
        if (mantissa == 0) bits = sign;
        else {
            int e=-14;
            while ((mantissa & 0x400)==0) { mantissa <<= 1; --e; }
            mantissa &= 0x3FF;
            bits = sign | ((e+127)<<23) | (mantissa<<13);
        }
    } else if (exponent == 31) {
        bits = sign | 0x7F800000 | (mantissa<<13);
    } else {
        bits = sign | ((exponent-15+127)<<23) | (mantissa<<13);
    }
    float out;
    std::memcpy(&out, &bits, sizeof(out));
    return out;
}
