package com.origami.files.ui.screens

import com.origami.files.R
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.data.TransferType
import com.origami.files.data.nearby.ConnectStep
import com.origami.files.data.nearby.SendSource
import com.origami.files.data.nearby.ShareFailure
import com.origami.files.data.nearby.ShareIssue
import com.origami.files.data.nearby.ShareOffer
import com.origami.files.data.nearby.SharePeer
import com.origami.files.data.nearby.ShareRoute
import com.origami.files.data.nearby.ShareSupport
import com.origami.files.data.nearby.ShareTransport
import com.origami.files.data.nearby.localSources
import com.origami.files.data.nearby.receiveDirectory
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal enum class ShareStage {
    HOME, PERMISSIONS, STARTING, SEARCHING, VISIBLE, CONNECTING, WAITING, OFFER, TRANSFER, FINISHED, FAILED,
}

internal data class QuickShareState(
    val id: String,
    val stage: ShareStage,
    val picker: QuickSharePickerState? = null,
    val sending: Boolean = false,
    val peers: List<SharePeer> = emptyList(),
    val peer: SharePeer? = null,
    val directAvailable: Boolean = true,
    val connectStep: ConnectStep = ConnectStep.DISCOVERY,
    val offer: ShareOffer? = null,
    val route: ShareRoute? = null,
    val code: String = "",
    val task: TransferTask? = null,
    val reconnecting: Boolean = false,
    val index: Int = 0,
    val destination: File? = null,
    val saved: Int = 0,
    val issue: ShareIssue? = null,
)

