package com.tubetimes

import android.app.Application
import com.tubetimes.data.AppRepository
import com.tubetimes.live.LiveController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class TubeApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var repo: AppRepository
        private set
    lateinit var live: LiveController
        private set

    override fun onCreate() {
        super.onCreate()
        repo = AppRepository(this)
        val http = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
        live = LiveController(repo, appScope, http)
    }
}
