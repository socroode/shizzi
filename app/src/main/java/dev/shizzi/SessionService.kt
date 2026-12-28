package dev.shizzi

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class SessionService : Service() {

    // Serialize lifecycle and status callbacks with Android's service commands.
    // Binder calls and account persistence run on IO, not on this dispatcher.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller = TetherClient()
    private val notification by lazy { SessionNotification(this) }
    private val statusPoller = SessionStatusPoller(scope, controller)
    private val clientAppInfo by lazy { inspectClientAppAsset(this) }
    private val messagingServer by lazy {
        MessagingHttpServer(this) {
            (application as App).cybercafeStore.state.value.accounts
                .mapValues { (_, account) ->
                    MessagingAccount(
                        number = account.number,
                        name = account.name,
                        enabled = account.enabled,
                    )
                }
        }
    }
    private val adminFileTransferServer by lazy { AdminFileTransferServer(this) }

    private val internalState get() = sessionState

    private var isStopping = false
    private var wantsSession = false

    private var reportTo: AutomationCommand? = null

    private var startJob: Job? = null
    private var recoveryJob: Job? = null

    private var cybercafeJob: Job? = null

    private var generation = 0

    private val sessionLock = Mutex()
    private var usageLedger: UsageLedger? = null

    override fun onCreate() {
        super.onCreate()
        synchronized((application as App).cybercafeStore) { liveService = this }
        controller.onSessionLost = {
            scope.launch { recoverSession("service privilégié perdu (Shizuku)") }
        }
        if (!messagingServer.start()) {
            SessionLog.warn("messaging backend failed to start")
        } else {
            SessionLog.info("messaging backend ready on 127.0.0.1:${MessagingHttpServer.PORT}")
        }
        if (!adminFileTransferServer.start()) {
            SessionLog.warn("admin file transfer backend failed to start")
        } else {
            SessionLog.info(
                "admin file transfer backend ready on 127.0.0.1:${AdminFileTransferServer.PORT}",
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shouldStop = intent?.action == ACTION_STOP
        wantsSession = !shouldStop
        val report = intent?.getStringExtra(EXTRA_REPORT_AS)
            ?.let { runCatching { AutomationCommand.valueOf(it) }.getOrNull() }
        if (report != null) reportTo = report
        startForeground(
            NOTIFICATION_ID,
            notification.build(
                SessionUiState(status = UiStatus.LOADING),
                shouldStop || isStopping,
            ),
        )

        if (!shouldStop && MediaPrefs.isEnabled(this)) {
            MediaServerService.start(this)
        }

        when {
            shouldStop && !isStopping -> stopSession()
            !shouldStop && !isStopping && recoveryJob?.isActive != true -> startSession()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startSession() {
        if (!wantsSession || isStopping || recoveryJob?.isActive == true) return
        if (internalState.value.isBusy) {
            announceOutcome()
            return
        }
        val attempt = ++generation
        internalState.update {
            it.copy(isBusy = true, status = UiStatus.LOADING, lastError = "", detail = "")
        }

        startJob = scope.launch {

            val settings = settingsStore().settings.first()

            val outcome = sessionLock.withLock {
                if (attempt != generation) return@launch
                runCatching { startControlledHotspot(settings) }
            }
            ensureActive()
            if (attempt != generation) return@launch

            outcome.exceptionOrNull()?.let { failure ->
                SessionLog.error(
                    "start failed in the app process: " +
                        "${failure.javaClass.name}: ${failure.message}",
                )
            }

            internalState.update { current -> current.applyOutcome(outcome) }
            publishState()
            announceOutcome()
            followStatus()
            followCybercafe()
        }
    }

    /**
     * The one loop that connects the durable accounts to the datapath:
     *
     * 1. read live counters and pending voucher claims;
     * 2. apply usage deltas to the shared account balances (exactly once);
     * 3. redeem claimed vouchers;
     * 4. push the policy only when something policy-relevant changed.
     *
     * Consumption no longer triggers a push: the datapath enforces the shared
     * balance live from the markers it receives. A policy push therefore runs
     * to completion (it is never cancelled by the next consumption update, the
     * old collectLatest ChildCancelledException) and the datapath is not
     * reconfigured every second.
     */
    private fun followCybercafe() {
        cybercafeJob?.cancel()
        cybercafeJob = scope.launch(Dispatchers.IO) {
            val store = (application as App).cybercafeStore
            val ledger = store.newUsageLedger().also { usageLedger = it }
            val rates = SessionRateMeter()
            var pushedRevision = Long.MIN_VALUE
            var pushedFreeMedia = false
            var pushedEpoch = Long.MIN_VALUE
            var lastPushMillis = 0L
            var pendingResults = emptyList<PortalClaimResult>()
            var pendingAdminResults = emptyList<AdminCommandResult>()
            val handledAdminCommandIds = linkedSetOf<String>()
            var nextMediaHealthCheckMillis = 0L
            var nextBatteryPollMillis = 0L
            var latestBattery = RouterBatteryState()
            var pushedBattery: RouterBatteryState? = null
            var pushedInternet: Boolean? = null

            while (internalState.value.status == UiStatus.CONNECTED) {
                val now = System.currentTimeMillis()

                if (now >= nextBatteryPollMillis) {
                    latestBattery = RouterBatteryReader.read(this@SessionService)
                    nextBatteryPollMillis = now + BATTERY_POLL_MS
                }

                if (MediaPrefs.isEnabled(this@SessionService) && now >= nextMediaHealthCheckMillis) {
                    if (!MediaNetwork.backendReachable()) {
                        SessionLog.warn("media backend health check failed; restarting local Media server")
                        MediaServerService.restart(this@SessionService)
                    }
                    nextMediaHealthCheckMillis = now + MEDIA_HEALTH_CHECK_MS
                }
                val snapshot = try {
                    parseLiveTrafficSnapshot(controller.trafficStats())
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    SessionLog.warn(
                        "cybercafe traffic poll failed: " +
                            "${failure.javaClass.simpleName}: ${failure.message}",
                    )
                    null
                }

                if (snapshot != null && snapshot.epoch != 0L) {
                    val restarted = store.absorbUsage(ledger, snapshot.epoch, snapshot.accountUsage)
                    if (restarted) SessionLog.info("cybercafe: datapath epoch ${snapshot.epoch}")

                    if (snapshot.portalRechargeClaims.isNotEmpty()) {
                        pendingResults = pendingResults + snapshot.portalRechargeClaims.map { claim ->
                            val outcome = try {
                                if (claim.purchaseRevision.isNotEmpty()) {
                                    store.purchaseClaim(claim.id, claim.accountNumber, claim.code,
                                        claim.purchaseRevision, now, MediaPrefs.isEnabled(this@SessionService))
                                } else {
                                    store.redeemVoucherClaim(claim.id, claim.accountNumber, claim.code, now)
                                }
                            } catch (failure: Exception) {
                                SessionLog.warn("account operation failed: " + failure.javaClass.simpleName)
                                RuleOutcome(store.state.value, false,
                                    "Enregistrement non confirmé. Vérifiez le solde avant de réessayer.")
                            }
                            PortalClaimResult(
                                ip = claim.ip,
                                code = claim.code,
                                success = outcome.success,
                                message = outcome.message,
                                id = claim.id, sessionId = claim.sessionId,
                            )
                        }
                        pendingResults = pendingResults.distinctBy { it.id + "|" + it.sessionId }

                    }

                    val freshAdminCommands = snapshot.adminCommands.filter {
                        handledAdminCommandIds.add(it.id)
                    }
                    if (freshAdminCommands.isNotEmpty()) {
                        pendingAdminResults = pendingAdminResults + freshAdminCommands.map {
                            processRemoteAdminCommand(
                                it,
                                store,
                                now,
                                this@SessionService,
                                snapshot.associatedClients,
                            )
                        }
                    }

                    while (handledAdminCommandIds.size > 512) handledAdminCommandIds.remove(handledAdminCommandIds.first())
                    publishLiveSessions(snapshot, store.state.value, rates, now)
                }

                val revision = store.policyRevision.value
                val freeMedia = MediaPrefs.isEnabled(this@SessionService) && MediaPrefs.freeAccess(this@SessionService)
                val due = revision != pushedRevision || freeMedia != pushedFreeMedia ||
                    ledger.epoch != pushedEpoch ||
                    pendingResults.isNotEmpty() ||
                    pendingAdminResults.isNotEmpty() ||
                    latestBattery != pushedBattery ||
                    upstreamAvailable() != pushedInternet ||
                    now - lastPushMillis >= CYBERCAFE_RESYNC_MS
                var pushFailed = false
                if (due) {
                    try {
                        val mediaFolders = MediaFolderStore.load(this@SessionService)
                            .map { folder ->
                                folder.copy(
                                    writable = folder.uri()?.let { uri ->
                                        MediaRemoteSources.isWritable(this@SessionService, uri)
                                    } == true,
                                )
                            }
                        controller.applyCybercafePolicies(
                            store.state.value,
                            ledger.epoch,
                            ledger.markers(),
                            pendingResults,
                            pendingAdminResults,
                            clientAppInfo.takeIf { it.available },
                            MediaPrefs.isEnabled(this@SessionService),
                            mediaFolders,
                            MediaIndex.summary(applicationContext),
                            latestBattery,
                            upstreamAvailable(),
                            (application as App).portalTlsStore.identity(),
                            freeMedia,
                        )
                        pushedRevision = revision
                        pushedFreeMedia = freeMedia
                        pushedEpoch = ledger.epoch
                        pushedBattery = latestBattery
                        pushedInternet = upstreamAvailable()
                        lastPushMillis = now
                        if (pendingResults.isNotEmpty()) {
                            runCatching { controller.ackPortalClaims(org.json.JSONArray(pendingResults.map { it.id }).toString()) }
                                .onFailure { SessionLog.warn("could not acknowledge portal claims: ${it.message}") }
                        }
                        pendingResults = emptyList()
                        pendingAdminResults = emptyList()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Throwable) {
                        pushFailed = true
                        SessionLog.warn(
                            "cybercafe policy sync failed: " +
                                "${failure.javaClass.simpleName}: ${failure.message}",
                        )
                    }
                }

                store.flushUsage(now)

                if (pushFailed) {
                    delay(CYBERCAFE_POLL_MS)
                } else {
                    // Wake early when an admin edit or recharge changes the policy.
                    withTimeoutOrNull(CYBERCAFE_POLL_MS) {
                        store.policyRevision.first { it != pushedRevision }
                    }
                }
            }
        }
    }

    private fun publishLiveSessions(
        snapshot: LiveTrafficSnapshot,
        state: CybercafeState,
        rates: SessionRateMeter,
        nowMillis: Long,
    ) {
        val keys = mutableSetOf<String>()
        val sessions = snapshot.portalAuthorizations.map { session ->
            val key = session.ip + "|" + session.startedAtMillis
            keys += key
            val (upBps, downBps) = rates.measure(key, session.upBytes, session.downBytes, nowMillis)
            val account = state.accounts[session.accountNumber]
            LiveSession(
                ip = session.ip,
                mac = session.mac,
                accountNumber = session.accountNumber,
                accountName = account?.name.orEmpty(),
                plan = account?.planLabel(nowMillis) ?: "Compte supprimé",
                authorized = session.authorized,
                limitDownloadBps = session.downloadBps,
                limitUploadBps = session.uploadBps,
                measuredDownloadBps = downBps,
                measuredUploadBps = upBps,
                sessionUpBytes = session.upBytes,
                sessionDownBytes = session.downBytes,
                startedAtMillis = session.startedAtMillis,
                presence = session.presence,
            )
        }
        rates.retain(keys)
        mutableLiveSessions.value = sessions
        mutableAttribution.value = snapshot.attribution
        mutableMediaDiagnostics.value = snapshot.mediaDiagnostics
    }

    private fun upstreamAvailable(): Boolean = runCatching {
        val manager = getSystemService(android.net.ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    private fun followStatus() {
        val attempt = generation
        statusPoller.follow(
            isConnected = { attempt == generation && internalState.value.status == UiStatus.CONNECTED },
            onStatus = { outcome ->
                if (attempt == generation) {
                    val status = internalState.value.applyOutcome(outcome)
                    if (status.watchdogRecoveryReason.isNotBlank()) {
                        recoverSession(status.watchdogRecoveryReason)
                    } else {
                        internalState.value = status
                        publishState()
                    }
                }
            },
        )
    }

    private suspend fun startControlledHotspot(settings: Settings): String {
        // Portal sessions are keyed to the IPv4 address of each client.
        SessionLog.info("cybercafe mode: hotspot IPv4-only")
        return controller.start(settings.isLogging, settings.vpnMode, ipv4Only = true)
    }

    private suspend fun stopAndSaveUsage() = withContext(Dispatchers.IO) {
        val store = (application as App).cybercafeStore
        val snapshot = parseLiveTrafficSnapshot(controller.stopAndTrafficStats())
        if (snapshot.epoch != 0L) {
            usageLedger?.let { store.absorbUsage(it, snapshot.epoch, snapshot.accountUsage) }
        }
        store.flushUsage(System.currentTimeMillis(), force = true)
    }

    private fun settingsStore(): SettingsStore =
        (application as App).settingsStore

    private fun stopSession() {
        isStopping = true
        val abandonedRecovery = recoveryJob
        abandonedRecovery?.cancel()
        recoveryJob = null
        val stopped = ++generation

        val abandoned = startJob
        startJob = null

        statusPoller.stop()
        val abandonedSync = cybercafeJob
        abandonedSync?.cancel()
        cybercafeJob = null
        clearLiveSessions()

        internalState.update {
            it.copy(isBusy = true, status = UiStatus.LOADING, detail = "Arrêt du hotspot en cours…")
        }

        publishState()

        scope.launch {
            abandonedRecovery?.cancelAndJoin()
            abandoned?.cancelAndJoin()
            abandonedSync?.cancelAndJoin()

            val shutdown = sessionLock.withLock {
                runCatching { stopAndSaveUsage() }.onSuccess {
                    // Only terminate the privileged daemon after the downstream
                    // has been confirmed stopped by TetherSession.
                    controller.unbindAndStopDaemon()
                }.onFailure { SessionLog.error("teardown failed: ${it.message}") }
            }

            if (shutdown.isFailure) {
                // Keep the foreground app and privileged datapath alive rather
                // than leaving a potentially open Wi-Fi with no policies.
                isStopping = false
                internalState.update {
                    it.copy(
                        isBusy = false,
                        status = UiStatus.ERROR,
                        lastError = "Arrêt non confirmé : moteur réseau conservé pour la sécurité.",
                    )
                }
                publishState()
                return@launch
            }
            internalState.update { it.asStopped() }
            isStopping = false
            publishState()
            if (wantsSession) {
                startSession()
            } else {
                announceOutcome()
                if (stopped == generation) stopSelf()
            }
        }
    }

    private fun recoverSession(reason: String) {
        if (!wantsSession || isStopping || recoveryJob?.isActive == true) return
        val attempt = ++generation
        val abandonedStart = startJob
        abandonedStart?.cancel()
        startJob = null
        statusPoller.stop()
        val abandonedSync = cybercafeJob
        abandonedSync?.cancel()
        cybercafeJob = null
        clearLiveSessions()

        SessionLog.warn("hotspot automatic recovery requested: $reason")
        internalState.update {
            it.copy(
                isBusy = true,
                status = UiStatus.LOADING,
                interfaceName = "",
                clientCount = 0,
                detail = "Récupération automatique du hotspot…",
                lastError = "",
            )
        }
        publishState()

        recoveryJob = scope.launch {
            abandonedStart?.cancelAndJoin()
            abandonedSync?.cancelAndJoin()
            val stillWanted = { attempt == generation && wantsSession && !isStopping }
            var retries = 0
            while (stillWanted()) {
                retries++
                val outcome = sessionLock.withLock {
                    runCatching {
                        runHotspotRecoveryAttempt(stillWanted, ::stopAndSaveUsage) {
                            startControlledHotspot(settingsStore().settings.first())
                        }
                    }
                }
                ensureActive()
                if (!stillWanted()) return@launch
                val status = outcome.getOrNull()?.let { internalState.value.applyOutcome(Result.success(it)) }
                if (status?.status == UiStatus.CONNECTED && status.watchdogRecoveryReason.isBlank()) {
                    internalState.value = status
                    SessionLog.info("hotspot automatic recovery verified on ${status.interfaceName} (attempt $retries)")
                    publishState()
                    recoveryJob = null
                    announceOutcome()
                    followStatus()
                    followCybercafe()
                    return@launch
                }
                val problem = outcome.exceptionOrNull()?.message ?: status?.lastError.orEmpty()
                SessionLog.warn("hotspot automatic recovery attempt $retries failed: $problem")
                internalState.update { current ->
                    current.copy(lastError = problem)
                }
                publishState()
                delay(RECOVERY_RETRY_MS)
            }
        }
    }

    private fun announceOutcome() {
        val command = reportTo ?: return
        reportTo = null
        AutomationResult.announce(this, command, internalState.value)
    }

    private fun publishState() {
        notificationManager().notify(
            NOTIFICATION_ID,
            notification.build(internalState.value, isStopping),
        )
    }

    private fun notificationManager(): NotificationManager =
        getSystemService(NotificationManager::class.java)

    override fun onDestroy() {
        recoveryJob?.cancel()
        recoveryJob = null
        controller.onSessionLost = null
        cybercafeJob?.cancel()
        cybercafeJob = null
        clearLiveSessions()
        (application as App).cybercafeStore.flushUsage(System.currentTimeMillis(), force = true)
        messagingServer.stop()
        adminFileTransferServer.stop()
        controller.unbind()
        scope.cancel()
        liveService = null
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 1
        private const val CYBERCAFE_POLL_MS = 1_000L
        private const val BATTERY_POLL_MS = 5_000L
        private const val CYBERCAFE_RESYNC_MS = 60_000L
        private const val MEDIA_HEALTH_CHECK_MS = 5_000L
        private const val RECOVERY_RETRY_MS = 15_000L
        const val ACTION_STOP = "dev.shizzi.STOP_SESSION"
        const val EXTRA_REPORT_AS = "reportAs"

        private val sessionState = MutableStateFlow(SessionUiState())

        val liveState: StateFlow<SessionUiState> = sessionState.asStateFlow()

        @Volatile private var liveService: SessionService? = null

        val isRunning: Boolean get() = liveService != null

        val isSessionUp: Boolean get() = liveState.value.status == UiStatus.CONNECTED

        val isSessionBusy: Boolean get() = liveState.value.status == UiStatus.LOADING

        private val mutableLiveSessions = MutableStateFlow<List<LiveSession>>(emptyList())

        /** Devices currently logged in through the portal (one entry per device). */
        val liveSessions: StateFlow<List<LiveSession>> = mutableLiveSessions.asStateFlow()

        private val mutableAttribution = MutableStateFlow(AttributionDiagnostics())

        val attributionDiagnostics: StateFlow<AttributionDiagnostics> =
            mutableAttribution.asStateFlow()

        private val mutableMediaDiagnostics =
            MutableStateFlow<List<LiveMediaDiagnostic>>(emptyList())

        /** Recent Media access/proxy events for the Hotspot Media diagnostic screen. */
        val mediaDiagnostics: StateFlow<List<LiveMediaDiagnostic>> =
            mutableMediaDiagnostics.asStateFlow()

        private fun clearLiveSessions() {
            mutableLiveSessions.value = emptyList()
            mutableAttribution.value = AttributionDiagnostics()
            mutableMediaDiagnostics.value = emptyList()
        }

        /**
         * Ends one device's session. The account, its balance and its other
         * devices are untouched; the device goes back to the portal.
         */
        fun disconnectSession(ip: String) {
            val service = liveService ?: return
            service.scope.launch {
                runCatching { service.controller.revokePortalClient(ip) }
                    .onFailure { SessionLog.warn("disconnect $ip failed: ${it.message}") }
            }
        }

        fun disconnectAccount(accountNumber: String) {
            liveSessions.value
                .filter { it.accountNumber == accountNumber }
                .forEach { disconnectSession(it.ip) }
        }

        fun start(context: Context, reportAs: AutomationCommand? = null) {
            context.startForegroundService(
                Intent(context, SessionService::class.java).reporting(reportAs),
            )
        }

        fun stop(context: Context, reportAs: AutomationCommand? = null) {
            context.startForegroundService(
                Intent(context, SessionService::class.java)
                    .setAction(ACTION_STOP)
                    .reporting(reportAs),
            )
        }

        private fun Intent.reporting(command: AutomationCommand?): Intent = when (command) {
            null -> this
            else -> putExtra(EXTRA_REPORT_AS, command.name)
        }
    }
}
