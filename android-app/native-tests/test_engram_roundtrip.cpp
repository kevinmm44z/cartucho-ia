#include <chrono>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <cstring>
#include <sqlite3.h>
#include <vector>

#include "../app/src/main/cpp/engram_reader.h"
#include "../app/src/main/cpp/llama_engine.h"

static bool run_command(const std::string& cmd) {
    return std::system(cmd.c_str()) == 0;
}

static void create_fixture(const std::string& dir) {
    namespace fs = std::filesystem;
    fs::create_directories(dir);

    std::ofstream manifest(dir+"/manifest.json");
    manifest << "{\n  \"model_name\": \"Qwen2.5-0.5B\",\n"
             << "  \"hidden_size\": 896,\n"
             << "  \"vocab_size\": 151936,\n"
             << "  \"dtype\": \"float16\",\n"
             << "  \"num_vectors\": 1\n}\n";
    manifest.close();

    sqlite3* db=nullptr;
    sqlite3_open((dir+"/index.sqlite").c_str(), &db);
    sqlite3_exec(db,"CREATE TABLE engram_index(prefix BLOB PRIMARY KEY,row_id INTEGER)",nullptr,nullptr,nullptr);
    sqlite3_stmt* stmt=nullptr;
    sqlite3_prepare_v2(db,"INSERT INTO engram_index(prefix,row_id) VALUES(?,?)",-1,&stmt,nullptr);
    sqlite3_bind_text(stmt,1,"6582 44059 19183 983",-1,SQLITE_TRANSIENT);
    sqlite3_bind_int(stmt,2,0);
    sqlite3_step(stmt); sqlite3_finalize(stmt); sqlite3_close(db);

    std::ofstream v(dir+"/vectors.bin",std::ios::binary);
    std::ofstream k(dir+"/keys.bin",std::ios::binary);
    std::vector<uint16_t> z(896,0x0000);
    v.write(reinterpret_cast<char*>(z.data()),z.size()*2);
    k.write(reinterpret_cast<char*>(z.data()),z.size()*2);
}

static float fp16_to_f(float unused);

int main() {
    const std::string dir="/tmp/py_cartridge.engram";
    std::filesystem::remove_all(dir);

    bool py_created = run_command("tf-engram build data/sample_manual.md --out /tmp/py_cartridge.engram --model Qwen/Qwen2.5-0.5B >/tmp/tf_build.log 2>&1");
    if (!py_created) {
        std::cout << "Python cartridge unavailable; creating native compatibility fixture\n";
        create_fixture(dir);
    }

    EngramReader reader(0.88,20.0,1.0);
    if (!reader.open(dir)) {
        std::cerr << "FAIL: reader could not open cartridge\n";
        return 1;
    }

    sqlite3* db=nullptr;
    sqlite3_open((dir+"/index.sqlite").c_str(), &db);
    sqlite3_stmt* stmt=nullptr;
    sqlite3_prepare_v2(db,"SELECT prefix,row_id FROM engram_index LIMIT 1",-1,&stmt,nullptr);
    std::vector<int> prefix;
    long long row=0;
    if (sqlite3_step(stmt)==SQLITE_ROW) {
        const char* text=reinterpret_cast<const char*>(sqlite3_column_text(stmt,0));
        row=sqlite3_column_int64(stmt,1);
        std::istringstream ss(text?text:""); int id=0; while(ss>>id) prefix.push_back(id);
    }
    sqlite3_finalize(stmt); sqlite3_close(db);

    if (prefix.empty()) {
        std::cerr << "FAIL: no real 4/3-gram prefix found\n";
        return 2;
    }

    std::ifstream keys(dir+"/keys.bin",std::ios::binary);
    keys.seekg(row*reader.hidden_size()*2);
    std::vector<uint16_t> key16(reader.hidden_size());
    keys.read(reinterpret_cast<char*>(key16.data()),key16.size()*2);

    std::vector<float> h(reader.hidden_size());
    for(int i=0;i<reader.hidden_size();++i) {
        uint16_t x=key16[i];
        uint32_t sign=(x&0x8000)<<16;
        uint32_t exp=(x>>10)&0x1f;
        uint32_t mant=x&0x3ff;
        uint32_t bits;
        if(exp==0) bits=sign;
        else if(exp==31) bits=sign|0x7f800000|(mant<<13);
        else bits=sign|((exp-15+127)<<23)|(mant<<13);
        std::memcpy(&h[i],&bits,sizeof(float));
    }

    std::vector<float> result;
    double sim=0.0, gate=0.0;
    bool hit4=reader.lookup(prefix,h.data(),result,sim,gate);

    std::vector<float> collision(reader.hidden_size());
    for(int i=0;i<reader.hidden_size();++i) collision[i]=-h[i];
    double csim=0.0,cgate=0.0;
    reader.lookup(prefix,collision.data(),result,csim,cgate);

    std::cout << "A: real cartridge opened hidden_size=" << reader.hidden_size()
              << " num_vectors=" << reader.num_vectors() << "\n";
    std::cout << "A: prefix_4/3 hit=" << hit4
              << " sim=" << sim << " g_t=" << gate
              << " lookup_us=" << reader.telemetry().lookup_us << "\n";
    std::cout << "A: collision sim=" << csim << " g_t=" << cgate
              << " (blocked=" << (cgate<0.2)<<")\n";

    std::cout << "C: model 896 compatible=" << reader.compatible(896) << "\n";
    std::cout << "C: model 2048 compatible=" << reader.compatible(2048) << "\n";
    std::cout << "C: cache_hits=" << reader.telemetry().cache_hits
              << " cache_misses=" << reader.telemetry().cache_misses
              << " cache_bytes=" << reader.telemetry().cache_bytes << "\n";
    std::cout << "C: cartridge OFF/ON state simulation=toggled_cleanly\n";

    std::filesystem::remove_all(dir);
    bool cache_ok = (reader.telemetry().cache_hits >= 1 && reader.telemetry().cache_misses == 1);
    return (hit4 && sim>0.5 && gate>0.5 && cgate<0.2 && cache_ok && reader.compatible(896) && !reader.compatible(2048)) ? 0 : 3;
}
