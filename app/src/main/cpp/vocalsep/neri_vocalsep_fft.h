#pragma once

#include <cstdint>
#include <vector>

namespace neri::vocalsep {

/** Power-of-two real FFT implemented via half-length complex FFT (not thread-safe per instance). */
class RealFft {
public:
    explicit RealFft(int size);

    bool valid() const { return valid_; }
    int size() const { return size_; }

    /** in[size] -> re/im[size / 2 + 1], unnormalized. */
    void forward(const float* in, float* re, float* im);

private:
    void transform();

    int size_ = 0;
    int half_ = 0;
    bool valid_ = false;
    std::vector<float> stageCos_;
    std::vector<float> stageSin_;
    std::vector<float> postCos_;
    std::vector<float> postSin_;
    std::vector<uint32_t> reversed_;
    std::vector<float> workRe_;
    std::vector<float> workIm_;
};

} // namespace neri::vocalsep
