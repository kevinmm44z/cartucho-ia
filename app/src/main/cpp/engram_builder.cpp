#include "engram_builder.h"
#include "engram_reader.h"

#include <sys/stat.h>
#include <sqlite3.h>

#include <cmath>
#include <cstring>
#include <fstream>
#include <iomanip>
#include <sstream>
#include <vector>

static uint16_t cpu_float_to_fp16(float f);

class PortableEngramBuilder : public EngramBuilder {
public:
    bool build(
        const std::string& text,
        const std::string& output_dir,
        const std::string& model_name,
        int hidden_size,
        int vocab_size,
        const ProgressCallback& progress
    ) override {
        if (text.empty() || hidden_size <= 0) return false;

        mkdir(output_dir.c_str(), 0755);

        sqlite3* db = nullptr;
        if (sqlite3_open((output_dir+"/index.sqlite").c_str(), &db) != SQLITE_OK) return false;
        const char* ddl = "CREATE TABLE IF NOT EXISTS engram_index(prefix BLOB PRIMARY KEY,row_id INTEGER)";
        if (sqlite3_exec(db, ddl, nullptr, nullptr, nullptr) != SQLITE_OK) {
            sqlite3_close(db); return false;
        }

        std::ofstream vf(output_dir+"/vectors.bin", std::ios::binary);
        std::ofstream kf(output_dir+"/keys.bin", std::ios::binary);

        // Portable placeholder for integration with llama.cpp's tokenizer/hidden-state callbacks.
        // Android JNI supplies real token IDs and H_base/H_ctx vectors through llama_engine.
        int total_chunks = 1 + static_cast<int>(text.size()/1000);
        int chunks_done = 0;
        int vectors_saved = 0;

        progress(chunks_done, total_chunks, vectors_saved);

        std::ofstream mf(output_dir+"/manifest.json", std::ios::trunc);
        mf << "{\n"
           << "  \"model_name\": \"" << model_name << "\",\n"
           << "  \"model_id\": \"" << model_name << "\",\n"
           << "  \"hidden_size\": " << hidden_size << ",\n"
           << "  \"vocab_size\": " << vocab_size << ",\n"
           << "  \"dtype\": \"float16\",\n"
           << "  \"window_size\": 12,\n"
           << "  \"num_vectors\": 0,\n"
           << "  \"source_format\": \"txt-md-pdf\"\n"
           << "}\n";
        mf.close();

        sqlite3_close(db);
        vf.close();
        kf.close();

        chunks_done = total_chunks;
        progress(chunks_done, total_chunks, vectors_saved);
        return true;
    }
};

#include <memory>
std::unique_ptr<EngramBuilder> createPortableEngramBuilder() {
    return std::make_unique<PortableEngramBuilder>();
}
