#pragma once

#include <oboe/Oboe.h>
#include <fluidsynth.h>
#include <atomic>
#include <cstdint>
#include "spsc_queue.h"
#include "modal_synth.h"

/**
 * Oboe + FluidSynth / ModalSynth 音频引擎。
 *
 * 核心契约：onAudioReady 回调内零内存分配、零加锁、零 JNI 调用、零日志。
 * UI 线程通过 SPSC 队列提交事件，音频线程消费。
 *
 * 架构（方案 B）：Kotlin 侧预计算本 buffer 内的事件，经 submitEvents() 提交；
 * C++ onAudioReady 消费队列事件、合成音频、推进帧计数。
 *
 * 双合成器模式：
 * - SF2 模式 (synthMode=0): FluidSynth 渲染 SoundFont 音色
 * - SYNTH 模式 (synthMode=1): ModalSynth 物理模型钢琴合成
 *
 * FluidSynth 线程安全说明：fluid_synth_write_float() 内部持有 fluid_rec_mutex，
 * 因此 UI 线程绝不能直接调任何 fluid_synth_* 函数。所有指令（noteOn/noteOff/
 * allNotesOff）通过 SPSC 队列在渲染线程消费，渲染线程是唯一访问 fluid_synth_* 的线程。
 */
class AudioEngine : public oboe::AudioStreamDataCallback,
                    public oboe::AudioStreamErrorCallback {
public:
    AudioEngine();
    ~AudioEngine();

    bool start();
    void stop();

    /** 提交一个事件到 SPSC 队列。UI 线程调用。 */
    bool submitEvent(const AudioEventData& event);
    bool submitEventAt(AudioEventData event, int64_t frame);
    void silence();

    /** 已渲染的总帧数。原子读，UI 线程安全。 */
    int64_t framesRendered() const {
        return framesRendered_.load(std::memory_order_acquire);
    }

    /** 音频流的实际采样率（开流后才有效）。 */
    int32_t sampleRate() const { return sampleRate_; }

    /** 音频流的实际 framesPerCallback（开流后才有效）。 */
    int32_t framesPerCallback() const { return framesPerCallback_; }

    /** 是否正在运行。 */
    bool isRunning() const { return running_.load(std::memory_order_acquire); }

    /**
     * 加载 SoundFont 文件。在渲染线程外调用（UI 线程）。
     * 必须在 start() 之前或 stop() 之后调用。
     * @return SF2 font ID (>=0) on success, -1 on failure.
     */
    int loadSoundFont(const char* path);

    /** 卸载所有 SoundFont。在渲染线程外调用。 */
    void unloadSoundFonts();

    /** 当前活跃音符数（根据 synthMode 返回对应合成器的值）。 */
    int activeVoiceCount() const;

    /** 合成器模式: 0=FluidSynth(SF2), 1=ModalSynth(SYNTH) */
    void setSynthMode(int mode);
    int synthMode() const { return synthMode_.load(std::memory_order_acquire); }

    // oboe::AudioStreamDataCallback
    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* stream,
        void* audioData,
        int32_t numFrames) override;

    // oboe::AudioStreamErrorCallback
    void onErrorAfterClose(
        oboe::AudioStream* stream,
        oboe::Result error) override;

private:
    /** 创建 FluidSynth settings 和 synth 实例。 */
    bool initFluidSynth(int32_t sampleRate);
    /** 销毁 FluidSynth 实例。 */
    void destroyFluidSynth();

    /** 在渲染线程消费一个事件。 */
    void processEvent(const AudioEventData& event);
    void render(float* output, int32_t frames);
    std::atomic<uint64_t> generation_{0};
    uint64_t renderedGeneration_ = 0;
    int32_t clickRemaining_ = 0;
    double clickPhase_ = 0.0;
    double clickFrequency_ = 1000.0;

    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<int64_t> framesRendered_{0};
    std::atomic<bool> running_{false};
    std::atomic<bool> errorOccurred_{false};
    int32_t sampleRate_ = 0;
    int32_t framesPerCallback_ = 0;

    // FluidSynth
    fluid_settings_t* settings_ = nullptr;
    fluid_synth_t* synth_ = nullptr;
    int fontId_ = -1;

    // ModalSynth (物理模型钢琴)
    ModalSynth modalSynth_;
    std::atomic<int> synthMode_{1}; // 0=FluidSynth, 1=ModalSynth

    // 1024 slots should be more than enough for one buffer's events
    SpscQueue<1024> eventQueue_;
};
