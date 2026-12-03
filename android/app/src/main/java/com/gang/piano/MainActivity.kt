package com.gang.piano

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.gang.piano.ui.AppRoot
import com.gang.piano.ui.theme.GangPianoTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GangPianoTheme {
                AppRoot()
            }
        }
    }
}
