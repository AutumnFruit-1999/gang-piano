#pragma once

#include <atomic>
#include <cstdint>

/**
 * 无锁单生产者单消费者环形队列。
 *
 * UI 线程（生产者）往队列塞事件，音频线程（消费者）取出消费。
 * 两端都不阻塞，不会互相等锁。
 *
 * 事件编码（8 字节）：
 *   byte 0: type (0=NoteOn, 1=NoteOff, 2=Click, 3=AllNotesOff)
 *   byte 1: midi / strong(0 or 1)
 *   byte 2: velocity
 *   byte 3: reserved
 *   byte 4-7: frame offset (little-endian int32)
 */

struct AudioEventData {
    uint8_t type;
    uint8_t midi;
    uint8_t velocity;
    uint8_t reserved;
    int32_t frameOffset;
    int64_t targetFrame = 0;
    uint64_t generation = 0;
};

static constexpr uint8_t EVENT_NOTE_ON = 0;
static constexpr uint8_t EVENT_NOTE_OFF = 1;
static constexpr uint8_t EVENT_CLICK = 2;
static constexpr uint8_t EVENT_ALL_NOTES_OFF = 3;

template<size_t Capacity>
class SpscQueue {
    static_assert((Capacity & (Capacity - 1)) == 0, "Capacity must be power of 2");

public:
    bool tryPush(const AudioEventData& event) {
        const size_t w = writePos_.load(std::memory_order_relaxed);
        const size_t nextW = (w + 1) & kMask;
        if (nextW == readPos_.load(std::memory_order_acquire)) {
            return false; // full
        }
        buffer_[w] = event;
        writePos_.store(nextW, std::memory_order_release);
        return true;
    }

    bool peek(AudioEventData& out) const {
        const size_t r = readPos_.load(std::memory_order_relaxed);
        if (r == writePos_.load(std::memory_order_acquire)) return false;
        out = buffer_[r];
        return true;
    }

    bool tryPop(AudioEventData& out) {
        const size_t r = readPos_.load(std::memory_order_relaxed);
        if (r == writePos_.load(std::memory_order_acquire)) {
            return false; // empty
        }
        out = buffer_[r];
        readPos_.store((r + 1) & kMask, std::memory_order_release);
        return true;
    }

private:
    static constexpr size_t kMask = Capacity - 1;
    AudioEventData buffer_[Capacity]{};
    std::atomic<size_t> writePos_{0};
    // Separate cache lines to avoid false sharing
    char pad_[64 - sizeof(std::atomic<size_t>)]{};
    std::atomic<size_t> readPos_{0};
};
