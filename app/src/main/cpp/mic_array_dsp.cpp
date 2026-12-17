#include "mic_array_dsp.hpp"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace gamesub {

namespace {
constexpr double kPi = 3.14159265358979323846;
} // namespace

void MicArrayDsp::Biquad::init_highpass(double sr, double fc) {
    const double w0 = 2.0 * kPi * std::clamp(fc, 10.0, sr * 0.45) / sr;
    const double cw = std::cos(w0);
    const double sw = std::sin(w0);
    const double alpha = sw / (2.0 * 0.7071067811865476);
    const double a0 = 1.0 + alpha;
    b0 = (1.0 + cw) * 0.5 / a0;
    b1 = -(1.0 + cw) / a0;
    b2 = (1.0 + cw) * 0.5 / a0;
    a1 = (-2.0 * cw) / a0;
    a2 = (1.0 - alpha) / a0;
    reset();
}

void MicArrayDsp::Biquad::init_lowpass(double sr, double fc) {
    const double w0 = 2.0 * kPi * std::clamp(fc, 10.0, sr * 0.45) / sr;
    const double cw = std::cos(w0);
    const double sw = std::sin(w0);
    const double alpha = sw / (2.0 * 0.7071067811865476);
    const double a0 = 1.0 + alpha;
    b0 = (1.0 - cw) * 0.5 / a0;
    b1 = (1.0 - cw) / a0;
    b2 = (1.0 - cw) * 0.5 / a0;
    a1 = (-2.0 * cw) / a0;
    a2 = (1.0 - alpha) / a0;
    reset();
}

MicArrayDsp::MicArrayDsp(int input_rate, int channels)
    : input_rate_(std::max(8000, input_rate)),
      channels_(std::clamp(channels, 1, kMaxChannels)),
      raw_ring_(static_cast<size_t>(std::max(8000, input_rate)) * 3),
      resampler_(std::max(8000, input_rate)),
      win_11k_(kMaxWindow11k, 0.0f) {
    pop_buf_.reserve(16384);
    mono_block_.reserve(16384);
    resamp_tmp_.resize(16384);
    init_filters();
    reset();
}

void MicArrayDsp::init_filters() {
    const double sr = static_cast<double>(input_rate_);
    hpf80_a_.init_highpass(sr, 80.0);
    hpf80_b_.init_highpass(sr, 80.0);
    vbp_hp_.init_highpass(sr, 300.0);
    vbp_lp_.init_lowpass(sr, std::min(3500.0, sr * 0.44));
}

void MicArrayDsp::configure(int input_rate, int channels, MicPolicy policy, double mic_gain) {
    input_rate_ = std::max(8000, input_rate);
    channels_ = std::clamp(channels, 1, kMaxChannels);
    policy_.store(static_cast<int>(policy), std::memory_order_relaxed);
    mic_gain_.store(std::clamp(mic_gain, 0.1, 24.0), std::memory_order_relaxed);
    raw_ring_.resize(static_cast<size_t>(input_rate_) * 3);
    init_filters();
    reset();
}

void MicArrayDsp::set_policy(MicPolicy policy) noexcept {
    policy_.store(static_cast<int>(policy), std::memory_order_relaxed);
}

void MicArrayDsp::set_mic_gain(double mic_gain) noexcept {
    mic_gain_.store(std::clamp(mic_gain, 0.1, 24.0), std::memory_order_relaxed);
}

void MicArrayDsp::reset() {
    raw_ring_.clear();
    hpf80_a_.reset();
    hpf80_b_.reset();
    vbp_hp_.reset();
    vbp_lp_.reset();
    resampler_.reset(input_rate_);
    pwr_ema_ = 1e-10;
    voice_pwr_ema_ = 1e-10;
    noise_floor_ema_ = 1e-9;
    std::fill(win_11k_.begin(), win_11k_.end(), 0.0f);
    main_len_ = 0;

    telemetry_ = MicArrayTelemetry{};
    telemetry_.physical_channels = channels_;
    telemetry_.effective_channels = 1;
    telemetry_.view_count = 1;
}

void MicArrayDsp::push_interleaved_pcm16(const int16_t* pcm, size_t frames) {
    if (!pcm || frames == 0) return;
    constexpr size_t kChunk = 512;
    float tmp[kChunk];
    const float inv = 1.0f / (32768.0f * static_cast<float>(channels_));
    size_t offset = 0;
    while (offset < frames) {
        const size_t n = std::min(kChunk, frames - offset);
        if (channels_ == 1) {
            for (size_t i = 0; i < n; ++i) {
                tmp[i] = static_cast<float>(pcm[offset + i]) * inv;
            }
        } else {
            for (size_t i = 0; i < n; ++i) {
                float sum = 0.0f;
                const int16_t* base = pcm + (offset + i) * static_cast<size_t>(channels_);
                for (int c = 0; c < channels_; ++c) sum += static_cast<float>(base[c]);
                tmp[i] = sum * inv;
            }
        }
        raw_ring_.push(tmp, n);
        offset += n;
    }
}

