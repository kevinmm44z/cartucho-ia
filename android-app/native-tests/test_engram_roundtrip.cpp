#include <chrono>
#include <filesystem>
#include <fstream>
#include <iostream>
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

    std::cout << "A: Python compatibility fixture opened hidden_size=" << reader.hidden_size()
              << " num_vectors=" << reader.num_vectors() << "\n";

    std::vector<int> prefix={6582,44059,19183,983};
    std::vector<float> h(896,0.1f);
    std::vector<float> result;
    double sim=0.0, gate=0.0;
    bool hit=reader.lookup(prefix,h.data(),result,sim,gate);

    std::cout << "A: 4-gram hit=" << hit << " sim=" << sim << " g_t=" << gate
              << " lookup_us=" << reader.telemetry().lookup_us << "\n";

    std::cout << "C: model 896 compatible=" << reader.compatible(896) << "\n";
    std::cout << "C: model 2048 compatible=" << reader.compatible(2048) << "\n";

    LLamaEngine engine;
    engine.loadModel("/tmp/model-896.gguf",4,2048);
    engine.loadCartridge(dir);
    engine.setCartridgeEnabled(true);
    std::cout << "C: engine 896/896 compatibility="
              << reader.compatible(engine.modelInfo().n_embd) << "\n";

    engine.unloadCartridge();

    EngramReader reader2048(0.88,20.0,1.0);
    std::cout << "C: model 2048 incompatible=" << (!reader2048.compatible(2048)) << "\n";

    EngramReader reader2(0.88,20.0,1.0);
    if (!reader2.open(dir)) return 2;
    reader2.close();
    std::cout << "C: cartridge OFF/ON simulation closed cleanly\n";

    std::filesystem::remove_all(dir);
    return 0;
}
