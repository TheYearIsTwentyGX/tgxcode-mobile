package com.twentygx.tgxcode

import android.app.Application
import com.twentygx.tgxcode.di.AppContainer
import com.twentygx.tgxcode.service.Channels
import com.twentygx.tgxcode.service.RequestedNotifier

class TgxApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Channels.create(this)
        // Here and not behind the UI: an install has to be able to arrive with no
        // activity ever created in this process.
        container.background.start()
        // Process-wide, like the install listener: a requested notification shows
        // wherever the stream is open, service or no service.
        RequestedNotifier(this, container.repository, container.appScope).start()
    }
}
