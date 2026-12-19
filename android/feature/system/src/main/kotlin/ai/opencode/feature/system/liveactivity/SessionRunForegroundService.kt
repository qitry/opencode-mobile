package ai.opencode.feature.system.liveactivity

import ai.opencode.core.dependencies.dependency
import ai.opencode.core.log.AppLog
import ai.opencode.core.sharing.SharedKey
import ai.opencode.core.sharing.shared
import ai.opencode.feature.system.R
import ai.opencode.feature.system.SessionDirectory
import ai.opencode.feature.system.liveactivity.SessionActivityAttributes.ContentState
import ai.opencode.feature.system.liveactivity.SessionActivityAttributes.ContentState.Phase
import ai.opencode.server.OpenCodeClient
import ai.opencode.server.OpenCodeServer
import ai.opencode.feature.system.notifications.SystemNotificationChannels
import ai.opencode.server.ServerSharedKeys
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The run state the foreground service owns while a session is active in the background. */
internal data class SessionRunServiceState(
    val activityID: String,
    val attributes: SessionActivityAttributes,
    val content: ContentState,
    val sawActive: Boolean = false,
)

@Serializable
private data class PersistedSessionRun(
    val activityID: String,
    val serverKey: String,
    val sessionID: String,
    val title: String,
    val phase: String,
    val step: String? = null,
    val preview: String? = null,
    val startedAtMillis: Long,
    val sawActive: Boolean = false,
) {
    fun toState(): SessionRunServiceState = SessionRunServiceState(
        activityID = activityID,
        attributes = SessionActivityAttributes(serverKey = serverKey, sessionID = sessionID),
        content = ContentState(
            title = title,
            phase = Phase.entries.firstOrNull { it.rawValue == phase } ?: Phase.working,
            step = step,
            preview = preview,
            startedAt = Instant.ofEpochMilli(startedAtMillis),
        ),
        sawActive = sawActive,
    )

    companion object {
        fun from(state: SessionRunServiceState) = PersistedSessionRun(
            activityID = state.activityID,
            serverKey = state.attributes.serverKey,
            sessionID = state.attributes.sessionID,
            title = state.content.title,
            phase = state.content.phase.rawValue,
            step = state.content.step,
            preview = state.content.preview,
            startedAtMillis = state.content.startedAt.toEpochMilli(),
            sawActive = state.sawActive,
        )
    }
}

/** Minimal run state persisted so a restarted service can stop cleanly; cleared on app launch. */
internal object SessionRunServiceStore {
    private val key = SharedKey.appStorage("session-run-service", "")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun load(): SessionRunServiceState? {
        val text = shared(key).value
        if (text.isEmpty()) return null
        val saved = runCatching { json.decodeFromString<PersistedSessionRun>(text) }.getOrNull() ?: return null
        return saved.toState()
    }

    fun save(state: SessionRunServiceState) {
        shared(key).set(json.encodeToString(PersistedSessionRun.from(state)))
    }

    fun clear() {
        shared(key).set("")
    }
}

/** What one background poll learned about a followed run. */
internal sealed interface SessionRunPoll {
    data class Update(val content: ContentState, val sawActive: Boolean) : SessionRunPoll
    data class Unchanged(val sawActive: Boolean) : SessionRunPoll
    data class End(val sawActive: Boolean) : SessionRunPoll
    data class Failure(val sawActive: Boolean, val reason: String) : SessionRunPoll
}

/**
 * Reads the server for a tracked run while the app is in the background: its title, whether it is
 * running, whether it waits on input, and its final outcome and opening line once it settles.
 */
