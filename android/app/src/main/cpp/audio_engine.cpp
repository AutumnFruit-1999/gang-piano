#include "audio_engine.h"
#include <android/log.h>
#include <cstring>

#define LOG_TAG "AudioEngine"
// 日志只在启动/停止/错误时输出，渲染回调内绝不输出
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

AudioEngine::AudioEngine() = default;

AudioEngine::~AudioEngine() {
    stop();
}

bool AudioEngine::start() {
    if (running_.load(std::memory_order_acquire)) {
        return true;
    }

    oboe::AudioStreamBuilder builder;
    builder.setPerformanceMode(oboe::PerformanceMode::LowLatency);
    builder.setSharingMode(oboe::SharingMode::Exclusive);
    builder.setFormat(oboe::AudioFormat::Float);
    builder.setChannelCount(oboe::ChannelCount::Stereo);
    builder.setUsage(oboe::Usage::Media);
    builder.setContentType(oboe::ContentType::Music);
    // 不指定采样率，使用设备自然采样率（审查 B3-5）
    builder.setDataCallback(this);
    builder.setErrorCallback(this);

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        LOGE("Failed to open stream: %s", oboe::convertToText(result));
        return false;
    }

    sampleRate_ = stream_->getSampleRate();
    framesPerCallback_ = stream_->getFramesPerCallback();

    LOGI("Stream opened: sampleRate=%d framesPerCallback=%d sharingMode=%s",
         sampleRate_,
         framesPerCallback_,
         oboe::convertToText(stream_->getSharingMode()));

    result = stream_->requestStart();
    if (result != oboe::Result::OK) {
        LOGE("Failed to start stream: %s", oboe::convertToText(result));
        stream_->close();
        stream_.reset();
        return false;
    }

    running_.store(true, std::memory_order_release);
    errorOccurred_.store(false, std::memory_order_release);
    return true;
}

void AudioEngine::stop() {
    if (!running_.load(std::memory_order_acquire)) {
        return;
    }
    running_.store(false, std::memory_order_release);

    if (stream_) {
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }
    LOGI("Stream stopped");
}

bool AudioEngine::submitEvent(const AudioEventData& event) {
    return eventQueue_.tryPush(event);
}

oboe::DataCallbackResult AudioEngine::onAudioReady(
    oboe::AudioStream* /*stream*/,
    void* audioData,
    int32_t numFrames) {
    // 铁律：这里零分配、零加锁、零 JNI、零日志

    auto* output = static_cast<float*>(audioData);

    // 先写静音（后续接入 FluidSynth 后改为合成输出）
    std::memset(output, 0, sizeof(float) * numFrames * 2);

    // 消费队列中的事件
    // TODO(B3-task3): FluidSynth 接入后，这里调 fluid_synth_noteon/noteoff
    AudioEventData event{};
    while (eventQueue_.tryPop(event)) {
        // 事件已消费，当前为空操作；FluidSynth 接入后这里执行合成指令
        (void)event;
    }

    // 推进帧计数（原子写，UI 线程原子读）
    framesRendered_.fetch_add(numFrames, std::memory_order_release);

    return oboe::DataCallbackResult::Continue;
}

void AudioEngine::onErrorAfterClose(
    oboe::AudioStream* /*stream*/,
    oboe::Result error) {
    LOGE("Stream error after close: %s", oboe::convertToText(error));
    errorOccurred_.store(true, std::memory_order_release);
    running_.store(false, std::memory_order_release);
}
