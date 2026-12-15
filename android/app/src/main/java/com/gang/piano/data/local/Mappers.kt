package com.gang.piano.data.local

import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.KeyboardRange
import com.gang.piano.domain.PracticeState

fun PracticeStateEntity.toModel() =
    PracticeState(
        lastMeasure = lastMeasure,
        playheadMs = playheadMs,
        practicedMs = practicedMs,
        speed = speed,
        // 库里存的是字符串。认不出来的 key 直接失败：静默退回默认值，
        // 用户只会发现"我明明设过的选项怎么又变了"。
        handMode = HandMode.ofKey(handKey),
        audioSource = AudioSource.ofKey(audioSourceKey),
        metronome = metronome,
        keyboardRange = KeyboardRange.ofKey(keyboardRangeKey),
        fingering = fingering,
        pedal = pedal,
        loopStart = loopStart,
        loopEnd = loopEnd,
        updatedAt = updatedAt,
    )

fun PracticeState.toEntity(scoreId: String) =
    PracticeStateEntity(
        scoreId = scoreId,
        lastMeasure = lastMeasure,
        playheadMs = playheadMs,
        practicedMs = practicedMs,
        speed = speed,
        handKey = handMode.key,
        audioSourceKey = audioSource.key,
        metronome = metronome,
        keyboardRangeKey = keyboardRange.key,
        fingering = fingering,
        pedal = pedal,
        loopStart = loopStart,
        loopEnd = loopEnd,
        updatedAt = updatedAt,
    )
