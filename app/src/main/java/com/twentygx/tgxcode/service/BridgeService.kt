package com.twentygx.tgxcode.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.twentygx.tgxcode.TgxApp
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.background.BackgroundRules
import com.twentygx.tgxcode.data.model.Ask
import com.twentygx.tgxcode.data.model.AskKind
import com.twentygx.tgxcode.data.model.Overview
import com.twentygx.tgxcode.data.model.SecretAsk
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.ConnState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers

/**
 * Holds the SSE connection while the app is backgrounded, and turns asks into
 * notifications.
 *
 * This is the whole reason for a native client. From `docs/api.md`:
 *
 * > With no SSE client attached, an ask is denied immediately — there is nobody to
 * > ask. A connected phone is what makes a session answerable when nobody is at the
 * > desk.
 *
 * A web page cannot do this; `web/mobile.js` deliberately tears its `EventSource`
 * down when backgrounded because a backgrounded stream is not reliably alive. So the
 * app *is* the push channel, and needs no FCM and no bridge-side work.
 *
 * **Why `specialUse` and not `dataSync`.** `dataSync` is the semantic near-fit, but
 * on Android 15+ it is capped at six hours per 24, and the quota only refills when
 * the app is brought to the foreground — which defeats the exact case this exists
 * for, a phone on a table overnight. It also cannot be started from
 * `BOOT_COMPLETED` at API 35+. `specialUse` costs a Play Store review of the
 * declared justification, which does not apply to an app installed over adb.
 */
class BridgeService : Service() {

    private var scope: CoroutineScope? = null
    private var lease: AutoCloseable? = null
    private var job: Job? = null

    /** Sessions we currently hold a notification for, so stale ones can be cleared. */
    private val shown = mutableMapOf<String, Ask>()

    /** Of [shown], those posted silently because an orchestrator is carrying them. */
    private val quietShown = mutableSetOf<String>()

    /** Sudo asks with a notification up, by session. Apart from [shown]: both can be up. */
    private val sudoShown = mutableMapOf<String, SudoAsk>()

    /** Secret asks with a notification up, by session. */
    private val secretShown = mutableMapOf<String, SecretAsk>()

