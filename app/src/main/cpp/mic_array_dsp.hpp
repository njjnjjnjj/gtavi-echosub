#pragma once

#include "resampler.hpp"
#include "ring_buffer.hpp"

#include <array>
#include <atomic>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace gamesub {

enum class MicPolicy : int {
    AUTO_ADAPTIVE = 0,
    TOP_OR_BACK_ONLY = 1,
    BOTTOM_ONLY = 2,
    SAFE_MONO = 3
};

struct MicArrayTelemetry {
    int physical_channels = 1;
    int effective_channels = 1;
    bool fake_stereo_detected = false;
    uint32_t dead_channel_mask = 0;
    uint32_t mirror_channel_mask = 0;
    int primary_channel = 0;
    std::array<double, 4> channel_dbfs{{-100.0, -100.0, -100.0, -100.0}};
    std::array<double, 4> channel_snr_db{{0.0, 0.0, 0.0, 0.0}};
    double estimated_tau_samples = 0.0;
    double estimated_tau_ms = 0.0;
    double mean_coherence = 0.0;
    double ring_fill_ratio = 0.0;
    int view_count = 1;
};

struct AudioView {
    const char* name = "Ch0";
    std::vector<float> pcm_11k;
};

/**
 * Mono HDMI digital audio front-end for EchoSub TV:
 *   - Lock-free SPSC ingestion from the HDMI capture thread (auto-downmixes if >1 ch).
 *   - 4th-order 80 Hz DC + sub-bass high-pass guard.
 *   - Windowed-sinc resampling to 11025 Hz sliding window (5.0s capacity).
 *   - Real-time dBFS & voice-band SNR telemetry.
 */
class MicArrayDsp {
public:
    static constexpr int kMaxChannels = 4;
    static constexpr int kTargetRate = 11025;
    static constexpr double kMaxWindowSec = 5.0;
    static constexpr size_t kMaxWindow11k = 55125; // 5.0s @ 11025 Hz

    MicArrayDsp(int input_rate, int channels);

    void configure(int input_rate, int channels, MicPolicy policy, double mic_gain);
    void set_policy(MicPolicy policy) noexcept;
    void set_mic_gain(double mic_gain) noexcept;
    void reset();

    int input_rate() const noexcept { return input_rate_; }
    int channels() const noexcept { return channels_; }

    /** Lock-free real-time safe audio capture ingestion (interleaved frames * channels). */
    void push_interleaved_pcm16(const int16_t* pcm, size_t frames);
    void push_interleaved_float(const float* pcm, size_t frames);

    /** Drain lock-free ring buffer on worker thread, run 80 Hz HPF, resample to 11025 Hz. */
    void process_pending();

    size_t available_samples() const noexcept { return main_len_; }
    size_t available_view_samples(bool /*is_beam*/) const noexcept { return main_len_; }
    MicArrayTelemetry telemetry() const noexcept { return telemetry_; }

    void snapshot_views(size_t window_samples, std::vector<AudioView>& out_views) const;

private:
    struct Biquad {
        double b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0;
        double z1 = 0, z2 = 0;
        void init_highpass(double sr, double fc);
        void init_lowpass(double sr, double fc);
        inline double step(double x) noexcept {
            const double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
        void reset() noexcept { z1 = z2 = 0.0; }
    };

    int input_rate_ = 48000;
    int channels_ = 1;
    std::atomic<int> policy_{static_cast<int>(MicPolicy::SAFE_MONO)};
    std::atomic<double> mic_gain_{1.0};

    SpscRingBuffer raw_ring_;
    Biquad hpf80_a_{};
    Biquad hpf80_b_{};
    Biquad vbp_hp_{};
    Biquad vbp_lp_{};
    StreamingResampler resampler_;

    double pwr_ema_ = 1e-10;
    double voice_pwr_ema_ = 1e-10;
    double noise_floor_ema_ = 1e-9;

    std::vector<float> win_11k_;
    size_t main_len_ = 0;
    MicArrayTelemetry telemetry_{};

    std::vector<float> pop_buf_;
    std::vector<float> mono_block_;
    std::vector<float> resamp_tmp_;

    void init_filters();
};

} // namespace gamesub
