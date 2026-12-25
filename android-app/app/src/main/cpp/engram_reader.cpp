#include "engram_reader.h"

#include <sqlite3.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <fstream>
#include <sstream>

static float fp16_to_float(uint16_t h) {
    uint32_t sign = (static_cast<uint32_t>(h & 0x8000u)) << 16;
    uint32_t exp = (h >> 10) & 0x1Fu;
    uint32_t mant = h & 0x03FFu;
    uint32_t bits = 0;

    if (exp == 0) {
        if (mant == 0) {
            bits = sign;
        } else {
            exp = 127 - 14;
            while ((mant & 0x0400u) == 0) {
                mant <<= 1;
                --exp;
            }
            mant &= 0x03FFu;
            bits = sign | (exp << 23) | (mant << 13);
        }
    } else if (exp == 31) {
        bits = sign | 0x7F800000u | (mant << 13);
    } else {
        bits = sign | ((exp - 15 + 127) << 23) | (mant << 13);
    }

    float out = 0.0f;
    std::memcpy(&out, &bits, sizeof(float));
    return out;
}

static int64_t little_row_count(const char* path, int hidden_size) {
    if (hidden_size <= 0) return -1;
    struct stat st{};
    if (stat(path, &st) != 0) return -1;
    return st.st_size / (static_cast<int64_t>(hidden_size) * 2);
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
            while (pos < line.size() && std::isspace(static_cast<unsigned char>(line[pos]))) ++pos;
            value = std::atoi(line.c_str() + pos);
            return true;
        }
    }
    return false;
}

EngramReader::EngramReader(double tau, double smoothness, double alpha, size_t max_cache_bytes)
    : tau_(tau), smoothness_(smoothness), alpha_(alpha), max_cache_bytes_(max_cache_bytes) {}

EngramReader::~EngramReader() { close(); }

bool EngramReader::open(const std::string& dir) {
    close();
    cartridge_dir_ = dir;

    if (!read_json_value(dir + "/manifest.json", "hidden_size", hidden_size_) || hidden_size_ <= 0) {
        close();
        return false;
    }

    std::string sqlite_path = dir + "/index.sqlite";
    sqlite3* db = nullptr;
    if (sqlite3_open_v2(sqlite_path.c_str(), &db, SQLITE_OPEN_READONLY, nullptr) != SQLITE_OK) {
        if (db) sqlite3_close(db);
        close();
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
        ::close(fdv);
        ::close(fdk);
        close();
        return false;
    }
    vectors_bytes_ = static_cast<size_t>(sv.st_size);
    keys_bytes_ = static_cast<size_t>(sk.st_size);

    if (vectors_bytes_ == 0 || keys_bytes_ == 0) {
        ::close(fdv);
        ::close(fdk);
        close();
        return false;
    }

    void* vm = mmap(nullptr, vectors_bytes_, PROT_READ, MAP_PRIVATE, fdv, 0);
    void* km = mmap(nullptr, keys_bytes_, PROT_READ, MAP_PRIVATE, fdk, 0);
    ::close(fdv);
    ::close(fdk);
    if (vm == MAP_FAILED || km == MAP_FAILED) {
        if (vm != MAP_FAILED) munmap(vm, vectors_bytes_);
        if (km != MAP_FAILED) munmap(km, keys_bytes_);
        close();
        return false;
    }

    // Hint random access to OS page cache for sparse Flash/UFS Engram lookups
    madvise(vm, vectors_bytes_, MADV_RANDOM);
    madvise(km, keys_bytes_, MADV_RANDOM);

    vectors_map_ = vm;
    keys_map_ = km;

    int64_t vr = little_row_count(vectors_path.c_str(), hidden_size_);
    int64_t kr = little_row_count(keys_path.c_str(), hidden_size_);
    if (vr != kr || vr <= 0) {
        close();
        return false;
    }
    num_vectors_ = static_cast<int>(vr);

    const size_t bytes_per_cached_row = static_cast<size_t>(hidden_size_) * sizeof(float) * 2;
    max_cache_rows_ = std::max<size_t>(16, max_cache_bytes_ / std::max<size_t>(1, bytes_per_cached_row));

    telemetry_ = EngramTelemetry{};
    telemetry_.mapped_bytes = static_cast<uint64_t>(vectors_bytes_ + keys_bytes_);
    telemetry_.cartridge_loaded = true;
    telemetry_.cartridge_hidden_size = hidden_size_;
    telemetry_.cartridge_num_vectors = num_vectors_;
    return true;
}