    /**
     * Whether a fresh ask on [sessionId] is its orchestrator's to answer. The board says
     * so once it has caught up; until then, a worker whose orchestrator is listed and
     * not paused is taken to be carried — the bridge's own starting assumption.
     */
    private fun carried(repo: com.twentygx.tgxcode.data.repo.BridgeRepository, sessionId: String): Boolean {
        repo.board.value?.sessions?.firstOrNull { it.sessionId == sessionId && it.ask != null }?.let {
            return it.askForOrchestrator
        }
        val worker = repo.sessions.value.firstOrNull { it.sessionId == sessionId }?.worker ?: return false
        if (worker.closed) return false
        val host = repo.sessions.value.firstOrNull { it.sessionId == worker.orchestratorId } ?: return false
        return host.orchestrator?.paused == false
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Set when Android refused the foreground start, so nothing else runs. */
    private var refused = false

    /** Keeps the CPU up while the connection comes back. See [BackgroundRules.holdAwake]. */
    private val wakeLock: PowerManager.WakeLock? by lazy {
        getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TGXCode:reconnect")
            ?.apply { setReferenceCounted(false) }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as TgxApp
        try {
            startForeground(connecting())
        } catch (t: Throwable) {
            // ForegroundServiceStartNotAllowedException, most often on a START_STICKY
            // restart after Android or the OEM's battery manager killed the process:
            // the system recreates the service from the background, where a foreground
            // start needs an exemption (the battery one, usually). Uncaught, this
            // crashed the process, and the restart after that crashed again. The
            // fallback check takes over until the app is next opened.
            Tgx.w("connection service could not go foreground: ${t.javaClass.simpleName}: ${t.message}")
            refused = true
            InstallCheckWorker.checkNow(this)
            stopSelf()
            return
        }
        _running.value = true

        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = serviceScope
        lease = app.container.repository.acquire()
        Tgx.d("service started")

        job = serviceScope.launch {
            launch { watchConnection(app) }
            launch { watchAsks(app) }
            launch { watchStalls(app) }
            launch {
                val c = app.container
                RequestedNotifier(this@BridgeService, c.repository, c.api, c.settings) { c.status.projectColors.value }.run()
            }
        }
    }

    private suspend fun watchConnection(app: TgxApp) {
        var outageStartedAt: Long? = null
        app.container.repository.connection.collectLatest { state ->
            // The backoff's `delay` does not run while the CPU sleeps, so without this a
            // stream that drops with the screen off stays dropped until something else
            // wakes the phone. For the first couple of minutes of an outage only.
            val now = SystemClock.elapsedRealtime()
            val down = state == ConnState.Offline || state == ConnState.Connecting
            outageStartedAt = if (down) outageStartedAt ?: now else null
            if (BackgroundRules.holdAwake(state, outageStartedAt, now)) {
                wakeLock?.acquire(BackgroundRules.WAKE_DURING_OUTAGE_MILLIS - (now - outageStartedAt!!))
            } else {
                wakeLock?.takeIf { it.isHeld }?.release()
            }

            val waiting = app.container.repository.board.value?.waiting ?: 0
            val notice = when (state) {
                ConnState.Live -> AskNotifications.ServiceState(
                    "Connected",
                    if (waiting > 0) {
                        "$waiting session${if (waiting == 1) "" else "s"} need you"
                    } else {
                        "Nothing waiting"
                    },
                )
                ConnState.Connecting -> AskNotifications.ServiceState(
                    "Reconnecting…",
                    "Asks are auto-denied while disconnected",
                )
                // Deliberately not the Connecting copy. "Asks are auto-denied" is
                // exactly what this mode prevents — the stream socket is held open
                // precisely so the bridge still counts a viewer — so borrowing that
                // line here would be a lie in the one place the user checks.
                ConnState.Polling -> AskNotifications.ServiceState(
                    if (waiting > 0) {
                        "Checking — $waiting session${if (waiting == 1) "" else "s"} need you"
                    } else {
                        "Checking every few seconds"
                    },
                    "Live stream isn't getting through on this network",
                )
                ConnState.NotPaired -> AskNotifications.ServiceState(
                    "Not paired",
                    "This device has no token",
                )
                ConnState.AccessDenied -> AskNotifications.ServiceState(
                    "Blocked by Cloudflare Access",
                    "Check the service token in Settings — asks are being auto-denied",
                )
                else -> AskNotifications.ServiceState(
                    "Not connected",
                    "Asks will be auto-denied",
                )
            }
            startForeground(notice)
        }
    }

    /**
     * Three sources have to agree, and the third is the one that is easy to miss.
     *
     * 1. A `permission-request` raises a notification.
     * 2. A `permission-resolved` cancels it — somebody answered at the desk.
     * 3. **Reconnect reconciliation.** Nothing replays, so a resolution that fired
     *    into a closed socket is gone forever. After every board refresh, cancel any
     *    notification the board no longer lists as blocked. Without this a phone that
     *    lost signal for ten minutes offers to allow something decided long ago —
     *    worse than no notification at all.
     *
     * An orchestrator's worker is the one exception to "loud": its orchestrator is
     * expected to answer, so the notification is posted silently while the board says
     * the ask is the orchestrator's, and re-posted aloud once it turns `you` — stuck.
     */
    private suspend fun watchAsks(app: TgxApp) {
        val repo = app.container.repository
        val context: Context = this

        scope?.launch {
            repo.askEvents.collect { event ->
                when (event) {
                    is StreamEvent.PermissionRequested -> {
                        val ask = event.ask
                        val id = ask.sessionId ?: return@collect
                        shown[id] = ask
                        val quiet = carried(repo, id)
                        if (quiet) quietShown += id else quietShown -= id
                        AskNotifications.show(context, ask, repo.titleOf(id), quiet)
                    }
                    is StreamEvent.PermissionResolved -> {
                        shown.remove(event.sessionId)
                        quietShown -= event.sessionId
                        AskNotifications.cancel(context, event.sessionId)
                    }
                    // Never quiet: an orchestrator has no password to give.
                    is StreamEvent.SudoAsked -> {
                        val ask = event.ask
                        val id = ask.sessionId ?: return@collect
                        sudoShown[id] = ask
                        AskNotifications.showSudo(context, ask, repo.titleOf(id))
                    }
                    is StreamEvent.SudoResolved -> {
                        val id = event.sessionId ?: return@collect
                        // By id: a wrong password's retry is a new ask, already up.
                        if (sudoShown[id]?.id == event.id) {
                            sudoShown.remove(id)
                            AskNotifications.cancelSudo(context, id)
                        }
                    }
                    // Never quiet either: an orchestrator is never asked for a secret.
                    is StreamEvent.SecretAsked -> {
                        val ask = event.ask
                        val id = ask.sessionId ?: return@collect
                        secretShown[id] = ask
                        AskNotifications.showSecret(context, ask, repo.titleOf(id))
                    }
                    is StreamEvent.SecretResolved -> {
                        val id = event.sessionId ?: return@collect
                        if (secretShown[id]?.id == event.id) {
                            secretShown.remove(id)
                            AskNotifications.cancelSecret(context, id)
                        }
                    }
                    else -> Unit
                }
            }
        }

        repo.board.collectLatest { board ->
            if (board == null) return@collectLatest
            // A sudo or secret ask rides the same `ask` slot, but is answered elsewhere and
            // notified apart; `AskNotifications.show` would offer Allow for it against
            // /permission.
            val blocked = board.sessions.mapNotNull { card ->
                card.ask?.takeIf { it.askKind != AskKind.Sudo && it.askKind != AskKind.Secret }
                    ?.let { card.sessionId to it.copy(sessionId = card.sessionId) }
            }.toMap()
            reconcileSudo(board, repo, context)
            reconcileSecret(board, repo, context)
            val carriedNow = board.sessions.filter { it.askForOrchestrator }.map { it.sessionId }.toSet()

            // Raise anything the board knows about that we missed — and say aloud a
            // worker's ask its orchestrator has stopped getting to.
            for ((sessionId, ask) in blocked) {
                val quiet = sessionId in carriedNow
                val louder = sessionId in quietShown && !quiet
                if (shown[sessionId]?.requestId != ask.requestId || louder) {
                    shown[sessionId] = ask
                    if (quiet) quietShown += sessionId else quietShown -= sessionId
                    AskNotifications.show(context, ask, repo.titleOf(sessionId), quiet)
                }
            }
            quietShown.retainAll(blocked.keys)
            // Clear anything that is no longer blocked.
            for (sessionId in shown.keys - blocked.keys) {
                AskNotifications.cancel(context, sessionId)
            }
            shown.keys.retainAll(blocked.keys)
        }
    }

    /**
     * The same reconciliation for sudo, with one difference: a card carries a sudo ask
     * only when nothing else is pending, so a card showing a permission ask says nothing
     * about the sudo one, and only a session with no ask at all clears it.
     */
    private fun reconcileSudo(board: Overview, repo: BridgeRepository, context: Context) {
        val cards = board.sessions.associateBy { it.sessionId }
        for (card in board.sessions) {
            val sudo = card.ask?.sudo?.takeIf { card.ask.askKind == AskKind.Sudo } ?: continue
            if (sudoShown[card.sessionId]?.id != sudo.id) {
                val stamped = sudo.copy(sessionId = card.sessionId)
                sudoShown[card.sessionId] = stamped
                AskNotifications.showSudo(context, stamped, repo.titleOf(card.sessionId))
            }
        }
        for (sessionId in sudoShown.keys.filter { cards[it]?.ask == null }) {
            AskNotifications.cancelSudo(context, sessionId)
            sudoShown.remove(sessionId)
        }
    }

    /** [reconcileSudo] for a secret ask, which rides the same slot on the same terms. */
    private fun reconcileSecret(board: Overview, repo: BridgeRepository, context: Context) {
        val cards = board.sessions.associateBy { it.sessionId }
        for (card in board.sessions) {
            val secret = card.ask?.secret?.takeIf { card.ask.askKind == AskKind.Secret } ?: continue
            if (secretShown[card.sessionId]?.id != secret.id) {
                val stamped = secret.copy(sessionId = card.sessionId)
                secretShown[card.sessionId] = stamped
                AskNotifications.showSecret(context, stamped, repo.titleOf(card.sessionId))
            }
        }
        for (sessionId in secretShown.keys.filter { cards[it]?.ask == null }) {
            AskNotifications.cancelSecret(context, sessionId)
            secretShown.remove(sessionId)
        }
    }

    /** One notification per crossing into stalled; the crossing back takes it down. */
    private suspend fun watchStalls(app: TgxApp) {
        val repo = app.container.repository
        repo.events.collect { event ->
            if (event !is StreamEvent.RunnerStalled) return@collect
            if (event.stalled) {
                AskNotifications.showStalled(
                    this,
                    event.sessionId,
                    repo.titleOf(event.sessionId),
                    event.stalledAfterMs?.let { it / 60_000 },
                )
            } else {
                AskNotifications.cancelStalled(this, event.sessionId)
            }
        }
    }

    private fun connecting() =
        AskNotifications.ServiceState("Connecting…", "Holding a connection to the bridge")

    private fun startForeground(state: AskNotifications.ServiceState) {
        ServiceCompat.startForeground(
            this,
            AskNotifications.SERVICE_ID,
            AskNotifications.serviceNotification(this, state),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int =
        if (refused) START_NOT_STICKY else START_STICKY

    /**
     * Defensive: `specialUse` has no documented timeout, but implementing this costs
     * nothing and is insurance against a future platform change. A dataSync service
     * that ignores it takes a fatal RemoteServiceException.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Tgx.w("foreground service timed out — stopping cleanly")
        stopSelf()
    }

    override fun onDestroy() {
        Tgx.d("service stopping")
        _running.value = false
        wakeLock?.takeIf { it.isHeld }?.release()
        lease?.close()
        lease = null
        job?.cancel()
        scope?.cancel()
        scope = null
        shown.keys.forEach { AskNotifications.cancel(this, it) }
        shown.clear()
        sudoShown.keys.forEach { AskNotifications.cancelSudo(this, it) }
        sudoShown.clear()
        secretShown.keys.forEach { AskNotifications.cancelSecret(this, it) }
        secretShown.clear()
        super.onDestroy()
    }

    companion object {
        private val _running = MutableStateFlow(false)

        /** Whether the service is up in this process — the Settings card's first row. */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /**
         * False when Android refused: from the background, without an exemption, it
         * may. The caller falls back to [InstallCheckWorker].
         */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, BridgeService::class.java))
            true
        } catch (t: Throwable) {
            Tgx.w("connection service not started: ${t.javaClass.simpleName}: ${t.message}")
            false
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BridgeService::class.java))
        }
    }
}
