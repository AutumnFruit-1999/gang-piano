package com.gang.piano.data.local

import com.gang.piano.data.PracticeState

fun PracticeStateEntity.toModel() =
    PracticeState(
        lastMeasure = lastMeasure,
        playheadMs = playheadMs,
        practicedMs = practicedMs,
        speed = speed,
        handKey = handKey,
        audioSourceKey = audioSourceKey,
        metronome = metronome,
        keyboardRangeKey = keyboardRangeKey,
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
        handKey = handKey,
        audioSourceKey = audioSourceKey,
        metronome = metronome,
        keyboardRangeKey = keyboardRangeKey,
        fingering = fingering,
        pedal = pedal,
        loopStart = loopStart,
        loopEnd = loopEnd,
        updatedAt = updatedAt,
    )
