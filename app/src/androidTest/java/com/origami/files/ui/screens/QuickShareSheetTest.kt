package com.origami.files.ui.screens

import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.R
import com.origami.files.data.nearby.ConnectStep
import com.origami.files.data.nearby.ShareIssue
import com.origami.files.data.nearby.ShareOffer
import com.origami.files.data.nearby.SharePeer
import com.origami.files.data.nearby.ShareRoute
import com.origami.files.data.nearby.ShareSupport
import com.origami.files.data.nearby.SharedFile
import com.origami.files.ui.theme.OrigamiTheme
import com.origami.files.ui.theme.ThemeSettings
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class QuickShareSheetTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var decision: Boolean? = null
    private var selection: SharePeer? = null
    private var retried = false

    private fun show(ui: QuickShareState, support: ShareSupport = ShareSupport()) {
        compose.setContent {
            OrigamiTheme(ThemeSettings()) {
                QuickShareSheet(
                    ui = ui, support = support, onPick = {}, onReceive = {}, onChoose = { selection = it }, onDecision = { decision = it },
                    onRetry = { retried = true }, onFolder = {}, onDismiss = {},
                )
            }
        }
    }

    @Test fun sendOnlyHardwareHidesReceive() {
        show(QuickShareState("send", ShareStage.HOME), ShareSupport(canReceive = false))
        compose.onNodeWithText(context.getString(R.string.nearby_send)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_receive)).assertDoesNotExist()
    }

    @Test fun receiveOnlyHardwareHidesSend() {
        show(QuickShareState("receive", ShareStage.HOME), ShareSupport(canSend = false))
        compose.onNodeWithText(context.getString(R.string.nearby_receive)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_send)).assertDoesNotExist()
    }

    @Test fun unsupportedHardwareHasNoQuickShareActions() {
        show(QuickShareState("no-hardware", ShareStage.HOME), ShareSupport.None)
        compose.onNodeWithText(context.getString(R.string.nearby_title)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.nearby_send)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.nearby_receive)).assertDoesNotExist()
    }

    @Test fun secureTurboIsAlwaysOnAndCannotBeSwitchedOff() {
        show(QuickShareState("home", ShareStage.HOME))
        compose.onNodeWithText(context.getString(R.string.common_close)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.nearby_turbo)).assertIsDisplayed().assertHasNoClickAction()
        compose.onNode(isToggleable()).assertDoesNotExist()
    }

    @Test fun reconnectingKeepsTheSecureRouteAndCancellationVisible() {
        show(QuickShareState("reconnect", ShareStage.TRANSFER, route = ShareRoute.LAN, reconnecting = true))
        compose.onNodeWithText(context.getString(R.string.nearby_reconnecting)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_lan)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_turbo)).assertIsDisplayed().assertHasNoClickAction()
        compose.onNodeWithText(context.getString(R.string.nearby_cancel_transfer)).assertIsDisplayed()
        compose.onNode(isToggleable()).assertDoesNotExist()
    }

    @Test fun discoveryDoesNotAskForAnInvitationThatHasNotBeenRequested() {
        show(QuickShareState("discover", ShareStage.CONNECTING, sending = true))
        compose.onNodeWithText(context.getString(R.string.nearby_finding_hint)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_connect_hint)).assertDoesNotExist()
    }

    @Test fun invitationTimeoutSuggestsTheSharedNetworkPath() {
        show(QuickShareState(
            "timeout", ShareStage.FAILED, sending = true, connectStep = ConnectStep.INVITATION, issue = ShareIssue.TIMEOUT,
        ))
        compose.onNodeWithText(context.getString(R.string.nearby_invitation_timeout)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_retry)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_close)).assertDoesNotExist()
    }

    @Test fun finishedReceiveKeepsOpenFolderWithoutAnExtraCloseButton() {
        show(QuickShareState("received", ShareStage.FINISHED, saved = 1))
        compose.onNodeWithText(context.getString(R.string.browser_action_open_folder)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_close)).assertDoesNotExist()
    }

    @Test fun aConfirmedReceiverIsShownWhileRecheckingWifi() {
        show(QuickShareState(
            "recheck", ShareStage.CONNECTING, sending = true, connectStep = ConnectStep.RECONFIRMED,
        ))
        compose.onNodeWithText(context.getString(R.string.nearby_reconfirmed_hint)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_connect_hint)).assertDoesNotExist()
    }

    @Test fun aLongOfferCanBeReviewedWithoutLosingTheDecisionButtons() {
        val files = List(100) { SharedFile("report-$it.pdf", 123L) }
        show(QuickShareState(
            "incoming", ShareStage.OFFER, code = "001203", route = ShareRoute.DIRECT, offer = ShareOffer("Tablet", files),
        ))
        compose.onNodeWithText("001203").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_turbo)).assertIsDisplayed().assertHasNoClickAction()
        compose.onNode(isToggleable()).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.nearby_direct)).assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(files.last().name))
        compose.onNodeWithText(files.last().name).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_decline)).assertIsDisplayed()
        compose.runOnIdle { assertNull(decision) }
        compose.onNodeWithText(context.getString(R.string.nearby_accept)).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, decision) }
    }

    @Test fun selectingANamedReceiverRequiresATap() {
        val peer = SharePeer(UUID.randomUUID(), "Tablet")
        show(QuickShareState("search", ShareStage.SEARCHING, sending = true, peers = listOf(peer)))
        compose.onNode(isToggleable()).assertDoesNotExist()
        compose.runOnIdle { assertNull(selection) }
        compose.onNodeWithText("Tablet · ${peer.shortId}").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(peer, selection) }
    }

    @Test fun disabledBluetoothExplainsRecoveryAndOffersRetry() {
        show(QuickShareState("disabled", ShareStage.FAILED, issue = ShareIssue.BLUETOOTH_OFF))
        compose.onNodeWithText(context.getString(R.string.nearby_bluetooth_off)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.nearby_settings)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.common_retry)).performClick()
        compose.runOnIdle { assertEquals(true, retried) }
    }
}