internal class QuickShareController(
    private val scope: CoroutineScope,
    private val transport: ShareTransport,
    private val receiveRoot: () -> File,
    private val report: (TransferTask, Job) -> Unit,
    private val onSaved: (List<File>) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutableState = MutableStateFlow<QuickShareState?>(null)
    val state = mutableState.asStateFlow()
    private val mutableSupport = MutableStateFlow(transport.support(ShareSupport()))
    val support = mutableSupport.asStateFlow()
    private var session: Session? = null
    private var job: Job? = null

    fun refreshSupport() {
        mutableSupport.update(transport::support)
        val ui = state.value ?: return
        if (ui.stage == ShareStage.HOME) {
            if (!support.value.available) dismiss()
            else if (!support.value.canSend && ui.picker != null) finishPicking(ui.picker, confirm = false)
        }
    }

    fun open() {
        refreshSupport()
        if (!support.value.available) return
        dismiss()
        mutableState.value = QuickShareState(UUID.randomUUID().toString(), ShareStage.HOME)
    }

    fun pickFiles(roots: List<File>, initial: File?) {
        val home = state.value ?: return
        if (home.stage != ShareStage.HOME || !support.value.canSend || roots.isEmpty()) return
        mutableState.value = home.copy(picker = QuickSharePickerState(roots, initial))
    }

    fun finishPicking(picker: QuickSharePickerState, confirm: Boolean) {
        val home = state.value ?: return
        if (home.picker !== picker) return
        if (!confirm) {
            mutableState.value = home.copy(picker = null)
        } else if (picker.selected.isNotEmpty()) {
            send(picker.selected.keys.toList())
        }
    }

    fun send(paths: List<String>) = prepare { localSources(paths) }
    fun receive() = prepare(null)

    private fun prepare(load: (() -> List<SendSource>)?) {
        if (!support.value.allows(load != null)) return
        dismiss()
        val next = Session(load)
        session = next
        mutableState.value = QuickShareState(next.id, ShareStage.PERMISSIONS, sending = load != null)
    }

    fun permissionResult(id: String, granted: Boolean) {
        val current = session ?: return
        if (id != current.id || state.value?.stage != ShareStage.PERMISSIONS) return
        if (!granted) {
            current.change { copy(stage = ShareStage.FAILED, issue = ShareIssue.PERMISSION) }
            return
        }
        refreshSupport()
        if (!support.value.allows(current.load != null)) {
            current.change { copy(stage = ShareStage.FAILED, issue = ShareIssue.UNSUPPORTED) }
            return
        }
        current.change { copy(stage = ShareStage.STARTING) }
        job = scope.launch(io) { current.run() }
    }

    fun retry() {
        val previous = session ?: return
        if (state.value?.stage == ShareStage.FAILED) prepare(previous.load)
    }

    fun select(peer: SharePeer) {
        val ui = state.value ?: return
        if (ui.stage == ShareStage.SEARCHING && peer in ui.peers) session?.selection?.complete(peer)
    }

    fun decide(accept: Boolean) {
        if (state.value?.stage == ShareStage.OFFER) session?.decision?.complete(accept)
    }

    fun dismiss() {
        mutableState.value = null
        session = null
        job?.cancel()
        job = null
    }

    fun stopDiscovery() {
        if (state.value?.stage in listOf(ShareStage.SEARCHING, ShareStage.VISIBLE, ShareStage.STARTING)) dismiss()
    }

    private inner class Session(val load: (() -> List<SendSource>)?) {
        val id: String = UUID.randomUUID().toString()
        val selection = CompletableDeferred<SharePeer>()
        val decision = CompletableDeferred<Boolean>()
        private lateinit var owner: Job
        private var task: TransferTask? = null
        private var processed = 0L
        private var started = 0L
        private var lastReport = 0L
        private val received = mutableListOf<File>()

        fun change(update: QuickShareState.() -> QuickShareState) {
            mutableState.update { if (it?.id == id) it.update() else it }
        }

        suspend fun run() {
            owner = currentCoroutineContext().job
            try {
                if (load != null) sendFiles(load.invoke()) else receiveFiles()
                owner.ensureActive()
                finish(TransferStatus.COMPLETED)
                change { copy(stage = ShareStage.FINISHED, saved = received.size) }
            } catch (error: Exception) {
                if (!owner.isActive || error is CancellationException && error !is TimeoutCancellationException) {
                    finish(TransferStatus.CANCELLED)
                    mutableState.update { if (it?.id == id) null else it }
                    // Transport cleanup can surface a non-cancellation exception after dismiss().
                    // Never rethrow that failure from a cancelled viewModelScope launch.
                    if (error is CancellationException) throw error
                    throw CancellationException("Quick Share cancelled", error)
                }
                val issue = when (error) {
                    is ShareFailure -> error.issue
                    is SocketTimeoutException, is TimeoutCancellationException -> ShareIssue.TIMEOUT
                    is SecurityException -> ShareIssue.PERMISSION
                    else -> when (state.value?.stage) {
                        ShareStage.STARTING -> if (load == null) ShareIssue.CONNECTION else ShareIssue.INVALID_FILE
                        ShareStage.TRANSFER, ShareStage.OFFER, ShareStage.WAITING -> ShareIssue.DISCONNECTED
                        else -> ShareIssue.CONNECTION
                    }
                }
                if (issue == ShareIssue.UNSUPPORTED) {
                    mutableSupport.update { if (load != null) it.copy(canSend = false) else it.copy(canReceive = false) }
                }
                finish(TransferStatus.FAILED, AppStrings.get(issue.messageRes))
                change { copy(stage = ShareStage.FAILED, issue = issue, saved = received.size) }
            } finally {
                selection.cancel()
                decision.cancel()
                if (received.isNotEmpty()) onSaved(received)
            }
        }

        private suspend fun sendFiles(sources: List<SendSource>) {
            val manifest = ShareOffer(transport.model, sources.map { it.file })
            change { copy(stage = ShareStage.SEARCHING, offer = manifest) }
            val peer = findReceiver()
            change { copy(stage = ShareStage.CONNECTING, peer = peer, peers = emptyList()) }
            transport.send(peer, step = { change { copy(connectStep = it) } }) { protocol, route ->
                protocol.onRecovery = ::recovering
                protocol.send(
                    transport.model,
                    sources,
                    onWaiting = { change { copy(stage = ShareStage.WAITING, code = it, route = route) } },
                    onStart = ::start,
                    onBytes = ::progress,
                )
            }
        }

        private suspend fun findReceiver(): SharePeer = coroutineScope {
            val devices = linkedMapOf<UUID, Pair<SharePeer, Long>>()
            val scan = launch {
                transport.scan().collect { peer ->
                    val peers = synchronized(devices) {
                        val previous = devices[peer.id]?.first
                        val entry = if (peer.model.isBlank() && previous != null) previous else peer
                        if (devices.size < 32 || previous != null) devices[peer.id] = entry to System.nanoTime()
                        devices.values.map { it.first }
                    }
                    change { copy(peers = peers) }
                }
            }
            val expiry = launch {
                while (true) {
                    delay(2_000)
                    val peers = synchronized(devices) {
                        val now = System.nanoTime()
                        devices.values.removeAll { now - it.second > 10_000_000_000L }
                        devices.values.map { it.first }
                    }
                    change { copy(peers = peers) }
                }
            }
            try {
                withTimeout(60_000) { selection.await() }
            } finally {
                scan.cancelAndJoin()
                expiry.cancelAndJoin()
            }
        }

        private suspend fun receiveFiles() {
            val root = receiveRoot()
            val folder = receiveDirectory(root)
            transport.receive(
                ready = { local, direct ->
                    change { copy(stage = ShareStage.VISIBLE, peer = local, destination = folder, directAvailable = direct) }
                },
            ) { protocol, route ->
                protocol.onRecovery = ::recovering
                protocol.receive(
                    root, SecureRandom().nextInt(1_000_000),
                    approve = { offer, code ->
                        change { copy(stage = ShareStage.OFFER, offer = offer, route = route, code = code) }
                        withTimeout(60_000) { decision.await() }
                    },
                    onStart = ::start,
                    onBytes = ::progress,
                    onSaved = { received.add(it) },
                )
            }
        }

        private fun recovering(active: Boolean) {
            change { copy(reconnecting = active) }
        }

        private fun start(offer: ShareOffer) {
            owner.ensureActive()
            val first = offer.files.first().name
            val current = TransferTask(
                id = id,
                title = if (offer.files.size == 1) first else AppStrings.get(
                    R.string.transfer_title_multi, first, offer.files.size - 1,
                ),
                type = if (load != null) TransferType.QUICK_SEND else TransferType.QUICK_RECEIVE,
                category = FileCategory.fromFileName(first, false),
                totalBytes = offer.totalBytes,
            )
            started = System.nanoTime()
            task = current
            report(current, owner)
            change { copy(stage = ShareStage.TRANSFER, task = current) }
        }

        private fun progress(index: Int, delta: Long) {
            owner.ensureActive()
            val current = task ?: return
            processed += delta
            val now = System.nanoTime()
            if (now - lastReport < 120_000_000L && processed < current.totalBytes) return
            lastReport = now
            val next = current.copy(
                bytesProcessed = processed,
                speedBytesPerSec = (processed / ((now - started) / 1e9).coerceAtLeast(0.25)).toLong(),
            )
            task = next
            report(next, owner)
            change { copy(index = index, task = next) }
        }

        private fun finish(status: TransferStatus, error: String? = null) {
            val current = task ?: return
            // Include the final file acknowledgement, but not pairing or consent time.
            val speed = if (status == TransferStatus.COMPLETED) {
                (processed * 1e9 / (System.nanoTime() - started).coerceAtLeast(1L)).toLong()
            } else current.speedBytesPerSec
            val done = current.copy(
                status = status, bytesProcessed = processed, speedBytesPerSec = speed, errorMessage = error,
            )
            report(done, owner)
            change { copy(task = done) }
        }
    }
}

