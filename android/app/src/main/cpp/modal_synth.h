#pragma once

#include <cstdint>

/**
 * 模态合成钢琴引擎。
 *
 * 物理模型：每泛音独立频率/衰减/幅度。
 * - 非谐性 (inharmonicity): fₙ = n · f₀ · √(1 + B·n²)
 * - 每泛音独立衰减: τₙ = τ₀ / (1 + α·n)
 * - 力度映射: 力度影响高频泛音初始幅度（轻弹更暗）
 * - 琴槌噪声: noteOn 后 10ms 叠加带通噪声
 * - 音板共鸣: 2 个固定共振峰弱反馈
 *
 * 32 声复音，零堆分配。
 * 渲染在 Oboe onAudioReady 回调中执行。
 */
class ModalSynth {
public:
    static constexpr int kMaxVoices = 32;
    static constexpr int kMaxPartials = 12;
    static constexpr float kInharmonicityMid = 0.0004f;

    ModalSynth();

    void setSampleRate(int32_t sampleRate);
    void noteOn(int midi, int velocity);
    void noteOff(int midi);
    void allNotesOff();

    /**
     * 渲染立体声交错浮点 PCM。
     * 在音频回调线程调用，零分配、零锁、零日志。
     * @param output 立体声交错 buffer (L0 R0 L1 R1 ...)
     * @param numFrames 帧数
     */
    void render(float* output, int32_t numFrames);

    int activeVoiceCount() const;

private:
    struct Partial {
        double freq;
        double phase;
        float amplitude;
        float decayPerSample;
    };

    struct Voice {
        bool active;
        int midi;
        float velocity;
        bool released;
        float releaseEnvelope;
        float releaseDecayPerSample;
        Partial partials[kMaxPartials];
        int numPartials;
        float hammerAmplitude;
        float hammerDecayPerSample;
        int hammerRemaining;
        uint32_t noiseState;
        float pan;
    };

    struct Resonator {
        double freq;
        float gain;
        double y1, y2;
        double a1, a2, b0;
    };

    static constexpr int kNumResonators = 2;

    int32_t sampleRate_;
    Voice voices_[kMaxVoices];
    Resonator resonators_[kNumResonators];

    void initVoice(Voice& v, int midi, int velocity);
    static float computeInharmonicity(int midi);
    static float baseDecayTime(int midi);
    static float midiToFreq(int midi);
    float nextNoise(uint32_t& state);
    void initResonators();
};
