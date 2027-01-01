package com.origami.files.ui.screens.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.origami.files.R
import com.origami.files.data.ApkCertificateInfo
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.catchingUnlessCancelled
import com.origami.files.data.ipa.IpaCertificateValidity
import com.origami.files.data.ipa.IpaMetadata
import com.origami.files.data.ipa.IpaSignature
import com.origami.files.data.ipa.ProvisioningProfile
import com.origami.files.data.ipa.inspectIpa
import com.origami.files.data.ipa.validityAt
import com.origami.files.ui.components.FileThumbnail
import com.origami.files.ui.components.GroupedListSection
import com.origami.files.ui.components.ListRowDivider
import com.origami.files.ui.components.ListSectionHeader
import com.origami.files.ui.components.OrigamiBottomSheet
import com.origami.files.ui.components.PrismListRow
import com.origami.files.ui.theme.AppShapes
import com.origami.files.ui.theme.AppSpace
import com.origami.files.ui.theme.AppText
import com.origami.files.ui.theme.AppTheme
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Composable
internal fun IpaPreviewSheet(item: FileItem, onBrowseArchive: () -> Unit, onDismiss: () -> Unit) {
    var result by remember(item) { mutableStateOf<Result<IpaMetadata>?>(null) }
    var showInstallHint by remember(item) { mutableStateOf(false) }
    LaunchedEffect(item) {
        result = withContext(Dispatchers.IO) {
            catchingUnlessCancelled { inspectIpa(File(item.path)) { ensureActive() } }
        }
    }
    val info = result?.getOrNull()
    val scheme = AppTheme.colorScheme
    OrigamiBottomSheet(onDismissRequest = onDismiss) {
        ApkSheetHeader(
            hero = { FileThumbnail(item = item, size = AppSpace.space76) },
            title = info?.appName ?: item.name,
            subtitle = info?.bundleId ?: "IPA",
            primaryLabel = stringResource(R.string.apk_install_btn),
            primaryIcon = Icons.Rounded.InstallMobile,
            onPrimary = { showInstallHint = true },
            badge = info?.let {
                {
                    val (label, tint) = when (it.signature) {
                        IpaSignature.SIGNED -> R.string.ipa_signed to scheme.primary
                        IpaSignature.AD_HOC -> R.string.ipa_ad_hoc to scheme.tertiary
                        IpaSignature.UNSIGNED -> R.string.ipa_unsigned to AppTheme.status.warning
                        IpaSignature.UNKNOWN -> R.string.ipa_signature_unknown to scheme.onSurfaceVariant
                    }
                    ApkTintedBadge(text = stringResource(label), tint = tint)
                }
            },
        ) {
            ApkPillAction(
                label = stringResource(R.string.apk_browse_contents_btn),
                icon = Icons.Rounded.FolderZip,
                onClick = onBrowseArchive,
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpace.space20),
            )
            Spacer(Modifier.height(AppSpace.space12))
            if (result == null) {
                LoadingIndicator()
                return@ApkSheetHeader
            }
            Text(
                text = stringResource(if (info == null) R.string.ipa_invalid else R.string.ipa_signature_note),
                style = apkStyle(AppText.FOOTNOTE),
                color = if (info == null) scheme.error else scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = AppSpace.space24),
            )
            if (info == null) return@ApkSheetHeader
            val unknown = stringResource(R.string.common_unknown)
            SheetInfoSection(
                titleRes = R.string.apk_section_info,
                rows = listOf(
                    Triple(stringResource(R.string.apk_version), info.version ?: unknown, null),
                    Triple(stringResource(R.string.apk_file_size), FileFormatters.formatBytes(item.sizeBytes), null),
                    Triple(stringResource(R.string.apk_min_sdk), info.minimumOs?.let { "iOS $it" } ?: unknown, null),
                ),
            )
            if (info.signature == IpaSignature.SIGNED) {
                IpaCertificateSection(
                    title = stringResource(R.string.apk_section_certificates, info.certificates.size),
                    certificates = info.certificates,
                )
            }
            ProfileSection(info.profile)
            val developers = (info.profile as? ProvisioningProfile.Contents)?.developerCertificates.orEmpty()
            if (developers.isNotEmpty()) {
                IpaCertificateSection(
                    title = stringResource(R.string.ipa_profile_certs, developers.size),
                    certificates = developers,
                )
            }
        }
        if (showInstallHint) {
            AlertDialog(
                onDismissRequest = { showInstallHint = false },
                shape = AppShapes.Card,
                text = { Text(stringResource(R.string.ipa_preview_only), style = apkStyle(AppText.BODY)) },
                confirmButton = {
                    TextButton(onClick = { showInstallHint = false }) { Text(stringResource(R.string.common_close)) }
                },
            )
        }
    }
}