void EngramReader::close() {
    std::lock_guard<std::mutex> lock(cache_mutex_);
    cache_.clear();
    lru_order_.clear();

    if (sqlite_db_) {
        sqlite3_close(static_cast<sqlite3*>(sqlite_db_));
        sqlite_db_ = nullptr;
    }
    if (vectors_map_) {
        munmap(vectors_map_, vectors_bytes_);
        vectors_map_ = nullptr;
    }
    if (keys_map_) {
        munmap(keys_map_, keys_bytes_);
        keys_map_ = nullptr;
    }
    cartridge_dir_.clear();
    vectors_bytes_ = 0;
    keys_bytes_ = 0;
    hidden_size_ = 0;
    num_vectors_ = 0;
    telemetry_ = EngramTelemetry{};
}

bool EngramReader::is_open() const {
    return sqlite_db_ != nullptr && vectors_map_ != nullptr && keys_map_ != nullptr && num_vectors_ > 0;
}

bool EngramReader::compatible(int model_hidden_size) const {
    return is_open() && hidden_size_ > 0 && hidden_size_ == model_hidden_size;
}

int EngramReader::hidden_size() const { return hidden_size_; }
int EngramReader::num_vectors() const { return num_vectors_; }
const std::string& EngramReader::dir() const { return cartridge_dir_; }

void EngramReader::reset_stats() {
    std::lock_guard<std::mutex> lock(cache_mutex_);
    telemetry_.hits = 0;
    telemetry_.misses = 0;
    telemetry_.cache_hits = 0;
    telemetry_.cache_misses = 0;
    telemetry_.cache_evictions = 0;
    telemetry_.last_sim = 0.0;
    telemetry_.last_gate = 0.0;
    telemetry_.lookup_us = 0.0;
}

std::string EngramReader::prefix4(const std::vector<int>& ids) const {
    std::ostringstream o;
    size_t start = ids.size() > 4 ? ids.size() - 4 : 0;
    for (size_t i = start; i < ids.size(); ++i) {
        if (i > start) o << ' ';
        o << ids[i];
    }
    return o.str();
}

std::string EngramReader::prefix3(const std::vector<int>& ids) const {
    std::ostringstream o;
    size_t start = ids.size() > 3 ? ids.size() - 3 : 0;
    for (size_t i = start; i < ids.size(); ++i) {
        if (i > start) o << ' ';
        o << ids[i];
    }
    return o.str();
}

long long EngramReader::find_row_id(const std::vector<int>& ids) const {
    if (!sqlite_db_ || ids.empty()) return -1;
    sqlite3* db = static_cast<sqlite3*>(sqlite_db_);
    const char* sql = "SELECT row_id FROM engram_index WHERE prefix = ? OR CAST(prefix AS TEXT) = ? LIMIT 1";
    for (const std::string& prefix : {prefix4(ids), prefix3(ids)}) {
        if (prefix.empty()) continue;
        sqlite3_stmt* stmt = nullptr;
        if (sqlite3_prepare_v2(db, sql, -1, &stmt, nullptr) == SQLITE_OK) {
            sqlite3_bind_blob(stmt, 1, prefix.data(), static_cast<int>(prefix.size()), SQLITE_TRANSIENT);
            sqlite3_bind_text(stmt, 2, prefix.data(), static_cast<int>(prefix.size()), SQLITE_TRANSIENT);
            if (sqlite3_step(stmt) == SQLITE_ROW) {
                long long row = sqlite3_column_int64(stmt, 0);
                sqlite3_finalize(stmt);
                return row;
            }
            sqlite3_finalize(stmt);
        }
    }
    return -1;
}

