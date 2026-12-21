package com.twentygx.tgxcode.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.twentygx.tgxcode.TgxApp
import kotlinx.coroutines.launch

/**
 * The failure notification's **Retry install**: installs again from the APK kept on the
 * phone. The work itself runs on the app scope under [InstallService]'s hold, so this
 * only starts it and says why not when it cannot.
 */
class InstallRetryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RETRY) return
        val id = intent.getStringExtra(EXTRA_INSTALL_ID) ?: return
        val app = context.applicationContext as TgxApp
        val pending = goAsync()
        app.container.appScope.launch {
            try {
                app.container.phoneInstalls.retryKept(id)?.let {
                    InstallNotifications.showFailed(context, id, "that app", it)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_RETRY = "com.twentygx.tgxcode.action.INSTALL_RETRY"
        const val EXTRA_INSTALL_ID = "install_id"
    }
}
