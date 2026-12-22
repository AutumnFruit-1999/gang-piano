package com.gang.piano.ui.practice

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.theme.Space

/** 常用练习设置始终可见；小屏横向滚动保留完整触控区域。 */
@Suppress("LongParameterList") // Stateless control values and callbacks.
@Composable
fun PracticeTools(
    hand: HandMode,
    source: AudioSource,
    metronome: Boolean,
    looping: Boolean,
    onHand: (HandMode) -> Unit,
    onSource: (AudioSource) -> Unit,
    onMetronome: (Boolean) -> Unit,
    onLoop: () -> Unit,
) {
    var audioMenu by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Space.lg),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            HandMode.entries.forEach { mode ->
                FilterChip(selected = hand == mode, onClick = { onHand(mode) }, label = { Text(mode.label) })
            }
            Box {
                OutlinedButton(onClick = { audioMenu = true }) { Text(source.label) }
                DropdownMenu(expanded = audioMenu, onDismissRequest = { audioMenu = false }) {
                    AudioSource.entries.forEach { value ->
                        DropdownMenuItem(text = { Text(value.label) }, onClick = {
                            onSource(value)
                            audioMenu = false
                        })
                    }
                }
            }
            FilterChip(selected = metronome, onClick = { onMetronome(!metronome) }, label = { Text("节拍器") })
            FilterChip(selected = looping, onClick = onLoop, label = { Text("小节循环") })
        }
    }
}