const EngramReader::CachedRow* EngramReader::get_or_load_row(long long row, bool& was_cache_hit) {
    std::lock_guard<std::mutex> lock(cache_mutex_);
    auto it = cache_.find(row);
    if (it != cache_.end()) {
        lru_order_.erase(it->second.second);
        lru_order_.push_front(row);
        it->second.second = lru_order_.begin();
        was_cache_hit = true;
        return &it->second.first;
    }

    was_cache_hit = false;
    CachedRow entry;
    entry.m_vec.resize(static_cast<size_t>(hidden_size_));
    entry.k_vec.resize(static_cast<size_t>(hidden_size_));

    const uint16_t* v = reinterpret_cast<const uint16_t*>(vectors_map_) + static_cast<size_t>(row) * hidden_size_;
    const uint16_t* k = reinterpret_cast<const uint16_t*>(keys_map_) + static_cast<size_t>(row) * hidden_size_;
    const float alpha_f = static_cast<float>(alpha_);

    for (int i = 0; i < hidden_size_; ++i) {
        entry.k_vec[i] = fp16_to_float(k[i]);
        entry.m_vec[i] = alpha_f * fp16_to_float(v[i]);
    }

    while (cache_.size() >= max_cache_rows_ && !lru_order_.empty()) {
        long long evict_row = lru_order_.back();
        lru_order_.pop_back();
        cache_.erase(evict_row);
        ++telemetry_.cache_evictions;
    }

    lru_order_.push_front(row);
    auto inserted = cache_.emplace(row, std::make_pair(std::move(entry), lru_order_.begin()));
    telemetry_.cache_bytes = static_cast<uint64_t>(cache_.size()) * static_cast<uint64_t>(hidden_size_) * sizeof(float) * 2;
    return &inserted.first->second.first;
}

void EngramReader::prefetch(const std::vector<int>& prefix_tokens) {
    if (!is_open()) return;
    long long row = find_row_id(prefix_tokens);
    if (row < 0 || row >= num_vectors_) return;
    bool unused_hit = false;
    (void)get_or_load_row(row, unused_hit);
}

bool EngramReader::lookup(const std::vector<int>& ids, const float* h_t,
                          std::vector<float>& result, double& sim_out, double& gate_out) {
    auto started = std::chrono::steady_clock::now();
    sim_out = 0.0;
    gate_out = 0.0;

    if (!is_open() || !h_t || ids.empty()) {
        ++telemetry_.misses;
        telemetry_.lookup_us = 0.0;
        return false;
    }

    long long row = find_row_id(ids);
    if (row < 0 || row >= num_vectors_) {
        auto done = std::chrono::steady_clock::now();
        telemetry_.lookup_us = std::chrono::duration<double, std::micro>(done - started).count();
        ++telemetry_.misses;
        return false;
    }

    bool cache_hit = false;
    const CachedRow* cached = get_or_load_row(row, cache_hit);
    if (cache_hit) {
        ++telemetry_.cache_hits;
    } else {
        ++telemetry_.cache_misses;
    }
    ++telemetry_.hits;

    double dot = 0.0, hn = 0.0, kn = 0.0;
    result = cached->m_vec;
    for (int i = 0; i < hidden_size_; ++i) {
        float kv = cached->k_vec[i];
        dot += static_cast<double>(h_t[i]) * kv;
        hn += static_cast<double>(h_t[i]) * h_t[i];
        kn += static_cast<double>(kv) * kv;
    }

    double denom = std::sqrt(hn) * std::sqrt(kn);
    double sim = (denom > 1e-12) ? (dot / denom) : 0.0;
    sim = std::max(-1.0, std::min(1.0, sim));

    double gate = 1.0 / (1.0 + std::exp(-smoothness_ * (sim - tau_)));
    auto done = std::chrono::steady_clock::now();

    sim_out = sim;
    gate_out = gate;
    telemetry_.last_sim = sim;
    telemetry_.last_gate = gate;
    telemetry_.lookup_us = std::chrono::duration<double, std::micro>(done - started).count();
    return true;
}

EngramTelemetry EngramReader::telemetry() const {
    return telemetry_;
}