internal val ShareIssue.messageRes: Int
    get() = when (this) {
        ShareIssue.PERMISSION -> R.string.nearby_permission
        ShareIssue.BLUETOOTH_OFF -> R.string.nearby_bluetooth_off
        ShareIssue.WIFI_OFF -> R.string.nearby_wifi_off
        ShareIssue.LOCATION_OFF -> R.string.nearby_location_off
        ShareIssue.NO_BLUETOOTH, ShareIssue.UNSUPPORTED -> R.string.nearby_no_bluetooth
        ShareIssue.NO_WIFI -> R.string.nearby_no_wifi
        ShareIssue.BUSY -> R.string.nearby_busy
        ShareIssue.DISCOVERY -> R.string.nearby_discovery_failed
        ShareIssue.CONNECTION -> R.string.nearby_connection_failed
        ShareIssue.TIMEOUT -> R.string.nearby_timeout
        ShareIssue.WRONG_DEVICE -> R.string.nearby_wrong_device
        ShareIssue.INVALID_FILE -> R.string.nearby_invalid_file
        ShareIssue.TOO_MANY -> R.string.nearby_too_many
        ShareIssue.NO_SPACE -> R.string.nearby_no_space
        ShareIssue.DECLINED -> R.string.nearby_declined
        ShareIssue.CORRUPT -> R.string.nearby_corrupt
        ShareIssue.SAVE_FAILED -> R.string.nearby_save_failed
        ShareIssue.DISCONNECTED -> R.string.nearby_disconnected
    }