@Composable
internal fun IpaCertificateSection(title: String, certificates: List<ApkCertificateInfo>) {
    var selected by remember(certificates) { mutableStateOf<ApkCertificateInfo?>(null) }
    ListSectionHeader(title = title, topPadding = AppSpace.space22)
    GroupedListSection {
        if (certificates.isEmpty()) {
            PrismListRow(title = stringResource(R.string.ipa_cert_missing), titleMaxLines = 3)
        }
        certificates.forEachIndexed { index, cert ->
            if (index > 0) ListRowDivider()
            PrismListRow(
                title = cert.subject.ifBlank { stringResource(R.string.ipa_cert_details) },
                titleMaxLines = 2,
                subtitle = FileFormatters.formatFullDate(cert.notBeforeMs) + " –\n" +
                    FileFormatters.formatFullDate(cert.notAfterMs),
                subtitleMaxLines = 4,
                trailing = { CertificateStatus(cert) },
                showChevron = true,
                onClick = { selected = cert },
            )
        }
    }
    selected?.let { cert -> CertificateDialog(cert) { selected = null } }
}

@Composable
private fun CertificateStatus(cert: ApkCertificateInfo) {
    val (label, tint) = when (cert.validityAt(System.currentTimeMillis())) {
        IpaCertificateValidity.CURRENT -> R.string.ipa_cert_current to AppTheme.colorScheme.primary
        IpaCertificateValidity.NOT_YET_VALID -> R.string.ipa_cert_future to AppTheme.status.warning
        IpaCertificateValidity.EXPIRED -> R.string.apk_cert_expired to AppTheme.status.destructive
    }
    ApkTintedBadge(stringResource(label), tint)
}

@Composable
private fun CertificateDialog(cert: ApkCertificateInfo, onDismiss: () -> Unit) {
    val dates = remember(cert) {
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX").withZone(ZoneId.systemDefault())
        listOf(cert.notBeforeMs, cert.notAfterMs).joinToString(" –\n") { format.format(Instant.ofEpochMilli(it)) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ipa_cert_details)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                CertificateStatus(cert)
                SelectionContainer {
                    Column {
                        val fields = listOf(
                            stringResource(R.string.apk_cert_subject) to cert.subject,
                            stringResource(R.string.apk_cert_issuer) to cert.issuer,
                            stringResource(R.string.apk_cert_validity) to dates,
                            stringResource(R.string.apk_cert_serial) to cert.serialNumber,
                            stringResource(R.string.ipa_cert_algorithm) to cert.sigAlgName,
                            "SHA-256" to cert.sha256,
                        )
                        for ((label, value) in fields) {
                            Spacer(Modifier.height(AppSpace.space12))
                            Text(label, style = apkStyle(AppText.FOOTNOTE, emphasized = true), color = AppTheme.colorScheme.primary)
                            Text(
                                text = value.ifBlank { stringResource(R.string.common_unknown) },
                                style = apkStyle(AppText.SUBHEADLINE, mono = value == cert.sha256),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )
}

@Composable
private fun ProfileSection(profile: ProvisioningProfile) {
    ListSectionHeader(title = stringResource(R.string.ipa_profile), topPadding = AppSpace.space22)
    GroupedListSection {
        when (profile) {
            ProvisioningProfile.Missing -> PrismListRow(title = stringResource(R.string.ipa_profile_missing))
            ProvisioningProfile.Unreadable -> PrismListRow(title = stringResource(R.string.ipa_profile_unreadable))
            is ProvisioningProfile.Contents -> {
                var expanded by remember(profile) { mutableStateOf(false) }
                PrismListRow(
                    title = stringResource(R.string.ipa_profile_view),
                    subtitle = profile.name?.take(512),
                    showChevron = true,
                    onClick = { expanded = true },
                )
                val team = listOfNotNull(profile.team?.take(512), profile.teamId?.take(512)).joinToString(" · ")
                val rows = listOf(
                    stringResource(R.string.ipa_team) to team,
                    stringResource(R.string.ipa_app_id) to profile.applicationId,
                    "UUID" to profile.uuid,
                    stringResource(R.string.ipa_created) to profile.created?.localDate(),
                    stringResource(R.string.ipa_expires) to profile.expires?.localDate(),
                )
                for ((label, value) in rows) {
                    if (value.isNullOrBlank()) continue
                    ListRowDivider()
                    PrismListRow(title = label, subtitle = value.take(512), subtitleMaxLines = 4)
                }
                if (expanded) ProfileDialog(profile.xml) { expanded = false }
            }
        }
    }
}

private fun String.localDate(): String = if (length > 64) take(64) else runCatching {
    FileFormatters.formatFullDate(Instant.parse(this).toEpochMilli())
}.getOrDefault(this)

@Composable
private fun ProfileDialog(xml: String, onDismiss: () -> Unit) {
    // Keep very long certificate data and profiles with many short lines cheap to lay out.
    val blocks = remember(xml) {
        buildList {
            var start = 0
            while (start < xml.length) {
                var end = minOf(start + 1024, xml.length)
                if (end < xml.length) {
                    val newline = xml.substring(start, end).lastIndexOf('\n')
                    if (newline >= 512) end = start + newline + 1
                    if (xml[end - 1].isHighSurrogate()) end--
                }
                add(xml.substring(start, end).removeSuffix("\n"))
                start = end
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ipa_profile)) },
        text = {
            SelectionContainer {
                LazyColumn {
                    items(blocks) { block ->
                        Text(block, style = apkStyle(AppText.FOOTNOTE, mono = true))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
    )
}
