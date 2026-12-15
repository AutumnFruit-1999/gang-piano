#include "audio_engine.h"
#include <android/log.h>
#include <cstring>

#define LOG_TAG "AudioEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static constexpr int kPolyphony = 64;
static constexpr int kReverbActive = 1;
static constexpr int kChorusActive = 0;

AudioEngine::AudioEngine() = default;

AudioEngine::~AudioEngine() {
    stop();
    destroyFluidSynth();
}

bool AudioEngine::initFluidSynth(int32_t sampleRate) {
    if (synth_) return true;

    settings_ = new_fluid_settings();
    if (!settings_) {
        LOGE("Failed to create FluidSynth settings");
        return false;
    }

    fluid_settings_setnum(settings_, "synth.sample-rate", static_cast<double>(sampleRate));
    fluid_settings_setint(settings_, "synth.polyphony", kPolyphony);
    fluid_settings_setint(settings_, "synth.reverb.active", kReverbActive);
    fluid_settings_setint(settings_, "synth.chorus.active", kChorusActive);

    synth_ = new_fluid_synth(settings_);
    if (!synth_) {
        LOGE("Failed to create FluidSynth synth");
        delete_fluid_settings(settings_);
        settings_ = nullptr;
        return false;
    }

    LOGI("FluidSynth initialized: sampleRate=%d polyphony=%d reverb=%d chorus=%d",
         sampleRate, kPolyphony, kReverbActive, kChorusActive);
    return true;
}

void AudioEngine::destroyFluidSynth() {
    if (synth_) {
        if (fontId_ >= 0) {
            fluid_synth_sfunload(synth_, static_cast<unsigned int>(fontId_), 1);
            fontId_ = -1;
        }
        delete_fluid_synth(synth_);
        synth_ = nullptr;
    }
    if (settings_) {
        delete_fluid_settings(settings_);
        settings_ = nullptr;
    }
}

int AudioEngine::loadSoundFont(const char* path) {
    if (!synth_ && !initFluidSynth(sampleRate_ > 0 ? sampleRate_ : 48000)) {
        return -1;
    }

    if (fontId_ >= 0) {
        fluid_synth_sfunload(synth_, static_cast<unsigned int>(fontId_), 1);
        fontId_ = -1;
    }

    fontId_ = fluid_synth_sfload(synth_, path, 1);
    if (fontId_ < 0) {
        LOGE("Failed to load SoundFont: %s", path);
        return -1;
    }

    int voiceCount = fluid_synth_get_active_voice_count(synth_);
    LOGI("SoundFont loaded: id=%d path=%s activeVoices=%d", fontId_, path, voiceCount);
    return fontId_;
}

void AudioEngine::unloadSoundFonts() {
    if (synth_ && fontId_ >= 0) {
        fluid_synth_sfunload(synth_, static_cast<unsigned int>(fontId_), 1);
        fontId_ = -1;
        LOGI("SoundFont unloaded");
    }
}

int AudioEngine::activeVoiceCount() const {
    if (synthMode_.load(std::memory_order_acquire) == 1) {
        return modalSynth_.activeVoiceCount();
    }
    if (!synth_) return 0;
    return fluid_synth_get_active_voice_count(synth_);
}

void AudioEngine::setSynthMode(int mode) {
    synthMode_.store(mode, std::memory_order_release);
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
    builder.setDataCallback(this);
    builder.setErrorCallback(this);

    oboe::Result result = builder.openStream(stream_);
    if (result != oboe::Result::OK) {
        LOGE("Failed to open stream: %s", oboe::convertToText(result));
        return false;
    }

    sampleRate_ = stream_->getSampleRate();
    framesPerCallback_ = stream_->getFramesPerCallback();

    if (!synth_) {
        initFluidSynth(sampleRate_);
    }

    modalSynth_.setSampleRate(sampleRate_);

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

    if (synth_) {
        fluid_synth_all_notes_off(synth_, -1);
    }

    LOGI("Stream stopped");
}

bool AudioEngine::submitEvent(const AudioEventData& event) {
    return eventQueue_.tryPush(event);
}

void AudioEngine::processEvent(const AudioEventData& event) {
    int mode = synthMode_.load(std::memory_order_acquire);

    switch (event.type) {
        case 0: // NoteOn
            if (mode == 1) {
                modalSynth_.noteOn(event.midi, event.velocity);
            } else if (synth_) {
                fluid_synth_noteon(synth_, 0, event.midi, event.velocity);
            }
            break;
        case 1: // NoteOff
            if (mode == 1) {
                modalSynth_.noteOff(event.midi);
            } else if (synth_) {
                fluid_synth_noteoff(synth_, 0, event.midi);
            }
            break;
        case 2: // Click — handled by Kotlin side ClickPcm
            break;
        case 3: // AllNotesOff
            if (mode == 1) {
                modalSynth_.allNotesOff();
            } else if (synth_) {
                fluid_synth_all_notes_off(synth_, -1);
            }
            break;
        default:
            break;
    }
}

oboe::DataCallbackResult AudioEngine::onAudioReady(
    oboe::AudioStream* /*stream*/,
    void* audioData,
    int32_t numFrames) {
    // 铁律：这里零分配、零加锁（FluidSynth 除外）、零 JNI、零日志

    auto* output = static_cast<float*>(audioData);

    int mode = synthMode_.load(std::memory_order_acquire);

    if (mode == 1) {
        // ModalSynth 渲染（物理模型钢琴）
        modalSynth_.render(output, numFrames);
    } else if (synth_) {
        // FluidSynth 渲染立体声浮点 PCM
        // fluid_synth_write_float 是渲染线程唯一的 FluidSynth 调用点
        fluid_synth_write_float(synth_, numFrames,
                                output, 0, 2,   // left: offset 0, stride 2
                                output, 1, 2);  // right: offset 1, stride 2
    } else {
        std::memset(output, 0, sizeof(float) * numFrames * 2);
    }

    // 消费队列中的事件
    AudioEventData event{};
    while (eventQueue_.tryPop(event)) {
        processEvent(event);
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
