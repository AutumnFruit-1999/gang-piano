#include "modal_synth.h"
#include <cmath>
#include <cstring>
#include <algorithm>

static constexpr double kTwoPi = 2.0 * M_PI;
static constexpr int kHammerDurationMs = 10;
static constexpr float kHammerBaseAmplitude = 0.15f;
static constexpr float kReleaseTimeMs = 60.0f;
static constexpr float kMinEnvelope = 0.0001f;
static constexpr float kMasterGain = 0.7f;
static constexpr float kPartialDecayAlpha = 0.35f;
static constexpr float kSpectralTiltFactor = 0.15f;
static constexpr float kResonatorGain = 0.02f;

// 音板共振峰频率 (Hz) — 典型立式钢琴
static constexpr double kResonatorFreqs[2] = {220.0, 440.0};
static constexpr float kResonatorQ = 20.0f;

// 每泛音基础幅度（从基音到第12泛音）
static constexpr float kBaseAmplitudes[ModalSynth::kMaxPartials] = {
    1.0f, 0.65f, 0.42f, 0.30f, 0.22f, 0.16f,
    0.12f, 0.09f, 0.07f, 0.05f, 0.04f, 0.03f
};

ModalSynth::ModalSynth() : sampleRate_(48000) {
    std::memset(voices_, 0, sizeof(voices_));
    for (auto& v : voices_) {
        v.active = false;
    }
    initResonators();
}

void ModalSynth::setSampleRate(int32_t sampleRate) {
    sampleRate_ = sampleRate;
    initResonators();
}

void ModalSynth::initResonators() {
    for (int i = 0; i < kNumResonators; i++) {
        auto& r = resonators_[i];
        r.freq = kResonatorFreqs[i];
        r.gain = kResonatorGain;
        r.y1 = 0.0;
        r.y2 = 0.0;

        double w0 = kTwoPi * r.freq / sampleRate_;
        double alpha = std::sin(w0) / (2.0 * kResonatorQ);
        double a0 = 1.0 + alpha;
        r.b0 = alpha / a0;
        r.a1 = -2.0 * std::cos(w0) / a0;
        r.a2 = (1.0 - alpha) / a0;
    }
}

float ModalSynth::midiToFreq(int midi) {
    return 440.0f * std::pow(2.0f, (midi - 69.0f) / 12.0f);
}

float ModalSynth::computeInharmonicity(int midi) {
    // B 随音域变化：低音区大，高音区小
    if (midi < 40) return 0.001f;
    if (midi < 55) return 0.0006f;
    if (midi < 75) return kInharmonicityMid;
    return 0.0002f;
}

float ModalSynth::baseDecayTime(int midi) {
    // 基音衰减时间（秒）：低音长，高音短
    if (midi < 40) return 8.0f;
    if (midi < 55) return 5.0f;
    if (midi < 70) return 3.5f;
    if (midi < 85) return 2.0f;
    return 1.0f;
}

float ModalSynth::nextNoise(uint32_t& state) {
    // xorshift32 伪随机数生成器，零堆分配
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return static_cast<float>(static_cast<int32_t>(state)) / 2147483648.0f;
}

void ModalSynth::initVoice(Voice& v, int midi, int velocity) {
    v.active = true;
    v.midi = midi;
    v.velocity = velocity / 127.0f;
    v.released = false;
    v.releaseEnvelope = 1.0f;
    v.releaseDecayPerSample = std::exp(
        -1.0f / (kReleaseTimeMs * 0.001f * sampleRate_));

    float f0 = midiToFreq(midi);
    float B = computeInharmonicity(midi);
    float tau0 = baseDecayTime(midi);
    float nyquist = sampleRate_ * 0.5f;

    v.numPartials = 0;
    for (int n = 1; n <= kMaxPartials; n++) {
        double fn = n * f0 * std::sqrt(1.0 + B * n * n);
        if (fn >= nyquist) break;

        auto& p = v.partials[v.numPartials];
        p.freq = fn;
        p.phase = 0.0;

        // 力度映射：轻弹时高频泛音弱（更暗）
        float velocityScale = std::pow(v.velocity, 1.0f + (n - 1) * kSpectralTiltFactor);
        p.amplitude = kBaseAmplitudes[n - 1] * velocityScale;

        // 每泛音独立衰减：高次泛音衰减更快
        float tauN = tau0 / (1.0f + kPartialDecayAlpha * (n - 1));
        p.decayPerSample = std::exp(-1.0f / (tauN * sampleRate_));

        v.numPartials++;
    }

    // 琴槌噪声
    int hammerSamples = static_cast<int>(kHammerDurationMs * 0.001f * sampleRate_);
    v.hammerRemaining = hammerSamples;
    v.hammerAmplitude = kHammerBaseAmplitude * v.velocity;
    v.hammerDecayPerSample = std::exp(-1.0f / (0.003f * sampleRate_));
    v.noiseState = static_cast<uint32_t>(midi * 2654435761u + 1);

    // 声像位移：低音偏左，高音偏右（微妙的立体声效果）
    v.pan = (midi - 60.0f) / 48.0f;
    v.pan = std::max(-0.3f, std::min(0.3f, v.pan));
}

