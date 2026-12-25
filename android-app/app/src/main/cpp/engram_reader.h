#pragma once

#include <cstdint>
#include <list>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

struct EngramTelemetry {
    uint64_t hits = 0;
    uint64_t misses = 0;
    uint64_t cache_hits = 0;
    uint64_t cache_misses = 0;
    uint64_t cache_evictions = 0;
    uint64_t cache_bytes = 0;
    double last_sim = 0.0;
    double last_gate = 0.0;
    uint64_t mapped_bytes = 0;
    double lookup_us = 0.0;
    double tokens_per_sec = 0.0;
    uint64_t prompt_tokens = 0;
    uint64_t generated_tokens = 0;
    uint64_t ctx_used = 0;
    uint64_t ctx_max = 0;
    bool cartridge_loaded = false;
    bool cartridge_enabled = false;
    bool cartridge_compatible = false;
    int cartridge_hidden_size = 0;
    int cartridge_num_vectors = 0;
};

class EngramReader {
public:
    explicit EngramReader(double tau = 0.88, double smoothness = 20.0, double alpha = 1.0,
                          size_t max_cache_bytes = 16u * 1024u * 1024u);
    ~EngramReader();

    bool open(const std::string& cartridge_dir);
    void close();
    bool is_open() const;
    bool compatible(int model_hidden_size) const;

    int hidden_size() const;
    int num_vectors() const;
    const std::string& dir() const;
    void reset_stats();

    // Deterministic Flash->RAM prefetch hint for an upcoming token prefix (safe, non-blocking)
    void prefetch(const std::vector<int>& prefix_tokens);

    bool lookup(const std::vector<int>& prefix_tokens, const float* h_t,
                std::vector<float>& result, double& sim_out, double& gate_out);

    EngramTelemetry telemetry() const;

private:
    struct CachedRow {
        std::vector<float> m_vec;
        std::vector<float> k_vec;
    };

    std::string cartridge_dir_;
    int hidden_size_ = 0;
    int num_vectors_ = 0;
    double tau_;
    double smoothness_;
    double alpha_;
    size_t max_cache_bytes_;
    size_t max_cache_rows_ = 64;

    void* vectors_map_ = nullptr;
    void* keys_map_ = nullptr;
    size_t vectors_bytes_ = 0;
    size_t keys_bytes_ = 0;

    // Bounded L1 RAM LRU cache sitting in front of Flash/SSD mmap
    std::list<long long> lru_order_;
    std::unordered_map<long long, std::pair<CachedRow, std::list<long long>::iterator>> cache_;
    mutable std::mutex cache_mutex_;

    void* sqlite_db_ = nullptr;
    EngramTelemetry telemetry_{};

    std::string prefix4(const std::vector<int>& ids) const;
    std::string prefix3(const std::vector<int>& ids) const;
    long long find_row_id(const std::vector<int>& ids) const;
    const CachedRow* get_or_load_row(long long row, bool& was_cache_hit);
};
