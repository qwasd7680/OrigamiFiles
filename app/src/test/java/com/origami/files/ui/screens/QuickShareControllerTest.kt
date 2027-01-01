package com.origami.files.ui.screens

import android.Manifest
import com.origami.files.data.FileItem
import com.origami.files.data.TransferStatus
import com.origami.files.data.TransferTask
import com.origami.files.data.nearby.ConnectStep
import com.origami.files.data.nearby.SHARE_SERVICE
import com.origami.files.data.nearby.ShareConnection
import com.origami.files.data.nearby.ShareFailure
import com.origami.files.data.nearby.ShareIssue
import com.origami.files.data.nearby.SharePeer
import com.origami.files.data.nearby.ShareProtocol
import com.origami.files.data.nearby.ShareRoute
import com.origami.files.data.nearby.ShareSupport
import com.origami.files.data.nearby.ShareTransport
import com.origami.files.data.nearby.hasShareRadios
import com.origami.files.data.nearby.receiveDirectory
import com.origami.files.data.nearby.sharePermissions
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.net.SocketException
import java.security.MessageDigest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class QuickShareControllerTest {
    @get:Rule val temp = TemporaryFolder()
    private val peer = SharePeer(SHARE_SERVICE, "Tablet")
    private val saved = mutableListOf<File>()
    private val tasks = mutableListOf<TransferTask>()
    private var scanning = false
    private var visible = false
    private val radio = object : ShareTransport {
        override val model = "Phone"
        override fun scan() = flow {
            scanning = true
            try {
                emit(peer)
                emit(peer.copy(model = ""))
                awaitCancellation()
            } finally {
                scanning = false
            }
        }

        override suspend fun send(peer: SharePeer, step: (ConnectStep) -> Unit, connected: ShareConnection) {
            assertFalse(scanning)
            val replies = ByteArrayOutputStream()
            DataOutputStream(replies).run {
                writeInt(0x4F465301)
                writeInt(654321)
                writeByte(1)
                writeByte(4)
            }
            connected(ShareProtocol(replies.toByteArray().inputStream(), ByteArrayOutputStream()), ShareRoute.DIRECT)
        }

        override suspend fun receive(ready: (SharePeer, Boolean) -> Unit, connected: ShareConnection) {
            visible = true
            try {
                ready(peer, true)
                val packet = ByteArrayOutputStream()
                DataOutputStream(packet).run {
                    writeInt(0x4F465301)
                    writeUTF("Tablet")
                    writeInt(1)
                    writeUTF("Example.txt")
                    writeLong(5L)
                    writeBytes("hello")
                    write(MessageDigest.getInstance("SHA-256").digest("hello".toByteArray()))
                }
                connected(ShareProtocol(packet.toByteArray().inputStream(), ByteArrayOutputStream()), ShareRoute.LAN)
            } finally {
                visible = false
            }
        }
    }

    private fun TestScope.controller(transport: ShareTransport = radio) = QuickShareController(
        this, transport, { temp.root }, { task, _ -> tasks.add(task) }, { saved.addAll(it) },
        StandardTestDispatcher(testScheduler),
    )

    @Test fun permissionsAreRequestedForTheChosenRoleOnly() {
        assertEquals(
            listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.NEARBY_WIFI_DEVICES),
            sharePermissions(true, 33),
        )
        assertTrue(Manifest.permission.BLUETOOTH_ADVERTISE in sharePermissions(false, 36))
        assertFalse(Manifest.permission.BLUETOOTH_SCAN in sharePermissions(false, 36))
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in sharePermissions(true, 32))
        assertFalse(Manifest.permission.ACCESS_FINE_LOCATION in sharePermissions(true, 33))
        assertFalse(Manifest.permission.BLUETOOTH_CONNECT in sharePermissions(true, 28))
    }

    @Test fun bleAndWlanAreRequiredButDirectIsOptional() {
        assertFalse(hasShareRadios(ble = false, wifi = true, wifiDirect = true))
        assertFalse(hasShareRadios(ble = true, wifi = false, wifiDirect = false))
        assertTrue(hasShareRadios(ble = true, wifi = true, wifiDirect = false))
        assertTrue(hasShareRadios(ble = true, wifi = true, wifiDirect = true))
    }

    @Test fun unavailableHardwareNeverStartsThePickerOrPermissionRequests() = runTest {
        var hardware = ShareSupport.None
        val share = controller(object : ShareTransport by radio {
            override fun support(previous: ShareSupport) = hardware
        })
        share.open()
        share.receive()
        share.send(listOf("file.txt"))
        assertNull(share.state.value)
        hardware = ShareSupport(canSend = false)
        share.open()
        share.pickFiles(listOf(temp.root), null)
        assertNull(share.state.value?.picker)
        share.send(listOf("file.txt"))
        assertEquals(ShareStage.HOME, share.state.value?.stage)
        share.receive()
        assertEquals(ShareStage.PERMISSIONS, share.state.value?.stage)
        hardware = ShareSupport(canReceive = false)
        share.permissionResult(share.state.value!!.id, true)
        assertEquals(ShareIssue.UNSUPPORTED, share.state.value?.issue)
        assertFalse(scanning || visible)
        share.open()
        share.receive()
        assertEquals(ShareStage.HOME, share.state.value?.stage)
        share.pickFiles(listOf(temp.root), null)
        assertTrue(share.state.value?.picker != null)
        hardware = ShareSupport.None
        share.refreshSupport()
        assertNull(share.state.value)
    }

    @Test fun onlyAnExplicitUnsupportedResponseRemovesAnAction() = runTest {
        for (failure in listOf(ShareIssue.BLUETOOTH_OFF, ShareIssue.PERMISSION, ShareIssue.DISCOVERY, ShareIssue.UNSUPPORTED)) {
            val share = controller(object : ShareTransport by radio {
                override suspend fun receive(ready: (SharePeer, Boolean) -> Unit, connected: ShareConnection) {
                    throw ShareFailure(failure)
                }
            })
            share.receive()
            share.permissionResult(share.state.value!!.id, true)
            runCurrent()
            assertTrue(share.support.value.canSend)
            assertEquals(failure != ShareIssue.UNSUPPORTED, share.support.value.canReceive)
            share.dismiss()
        }
    }

    @Test fun pickingDoesNotTriggerDiscoveryUntilTheCurrentSelectionIsConfirmed() = runTest {
        val share = controller()
        val file = temp.newFile("Share.txt").apply { writeText("hi") }
        val item = FileItem(file.path, file.name, false, file.length(), file.lastModified())
        share.open()
        share.pickFiles(listOf(temp.root), null)
        val stale = requireNotNull(share.state.value?.picker)
        share.finishPicking(stale, confirm = true)
        assertEquals(stale, share.state.value?.picker)
        stale.toggle(listOf(item))
        share.finishPicking(stale, confirm = false)
        assertEquals(ShareStage.HOME, share.state.value?.stage)
        assertNull(share.state.value?.picker)
        share.pickFiles(listOf(temp.root), null)
        val current = requireNotNull(share.state.value?.picker)
        assertTrue(current.selected.isEmpty())
        share.finishPicking(stale, confirm = true)
        assertEquals(current, share.state.value?.picker)
        current.toggle(listOf(item))
        runCurrent()
        assertFalse(scanning)
        assertTrue(tasks.isEmpty())
        share.finishPicking(current, confirm = true)
        val ready = requireNotNull(share.state.value)
        assertTrue(ready.sending)
        assertNull(ready.picker)
        assertEquals(ShareStage.PERMISSIONS, ready.stage)
        share.permissionResult(ready.id, true)
        runCurrent()
        assertTrue(scanning)
        assertEquals(file.name, share.state.value?.offer?.files?.single()?.name)
        share.select(peer)
        runCurrent()
        assertEquals(ShareStage.FINISHED, share.state.value?.stage)
        assertEquals(2L, tasks.last().bytesProcessed)
    }

    @Test fun permissionDenialAndStaleResultsCannotStartNewSession() = runTest {
        val share = controller()
        share.receive()
        val first = share.state.value!!.id
        share.permissionResult(first, false)
        assertEquals(ShareIssue.PERMISSION, share.state.value!!.issue)
        share.retry()
        share.permissionResult(first, true)
        runCurrent()
        assertFalse(visible)
        assertEquals(ShareStage.PERMISSIONS, share.state.value!!.stage)
        share.dismiss()
    }

    @Test fun duplicatesAreMergedAndScanStopsBeforeConnecting() = runTest {
        val share = controller()
        val input = temp.newFile().apply { writeText("abc") }
        share.send(listOf(input.path))
        share.permissionResult(share.state.value!!.id, true)
        runCurrent()
        assertTrue(scanning)
        assertEquals(listOf(peer), share.state.value!!.peers)
        share.select(peer)
        runCurrent()
        assertFalse(scanning)
        assertEquals(ShareStage.FINISHED, share.state.value!!.stage)
        assertEquals(TransferStatus.COMPLETED, tasks.last().status)
        assertEquals(3L, tasks.last().bytesProcessed)
        assertTrue(tasks.last().speedBytesPerSec > 0)
        assertEquals(ShareRoute.DIRECT, share.state.value!!.route)
    }

    @Test fun stopAndTimeoutCleanUpScanning() = runTest {
        val share = controller()
        val paths = listOf(temp.newFile().path)
        share.send(paths)
        share.permissionResult(share.state.value!!.id, true)
        runCurrent()
        share.stopDiscovery()
        runCurrent()
        assertNull(share.state.value)
        assertFalse(scanning)
        share.send(paths)
        share.permissionResult(share.state.value!!.id, true)
        advanceTimeBy(60_001)
        assertEquals(ShareIssue.TIMEOUT, share.state.value!!.issue)
        assertFalse(scanning)
    }

    @Test fun theInvitationHintOnlyAppearsAfterAnActualRequest() = runTest {
        val pending = object : ShareTransport by radio {
            override suspend fun send(peer: SharePeer, step: (ConnectStep) -> Unit, connected: ShareConnection) {
                delay(1_000)
                step(ConnectStep.INVITATION)
                delay(1_000)
                step(ConnectStep.ESTABLISHING)
                awaitCancellation()
            }
        }
        val share = controller(pending)
        share.send(listOf(temp.newFile().path))
        share.permissionResult(share.state.value!!.id, true)
        runCurrent()
        share.select(peer)
        runCurrent()
        assertEquals(ConnectStep.DISCOVERY, share.state.value!!.connectStep)
        advanceTimeBy(1_001)
        assertEquals(ConnectStep.INVITATION, share.state.value!!.connectStep)
        advanceTimeBy(1_000)
        assertEquals(ConnectStep.ESTABLISHING, share.state.value!!.connectStep)
        assertTrue(tasks.isEmpty())
        share.dismiss()
    }

    @Test fun aSocketClosedByCancellationDoesNotCrashOrClearANewerSession() = runTest {
        val blocked = object : ShareTransport by radio {
            override suspend fun send(peer: SharePeer, step: (ConnectStep) -> Unit, connected: ShareConnection) {
                try {
                    awaitCancellation()
                } finally {
                    throw SocketException("Socket closed")
                }
            }
        }
        val share = controller(blocked)
        share.send(listOf(temp.newFile().path))
        share.permissionResult(share.state.value!!.id, true)
        runCurrent()
        share.select(peer)
        runCurrent()
        assertEquals(ShareStage.CONNECTING, share.state.value!!.stage)
        share.dismiss()
        share.open()
        runCurrent()
        assertEquals(ShareStage.HOME, share.state.value!!.stage)
        assertTrue(tasks.isEmpty())
    }

    @Test fun onlyExplicitAcceptancePublishesFilesAndStartsATask() = runTest {
        val share = controller()
        repeat(2) { attempt ->
            share.receive()
            share.permissionResult(share.state.value!!.id, true)
            runCurrent()
            assertEquals(ShareStage.OFFER, share.state.value!!.stage)
            assertEquals(6, share.state.value!!.code.length)
            assertTrue(tasks.isEmpty())
            assertFalse(receiveDirectory(temp.root).exists())
            share.decide(attempt == 1)
            runCurrent()
            assertFalse(visible)
            if (attempt == 0) assertEquals(ShareIssue.DECLINED, share.state.value!!.issue)
        }
        assertEquals(ShareStage.FINISHED, share.state.value!!.stage)
        assertEquals(TransferStatus.COMPLETED, tasks.last().status)
        assertEquals("hello", saved.single().readText())
    }
}
