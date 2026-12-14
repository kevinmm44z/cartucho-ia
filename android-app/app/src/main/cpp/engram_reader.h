#pragma once

#include <cstdint>
#include <string>
#include <vector>
#include <unordered_map>

struct EngramTelemetry {
    uint64_t hits = 0;
    uint64_t misses = 0;
    double last_sim = 0.0;
    double last_gate = 0.0;
    uint64_t mapped_bytes = 0;
    double lookup_us = 0.0;
};

class EngramReader {
public:
    explicit EngramReader(double tau = 0.88, double smoothness = 20.0, double alpha = 1.0);
    ~EngramReader();

    bool open(const std::string& cartridge_dir);
    void close();
    bool compatible(int model_hidden_size) const;

    int hidden_size() const;
    int num_vectors() const;

    bool lookup(const std::vector<int>& prefix_tokens, const float* h_t,
                std::vector<float>& result, double& sim_out, double& gate_out);

    EngramTelemetry telemetry() const;

private:
    std::string cartridge_dir_;
    int hidden_size_ = 0;
    int num_vectors_ = 0;
    double tau_;
    double smoothness_;
    double alpha_;

    void* vectors_map_ = nullptr;
    void* keys_map_ = nullptr;
    size_t vectors_bytes_ = 0;
    size_t keys_bytes_ = 0;

    void* sqlite_db_ = nullptr;
    EngramTelemetry telemetry_{};

    std::string prefix4(const std::vector<int>& ids) const;
    std::string prefix3(const std::vector<int>& ids) const;
};
