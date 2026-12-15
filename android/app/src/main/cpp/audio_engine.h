#pragma once

#include <oboe/Oboe.h>
#include <atomic>
#include <cstdint>
#include "spsc_queue.h"

/**
 * Oboe 音频引擎。
 *
 * 核心契约：onAudioReady 回调内零内存分配、零加锁、零 JNI 调用、零日志。
 * UI 线程通过 SPSC 队列提交事件，音频线程消费。
 *
 * 架构（方案 B）：Kotlin 侧预计算本 buffer 内的事件，经 submitEvents() 提交；
 * C++ onAudioReady 只消费队列事件、推进帧计数、写静音（合成音由 FluidSynth
 * 在后续任务接入后替换 writeSilence）。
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
    std::shared_ptr<oboe::AudioStream> stream_;
    std::atomic<int64_t> framesRendered_{0};
    std::atomic<bool> running_{false};
    std::atomic<bool> errorOccurred_{false};
    int32_t sampleRate_ = 0;
    int32_t framesPerCallback_ = 0;

    // 1024 slots should be more than enough for one buffer's events
    SpscQueue<1024> eventQueue_;
};
