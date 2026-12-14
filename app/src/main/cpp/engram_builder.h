#pragma once

#include <cstdint>
#include <functional>
#include <string>
#include <vector>

struct EngramBuildProgress {
    int chunks_done = 0;
    int total_chunks = 0;
    int vectors_saved = 0;
};

class EngramBuilder {
public:
    using ProgressCallback = std::function<void(int,int,int)>;

    virtual ~EngramBuilder() = default;

    virtual bool build(
        const std::string& text,
        const std::string& output_dir,
        const std::string& model_name,
        int hidden_size,
        int vocab_size,
        const ProgressCallback& progress
    ) = 0;
};
