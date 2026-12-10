package com.tubetimes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.tubetimes.ui.AppRoot
import com.tubetimes.ui.TubeTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as TubeApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { TubeTheme { AppRoot(app) } }
    }

    override fun onStart() {
        super.onStart()
        app.live.acquire(UI_TAG)
        app.live.refreshNow()
    }

    override fun onStop() {
        app.live.release(UI_TAG)
        super.onStop()
    }

    private companion object {
        const val UI_TAG = "ui"
    }
}
