package com.twentygx.tgxcode.di

import android.content.Context
import com.twentygx.tgxcode.data.attach.AttachmentSource
import com.twentygx.tgxcode.data.attach.ChatImageCache
import com.twentygx.tgxcode.data.attach.Uploader
import com.twentygx.tgxcode.data.background.BackgroundHealth
import com.twentygx.tgxcode.data.compose.ComposerStore
import com.twentygx.tgxcode.data.compose.DataStoreComposerPersistence
import com.twentygx.tgxcode.data.compose.Outbox
import com.twentygx.tgxcode.data.install.PhoneInstaller
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.net.BridgeClients
import com.twentygx.tgxcode.data.net.BridgeConfig
import com.twentygx.tgxcode.data.net.BridgeSse
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.FileSnapshotPersistence
import com.twentygx.tgxcode.data.repo.SnapshotKeeper
import com.twentygx.tgxcode.data.repo.OrchestratorStore
import com.twentygx.tgxcode.data.repo.StatusStore
import com.twentygx.tgxcode.data.repo.WorkspaceStore
import com.twentygx.tgxcode.data.settings.SettingsStore
import com.twentygx.tgxcode.data.settings.SudoKeyCipher
import com.twentygx.tgxcode.widget.WidgetFeeder
import com.twentygx.tgxcode.data.sudo.PrefsSlot
import com.twentygx.tgxcode.data.sudo.SudoDevices
import com.twentygx.tgxcode.data.sudo.SudoKeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Manual dependency injection. Six objects and one graph — Hilt would be more
 * ceremony than the problem has.
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(context.applicationContext)

    /**
     * The active config, kept hot so the interceptors can read it synchronously.
     * DataStore is suspend-only, and an interceptor cannot suspend.
     */
    val config: StateFlow<BridgeConfig?> =
        settings.config.stateIn(appScope, SharingStarted.Eagerly, null)

    val stayConnected: StateFlow<Boolean> =
        settings.stayConnected.stateIn(appScope, SharingStarted.Eagerly, false)

    /**
     * Hot from process start, so an activity opening a moment later usually composes
     * its first frame in the chosen theme rather than the default one, and the main
     * window and a bubble share one value.
     */
    val theme: StateFlow<com.twentygx.tgxcode.data.settings.ThemePrefs> =
        settings.theme.stateIn(appScope, SharingStarted.Eagerly, com.twentygx.tgxcode.data.settings.ThemePrefs())

    private val clients = BridgeClients(
        tokenProvider = { config.value?.token },
        accessProvider = { config.value?.access },
    )

    val api = BridgeApi(clients, configProvider = { config.value })

    /** The Images sheet's pictures, kept on disk by content hash. */
    val chatImages = ChatImageCache(api, java.io.File(appContext.cacheDir, "chat-images"))

    private val sse = BridgeSse(clients, configProvider = { config.value })

    val repository = BridgeRepository(api, sse, appScope)

    /**
     * The cold-start paint: [repository]'s sessions and board from the last run, until
     * the bridge answers. Keyed by the stored origin, deleted with "Forget this bridge".
     */
    val snapshots = SnapshotKeeper(
        repository,
        FileSnapshotPersistence(java.io.File(appContext.filesDir, "snapshot/sessions.json")),
        origins = settings.origin,
        scope = appScope,
    ).also { it.start() }

    /** Quota and the notification log — account-wide, hung off [repository]'s fan-out. */
    val status = StatusStore(api, repository, appScope)

    /**
     * This phone's sudo device: linked from the computer, approving with its own key,
     * which is sealed by the Keystore and never leaves this object but in one header.
     */
    val sudoDevices = SudoDevices(
        api,
        repository,
        SudoKeyStore(PrefsSlot(appContext), SudoKeyCipher),
        appScope,
        origin = { config.value?.origin },
    ).also { devices -> appScope.launch { config.collect { devices.originChanged() } } }

    /** Scheduled messages, snippets and schedules — whole payloads, pushed. */
    val workspace = WorkspaceStore(api, repository, appScope)

    /** Orchestrators: each one's payload, and the list a task can be handed to. */
    val orchestrators = OrchestratorStore(api, repository, appScope)

    /** APKs the desktop queues for this phone, installed through PackageInstaller. */
    val phoneInstalls = PhoneInstaller(appContext, api, repository, settings, config, appScope)

    /** What keeps installs arriving with the app closed, and the Settings card that says so. */
    val background = BackgroundHealth(
        appContext, repository, phoneInstalls, settings, stayConnected, clients.streamPulse, appScope,
        onNetworkChanged = ::onNetworkChanged,
    )

    /** Feeds the home-screen widget from [repository]; see [WidgetFeeder]. */
    val widget = WidgetFeeder(appContext, repository, appScope)

    /** Each session's unsent draft, and the messages waiting for the bridge. */
    val composer = ComposerStore(DataStoreComposerPersistence(appContext), appScope)

    /** Sends [composer]'s queue as soon as the bridge is reachable again. */
    val outbox = Outbox(
        store = composer,
        deliver = { item ->
            repository.deliver(
                sessionId = item.sessionId,
                text = item.text,
                mode = item.mode,
                model = item.model,
                effort = item.effort,
                attachments = item.attachments,
            )
        },
        connection = repository.connection,
        scope = appScope,
        onReturned = { item, why ->
            val title = repository.titleOf(item.sessionId) ?: "a session"
            repository.report("A queued message to $title did not send: $why. It's back in the draft.", isError = true)
        },
    )

    /** Reads picked files off the phone. */
    val attachmentSource = AttachmentSource(appContext)

    /** Sends them up, one per request. */
    val uploader = Uploader(attachmentSource, api)

    /** Called from the connectivity callback: pooled sockets outlive their network. */
    fun onNetworkChanged() = clients.evictPooledConnections()

    /** For answering from a notification, where the ANR budget is ~10s. */
    val notificationClient get() = clients.notificationAction
}