void MicArrayDsp::push_interleaved_float(const float* pcm, size_t frames) {
    if (!pcm || frames == 0) return;
    if (channels_ == 1) {
        raw_ring_.push(pcm, frames);
        return;
    }
    constexpr size_t kChunk = 512;
    float tmp[kChunk];
    const float inv = 1.0f / static_cast<float>(channels_);
    size_t offset = 0;
    while (offset < frames) {
        const size_t n = std::min(kChunk, frames - offset);
        for (size_t i = 0; i < n; ++i) {
            float sum = 0.0f;
            const float* base = pcm + (offset + i) * static_cast<size_t>(channels_);
            for (int c = 0; c < channels_; ++c) sum += base[c];
            tmp[i] = sum * inv;
        }
        raw_ring_.push(tmp, n);
        offset += n;
    }
}

void MicArrayDsp::process_pending() {
    const size_t avail = raw_ring_.available_read();
    const size_t cap = std::max<size_t>(1, raw_ring_.capacity());
    telemetry_.ring_fill_ratio = static_cast<double>(avail) / static_cast<double>(cap);
    if (avail == 0) return;

    const double gain = mic_gain_.load(std::memory_order_relaxed);
    size_t remaining = avail;
    while (remaining > 0) {
        const size_t batch = std::min<size_t>(remaining, 8192);
        pop_buf_.resize(batch);
        const size_t popped = raw_ring_.pop(pop_buf_.data(), batch);
        if (popped == 0) break;
        remaining -= popped;

        mono_block_.resize(popped);
        double pwr_sum = 0.0;
        double voice_sum = 0.0;
        for (size_t i = 0; i < popped; ++i) {
            double x = static_cast<double>(pop_buf_[i]) * gain;
            if (!std::isfinite(x)) x = 0.0;
            const double y = hpf80_b_.step(hpf80_a_.step(x));
            const double v = vbp_lp_.step(vbp_hp_.step(y));
            mono_block_[i] = static_cast<float>(std::clamp(y, -4.0, 4.0));
            pwr_sum += y * y;
            voice_sum += v * v;
        }

        const double block_pwr = pwr_sum / static_cast<double>(popped);
        const double block_vpwr = voice_sum / static_cast<double>(popped);
        const double alpha = std::clamp(static_cast<double>(popped) / (0.25 * input_rate_), 0.05, 0.5);
        pwr_ema_ = (1.0 - alpha) * pwr_ema_ + alpha * block_pwr;
        voice_pwr_ema_ = (1.0 - alpha) * voice_pwr_ema_ + alpha * block_vpwr;
        if (block_vpwr < noise_floor_ema_) {
            noise_floor_ema_ = 0.85 * noise_floor_ema_ + 0.15 * block_vpwr;
        } else {
            noise_floor_ema_ = 0.995 * noise_floor_ema_ + 0.005 * block_vpwr;
        }
        noise_floor_ema_ = std::max(noise_floor_ema_, 1e-10);

        const size_t count = resampler_.process(mono_block_.data(), popped, resamp_tmp_.data(), resamp_tmp_.size());
        if (count > 0) {
            if (count >= kMaxWindow11k) {
                std::memcpy(win_11k_.data(), resamp_tmp_.data() + (count - kMaxWindow11k),
                            kMaxWindow11k * sizeof(float));
                main_len_ = kMaxWindow11k;
            } else if (main_len_ + count <= kMaxWindow11k) {
                std::memcpy(win_11k_.data() + main_len_, resamp_tmp_.data(), count * sizeof(float));
                main_len_ += count;
            } else {
                const size_t drop = (main_len_ + count) - kMaxWindow11k;
                const size_t keep = main_len_ - drop;
                std::memmove(win_11k_.data(), win_11k_.data() + drop, keep * sizeof(float));
                std::memcpy(win_11k_.data() + keep, resamp_tmp_.data(), count * sizeof(float));
                main_len_ = kMaxWindow11k;
            }
        }
    }

    telemetry_.physical_channels = channels_;
    telemetry_.effective_channels = 1;
    telemetry_.primary_channel = 0;
    telemetry_.view_count = main_len_ > 0 ? 1 : 0;
    telemetry_.channel_dbfs[0] = 10.0 * std::log10(std::max(pwr_ema_, 1e-10));
    telemetry_.channel_snr_db[0] = std::max(0.0, 10.0 * std::log10(std::max(voice_pwr_ema_, 1e-10) / noise_floor_ema_));
}

void MicArrayDsp::snapshot_views(size_t window_samples, std::vector<AudioView>& out_views) const {
    out_views.clear();
    if (main_len_ == 0 || window_samples == 0) return;
    const size_t take = std::min(window_samples, main_len_);
    out_views.resize(1);
    out_views[0].name = "Ch0";
    out_views[0].pcm_11k.assign(win_11k_.data() + (main_len_ - take), win_11k_.data() + main_len_);
}

} // namespace gamesub