void ModalSynth::noteOn(int midi, int velocity) {
    // 先找同 midi 的活跃 voice 做 retrigger
    for (auto& v : voices_) {
        if (v.active && v.midi == midi) {
            initVoice(v, midi, velocity);
            return;
        }
    }

    // 找空闲 voice
    for (auto& v : voices_) {
        if (!v.active) {
            initVoice(v, midi, velocity);
            return;
        }
    }

    // 偷最弱的 voice
    int weakest = -1;
    float weakestEnv = 1e10f;
    for (int i = 0; i < kMaxVoices; i++) {
        float env = 0.0f;
        for (int j = 0; j < voices_[i].numPartials; j++) {
            env += voices_[i].partials[j].amplitude;
        }
        env *= voices_[i].releaseEnvelope;
        if (env < weakestEnv) {
            weakestEnv = env;
            weakest = i;
        }
    }
    if (weakest >= 0) {
        initVoice(voices_[weakest], midi, velocity);
    }
}

void ModalSynth::noteOff(int midi) {
    for (auto& v : voices_) {
        if (v.active && v.midi == midi && !v.released) {
            v.released = true;
        }
    }
}

void ModalSynth::allNotesOff() {
    for (auto& v : voices_) {
        if (v.active) {
            v.released = true;
        }
    }
}

int ModalSynth::activeVoiceCount() const {
    int count = 0;
    for (const auto& v : voices_) {
        if (v.active) count++;
    }
    return count;
}

void ModalSynth::render(float* output, int32_t numFrames) {
    // output 是立体声交错: L0 R0 L1 R1 ...
    // 先清零
    std::memset(output, 0, sizeof(float) * numFrames * 2);

    for (auto& v : voices_) {
        if (!v.active) continue;

        float leftGain = kMasterGain * (0.5f - v.pan * 0.5f);
        float rightGain = kMasterGain * (0.5f + v.pan * 0.5f);

        for (int32_t frame = 0; frame < numFrames; frame++) {
            float sample = 0.0f;

            // 泛音合成
            for (int p = 0; p < v.numPartials; p++) {
                auto& partial = v.partials[p];
                sample += static_cast<float>(std::sin(partial.phase)) * partial.amplitude;

                partial.phase += kTwoPi * partial.freq / sampleRate_;
                if (partial.phase > kTwoPi) partial.phase -= kTwoPi;

                partial.amplitude *= partial.decayPerSample;
            }

            // 琴槌噪声
            if (v.hammerRemaining > 0) {
                float noise = nextNoise(v.noiseState);
                sample += noise * v.hammerAmplitude;
                v.hammerAmplitude *= v.hammerDecayPerSample;
                v.hammerRemaining--;
            }

            // 释放包络
            if (v.released) {
                v.releaseEnvelope *= v.releaseDecayPerSample;
            }

            float finalSample = sample * v.releaseEnvelope;

            output[frame * 2] += finalSample * leftGain;
            output[frame * 2 + 1] += finalSample * rightGain;
        }

        // 检查 voice 是否已经完全衰减
        float totalAmp = 0.0f;
        for (int p = 0; p < v.numPartials; p++) {
            totalAmp += v.partials[p].amplitude;
        }
        if (totalAmp * v.releaseEnvelope < kMinEnvelope) {
            v.active = false;
        }
    }

    // 音板共鸣（对混合后的信号施加 2 个谐振器）
    for (auto& r : resonators_) {
        for (int32_t frame = 0; frame < numFrames; frame++) {
            float mono = (output[frame * 2] + output[frame * 2 + 1]) * 0.5f;
            double y0 = static_cast<double>(mono) * r.b0
                       - r.a1 * r.y1 - r.a2 * r.y2;
            r.y2 = r.y1;
            r.y1 = y0;
            float resonance = static_cast<float>(y0) * r.gain;
            output[frame * 2] += resonance;
            output[frame * 2 + 1] += resonance;
        }
    }
}