internal class SessionRunPoller(
    private val client: OpenCodeClient,
    private val serverFor: (serverKey: String) -> OpenCodeServer?,
) {
    suspend fun poll(attributes: SessionActivityAttributes, content: ContentState, sawActive: Boolean): SessionRunPoll {
        val server = serverFor(attributes.serverKey) ?: return SessionRunPoll.End(sawActive)
        val session = try {
            client.getSession(server, attributes.sessionID)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return SessionRunPoll.Failure(sawActive, error::class.java.simpleName)
        }
        val active = try {
            client.isSessionActive(server, attributes.sessionID)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return SessionRunPoll.Failure(sawActive, error::class.java.simpleName)
        }
        val requests = try {
            client.familyPendingRequests(server, listOf(attributes.sessionID), session.directory)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        val needsInput = requests?.let { it.permissions.isNotEmpty() || it.forms.isNotEmpty() } == true
        val saw = sawActive || active || needsInput
        val title = session.title.ifEmpty { content.title }
        if (needsInput) {
            val next = content.copy(title = title, phase = Phase.needsInput, step = null, preview = null)
            return if (next == content) SessionRunPoll.Unchanged(saw) else SessionRunPoll.Update(next, saw)
        }
        if (active) {
            val next = content.copy(
                title = title,
                phase = Phase.working,
                step = if (content.phase == Phase.working) content.step else null,
                preview = null,
            )
            return if (next == content) SessionRunPoll.Unchanged(saw) else SessionRunPoll.Update(next, saw)
        }
        val items = try {
            client.transcript(server, attributes.sessionID, SessionLiveActivity.SETTLED_READ_LIMIT)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return SessionRunPoll.Failure(saw, error::class.java.simpleName)
        }
        val outcome = SessionLiveActivity.outcome(items)
        if (outcome == SessionLiveActivity.Outcome.interrupted) return SessionRunPoll.End(saw)
        if (outcome == SessionLiveActivity.Outcome.failed) {
            val next = content.copy(title = title, phase = Phase.failed, step = null, preview = null)
            return SessionRunPoll.Update(next, saw)
        }
        if (outcome == SessionLiveActivity.Outcome.done || saw) {
            val next = content.copy(
                title = title,
                phase = Phase.done,
                step = null,
                preview = SessionLiveActivity.simplePreview(items),
            )
            return SessionRunPoll.Update(next, saw)
        }
        return SessionRunPoll.Unchanged(saw)
    }
}

/** Starts, updates and stops the foreground service that keeps a background run's notification current. */
internal object SessionRunForegroundServiceController {
    @Volatile private var running = false
    @Volatile private var service: SessionRunForegroundService? = null

    fun attach(instance: SessionRunForegroundService) {
        service = instance
    }

    fun detach(instance: SessionRunForegroundService) {
        if (service === instance) {
            service = null
            running = false
        }
    }

    fun markRunning(value: Boolean) {
        running = value
    }

    fun start(context: Context, state: SessionRunServiceState) {
        val active = service
        if (active != null) {
            active.requestUpdate(state)
            return
        }
        val app = context.applicationContext
        try {
            if (running) {
                app.startService(SessionRunForegroundService.intent(app, SessionRunForegroundService.ACTION_UPDATE, state))
            } else {
                app.startForegroundService(SessionRunForegroundService.intent(app, SessionRunForegroundService.ACTION_START, state))
                running = true
            }
        } catch (error: Exception) {
            running = false
            AppLog.app.error { "Session run service couldn't start: ${error::class.java.simpleName}" }
        }
    }

    fun update(context: Context, state: SessionRunServiceState) {
        val active = service
        if (active != null) {
            active.requestUpdate(state)
            return
        }
        if (!running) {
            start(context, state)
            return
        }
        val app = context.applicationContext
        try {
            app.startService(SessionRunForegroundService.intent(app, SessionRunForegroundService.ACTION_UPDATE, state))
        } catch (error: Exception) {
            running = false
            AppLog.app.error { "Session run service couldn't update: ${error::class.java.simpleName}" }
        }
    }

    fun stop(context: Context, keepNotification: Boolean) {
        val active = service
        if (active != null) {
            active.requestStop(keepNotification)
            return
        }
        val app = context.applicationContext
        if (!running) {
            runCatching { app.stopService(Intent(app, SessionRunForegroundService::class.java)) }
            return
        }
        try {
            app.startService(
                SessionRunForegroundService.intent(app, SessionRunForegroundService.ACTION_STOP, keepNotification = keepNotification),
            )
        } catch (error: Exception) {
            running = false
            AppLog.app.notice { "Session run service couldn't stop cleanly: ${error::class.java.simpleName}" }
            runCatching { app.stopService(Intent(app, SessionRunForegroundService::class.java)) }
        }
    }
}

/**
 * Keeps the process alive while a session run is active in the background, and polls the server
 * when the app's stream isn't driving updates, so the run's notification reaches Needs input, Done
 * or Failed even while the app is away.
 */
class SessionRunForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var state: SessionRunServiceState? = null
    private var pollJob: Job? = null
    private var isForeground = false
    private var pendingForegroundStart = false

    override fun onCreate() {
        super.onCreate()
        SessionRunForegroundServiceController.attach(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    internal fun requestUpdate(state: SessionRunServiceState) {
        scope.launch { applyState(state, startId = null) }
    }

    internal fun requestStop(keepNotification: Boolean) {
        scope.launch { stopRun(keepNotification = keepNotification, startId = null) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.getBooleanExtra(EXTRA_FOREGROUND_START, false) == true) pendingForegroundStart = true
        when (intent?.action) {
            ACTION_STOP -> {
                val keep = intent.getBooleanExtra(EXTRA_KEEP_NOTIFICATION, false)
                stopRun(keepNotification = keep, startId = startId)
            }
            ACTION_START, ACTION_UPDATE -> {
                val incoming = fromIntent(intent)
                if (incoming == null || incoming.content.phase.isSettled) {
                    stopRun(keepNotification = false, startId = startId)
                } else {
                    applyState(incoming, startId)
                }
            }
            else -> {
                val restored = SessionRunServiceStore.load()
                if (restored == null || restored.content.phase.isSettled) {
                    stopRun(keepNotification = false, startId = startId)
                } else {
                    applyState(restored, startId)
                    scope.launch {
                        LiveSessionActivity.shared.enqueue(LiveSessionActivity.Request.Update(restored.content, restored.attributes))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun applyState(next: SessionRunServiceState, startId: Int?) {
        val previous = state
        val merged = if (previous != null && previous.attributes == next.attributes) {
            next.copy(sawActive = previous.sawActive || next.sawActive)
        } else {
            next
        }
        state = merged
        SessionRunServiceStore.save(merged)
        val notification = try {
            SessionRunLiveActivity.notification(
                this,
                merged.activityID,
                merged.attributes,
                merged.content,
                LiveVoiceActivity.STALE_INTERVAL,
            )
        } catch (error: Exception) {
            AppLog.app.error { "Session run notification couldn't build: ${error::class.java.simpleName}" }
            satisfyForegroundStart()
            stopRun(keepNotification = false, startId = startId)
            return
        }
        try {
            startForeground(SessionRunLiveActivity.NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            isForeground = true
            pendingForegroundStart = false
            SessionRunForegroundServiceController.markRunning(true)
        } catch (error: Exception) {
            AppLog.app.error { "Session run service couldn't enter foreground: ${error::class.java.simpleName}" }
            isForeground = false
            pendingForegroundStart = false
            SessionRunForegroundServiceController.markRunning(false)
            if (startId != null) stopSelf(startId) else stopSelf()
            return
        }
        if (previous == null || previous.attributes != merged.attributes) {
            AppLog.app.info { "session_run_service_started session=${merged.attributes.sessionID} phase=${merged.content.phase.rawValue}" }
        } else if (previous.content != merged.content) {
            AppLog.app.debug { "session_run_service_updated phase=${merged.content.phase.rawValue}" }
        }
        ensurePolling()
    }

    private fun ensurePolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            var lastFailure: String? = null
            while (isActive) {
                val current = state ?: break
                if (current.content.phase.isSettled) break
                val foreground = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                if (!foreground) {
                    val poller = SessionRunPoller(dependency(OpenCodeClient), ::resolveServer)
                    when (val result = poller.poll(current.attributes, current.content, current.sawActive)) {
                        is SessionRunPoll.Update -> {
                            lastFailure = null
                            val next = current.copy(content = result.content, sawActive = result.sawActive)
                            state = next
                            SessionRunServiceStore.save(next)
                            LiveSessionActivity.shared.enqueue(LiveSessionActivity.Request.Update(result.content, current.attributes))
                            if (result.content.phase.isSettled) break
                        }
                        is SessionRunPoll.Unchanged -> {
                            lastFailure = null
                            if (result.sawActive != current.sawActive) {
                                val next = current.copy(sawActive = result.sawActive)
                                state = next
                                SessionRunServiceStore.save(next)
                            }
                        }
                        is SessionRunPoll.End -> {
                            lastFailure = null
                            SessionRunServiceStore.clear()
                            LiveSessionActivity.shared.enqueue(LiveSessionActivity.Request.Update(null, null))
                            break
                        }
                        is SessionRunPoll.Failure -> {
                            if (lastFailure != result.reason) {
                                lastFailure = result.reason
                                AppLog.app.notice { "Session run poll failed: ${result.reason}" }
                            }
                        }
                    }
                }
                delay(POLL_INTERVAL)
            }
        }
    }

    private fun resolveServer(serverKey: String): OpenCodeServer? {
        val servers = shared(ServerSharedKeys.savedServers).value + listOfNotNull(shared(ServerSharedKeys.savedServer).value)
        return servers.firstOrNull { SessionDirectory.serverKey(it.persistenceID) == serverKey }
    }

    private fun stopRun(keepNotification: Boolean, startId: Int?) {
        pollJob?.cancel()
        pollJob = null
        if (state != null) {
            AppLog.app.info { "session_run_service_stopped keep=$keepNotification" }
        }
        state = null
        SessionRunServiceStore.clear()
        satisfyForegroundStart()
        stopForeground(if (keepNotification) STOP_FOREGROUND_DETACH else STOP_FOREGROUND_REMOVE)
        isForeground = false
        SessionRunForegroundServiceController.markRunning(false)
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    /** A service started with startForegroundService must call startForeground before stopping. */
    private fun satisfyForegroundStart() {
        if (!pendingForegroundStart || isForeground) return
        pendingForegroundStart = false
        runCatching {
            startForeground(SessionRunLiveActivity.NOTIFICATION_ID, fallbackNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            isForeground = true
        }
    }

    private fun fallbackNotification(): Notification {
        SystemNotificationChannels.ensure(this)
        return NotificationCompat.Builder(this, SystemNotificationChannels.SESSION_RUN)
            .setSmallIcon(R.drawable.ic_opencode_mark)
            .setContentTitle(getString(R.string.system_session_working))
            .setContentText(getString(R.string.system_session_working))
            .setOngoing(false)
            .setSilent(true)
            .setShowWhen(false)
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        AppLog.app.notice { "session_run_service_timeout" }
        stopRun(keepNotification = false, startId = startId)
    }

    override fun onDestroy() {
        pollJob?.cancel()
        pollJob = null
        SessionRunForegroundServiceController.detach(this)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        internal const val ACTION_START = "ai.opencode.sessionrun.START"
        internal const val ACTION_UPDATE = "ai.opencode.sessionrun.UPDATE"
        internal const val ACTION_STOP = "ai.opencode.sessionrun.STOP"
        private const val EXTRA_ACTIVITY_ID = "activityID"
        private const val EXTRA_SERVER_KEY = "serverKey"
        private const val EXTRA_SESSION_ID = "sessionID"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_PHASE = "phase"
        private const val EXTRA_STEP = "step"
        private const val EXTRA_PREVIEW = "preview"
        private const val EXTRA_STARTED_AT = "startedAt"
        private const val EXTRA_SAW_ACTIVE = "sawActive"
        private const val EXTRA_KEEP_NOTIFICATION = "keepNotification"
        private const val EXTRA_FOREGROUND_START = "foregroundStart"

        internal val POLL_INTERVAL: Duration = 5.seconds

        internal fun intent(
            context: Context,
            actionName: String,
            state: SessionRunServiceState? = null,
            keepNotification: Boolean = false,
        ): Intent = Intent(context, SessionRunForegroundService::class.java).apply {
            setAction(actionName)
            if (actionName == ACTION_START) putExtra(EXTRA_FOREGROUND_START, true)
            if (state != null) {
                putExtra(EXTRA_ACTIVITY_ID, state.activityID)
                putExtra(EXTRA_SERVER_KEY, state.attributes.serverKey)
                putExtra(EXTRA_SESSION_ID, state.attributes.sessionID)
                putExtra(EXTRA_TITLE, state.content.title)
                putExtra(EXTRA_PHASE, state.content.phase.rawValue)
                putExtra(EXTRA_STEP, state.content.step)
                putExtra(EXTRA_PREVIEW, state.content.preview)
                putExtra(EXTRA_STARTED_AT, state.content.startedAt.toEpochMilli())
                putExtra(EXTRA_SAW_ACTIVE, state.sawActive)
            }
            if (actionName == ACTION_STOP) putExtra(EXTRA_KEEP_NOTIFICATION, keepNotification)
        }

        private fun fromIntent(intent: Intent): SessionRunServiceState? {
            val activityID = intent.getStringExtra(EXTRA_ACTIVITY_ID) ?: return null
            val serverKey = intent.getStringExtra(EXTRA_SERVER_KEY) ?: return null
            val sessionID = intent.getStringExtra(EXTRA_SESSION_ID) ?: return null
            val title = intent.getStringExtra(EXTRA_TITLE) ?: return null
            val phase = intent.getStringExtra(EXTRA_PHASE)?.let { raw -> Phase.entries.firstOrNull { it.rawValue == raw } } ?: return null
            val startedAt = intent.getLongExtra(EXTRA_STARTED_AT, -1).takeIf { it >= 0 } ?: return null
            return SessionRunServiceState(
                activityID = activityID,
                attributes = SessionActivityAttributes(serverKey = serverKey, sessionID = sessionID),
                content = ContentState(
                    title = title,
                    phase = phase,
                    step = intent.getStringExtra(EXTRA_STEP),
                    preview = intent.getStringExtra(EXTRA_PREVIEW),
                    startedAt = Instant.ofEpochMilli(startedAt),
                ),
                sawActive = intent.getBooleanExtra(EXTRA_SAW_ACTIVE, false),
            )
        }
    }
}
