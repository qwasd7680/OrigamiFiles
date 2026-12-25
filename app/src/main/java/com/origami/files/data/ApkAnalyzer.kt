package com.origami.files.data

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Full Android APK analyzer combining [PackageManager] manifest/component/certificate inspection,
 * installed-app version & signature comparison, and [ApkArchiveInspector] binary/ZIP/rule analysis.
 */
object ApkAnalyzer {

    suspend fun analyze(context: Context, apkPath: String): ApkAnalysisReport = withContext(Dispatchers.IO) {
        val file = File(apkPath)
        val archive = ApkArchiveInspector.inspectArchive(file, computeSha256 = true)
        val pm = context.packageManager

        val fullFlags = buildArchiveFlags(includeComponents = true, includeSignatures = true)
        var parseWarning: String? = null

        val pkgInfo = readArchiveInfoSafe(pm, apkPath, fullFlags)
            ?: run {
                // Fallback for very large manifests that can exceed Binder transaction buffer
                val basicFlags = buildArchiveFlags(includeComponents = false, includeSignatures = true)
                readArchiveInfoSafe(pm, apkPath, basicFlags)?.also {
                    parseWarning = AppStrings.get(R.string.apk_warn_partial_components)
                }
            }
            ?: run {
                val minimalFlags = PackageManager.GET_PERMISSIONS
                readArchiveInfoSafe(pm, apkPath, minimalFlags)?.also {
                    parseWarning = AppStrings.get(R.string.apk_warn_partial_components)
                }
            }

        if (pkgInfo == null) {
            return@withContext ApkAnalysisReport(
                filePath = apkPath,
                fileName = file.name,
                appName = file.name.substringBeforeLast('.').ifBlank { file.name },
                packageName = "",
                versionName = AppStrings.get(R.string.common_unknown),
                versionCode = 0L,
                minSdk = 0,
                targetSdk = 0,
                compileSdk = 0,
                archive = archive,
                certificates = readJarFallbackCertificates(file),
                parseWarning = AppStrings.get(R.string.apk_warn_manifest_unreadable),
            )
        }

        val appInfo = pkgInfo.applicationInfo?.apply {
            sourceDir = apkPath
            publicSourceDir = apkPath
        }
        val appName = runCatching { appInfo?.let { pm.getApplicationLabel(it).toString() } }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: pkgInfo.packageName
        val versionCode = pkgInfo.compatVersionCode()
        val versionName = pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: AppStrings.get(R.string.common_unknown)
        val minSdk = appInfo?.minSdkVersion ?: 0
        val targetSdk = appInfo?.targetSdkVersion ?: 0
        val compileSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appInfo?.compileSdkVersion ?: 0
        } else {
            0
        }

        val flags = appInfo?.flags ?: 0
        val securityFlags = ApkSecurityFlags(
            debuggable = (flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            allowBackup = (flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0,
            usesCleartextTraffic = (flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0,
            testOnly = (flags and ApplicationInfo.FLAG_TEST_ONLY) != 0,
            largeHeap = (flags and ApplicationInfo.FLAG_LARGE_HEAP) != 0,
            extractNativeLibs = (flags and ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS) != 0,
        )

        val certs = extractCertificates(pkgInfo).ifEmpty { readJarFallbackCertificates(file) }
        val installedCompare = compareWithInstalled(context, pkgInfo.packageName, versionCode, certs)

        val permissions = pkgInfo.requestedPermissions.orEmpty()
            .distinct()
            .map(ApkArchiveInspector::classifyPermission)
            .sortedWith(
                compareBy<ApkPermissionInfo> { it.risk.ordinal }
                    .thenBy { it.shortName.lowercase(Locale.ROOT) },
            )

        val components = buildList {
            pkgInfo.activities.orEmpty().forEach { info ->
                add(
                    ApkComponentInfo(
                        kind = ApkComponentKind.ACTIVITY,
                        name = info.name,
                        simpleName = simplifyComponentName(pkgInfo.packageName, info.name),
                        exported = info.exported,
                        enabled = info.enabled,
                        processName = info.processName?.takeIf { it != pkgInfo.packageName },
                        permission = info.permission?.takeIf { it.isNotBlank() },
                    ),
                )
            }
            pkgInfo.services.orEmpty().forEach { info ->
                add(
                    ApkComponentInfo(
                        kind = ApkComponentKind.SERVICE,
                        name = info.name,
                        simpleName = simplifyComponentName(pkgInfo.packageName, info.name),
                        exported = info.exported,
                        enabled = info.enabled,
                        processName = info.processName?.takeIf { it != pkgInfo.packageName },
                        permission = info.permission?.takeIf { it.isNotBlank() },
                    ),
                )
            }
            pkgInfo.receivers.orEmpty().forEach { info ->
                add(
                    ApkComponentInfo(
                        kind = ApkComponentKind.RECEIVER,
                        name = info.name,
                        simpleName = simplifyComponentName(pkgInfo.packageName, info.name),
                        exported = info.exported,
                        enabled = info.enabled,
                        processName = info.processName?.takeIf { it != pkgInfo.packageName },
                        permission = info.permission?.takeIf { it.isNotBlank() },
                    ),
                )
            }
            pkgInfo.providers.orEmpty().forEach { info ->
                add(
                    ApkComponentInfo(
                        kind = ApkComponentKind.PROVIDER,
                        name = info.name,
                        simpleName = simplifyComponentName(pkgInfo.packageName, info.name),
                        exported = info.exported,
                        enabled = info.enabled,
                        processName = info.processName?.takeIf { it != pkgInfo.packageName },
                        permission = info.readPermission?.takeIf { it.isNotBlank() }
                            ?: info.writePermission?.takeIf { it.isNotBlank() },
                    ),
                )
            }
        }.distinctBy { it.kind to it.name }.sortedWith(
            compareBy<ApkComponentInfo> { it.kind.ordinal }
                .thenByDescending { it.exported }
                .thenBy { it.simpleName.lowercase(Locale.ROOT) },
        )

        val features = pkgInfo.reqFeatures.orEmpty()
            .mapNotNull { it.name?.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()

        @Suppress("DEPRECATION")
        val sharedUid = pkgInfo.sharedUserId?.takeIf { it.isNotBlank() }

        ApkAnalysisReport(
            filePath = apkPath,
            fileName = file.name,
            appName = appName,
            packageName = pkgInfo.packageName,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            compileSdk = compileSdk,
            sharedUserId = sharedUid,
            securityFlags = securityFlags,
            installedCompare = installedCompare,
            archive = archive,
            certificates = certs,
            permissions = permissions,
            components = components,
            features = features,
            parseWarning = parseWarning,
        )
    }

    fun compareWithInstalled(
        context: Context,
        packageName: String,
        apkVersionCode: Long,
        apkCerts: List<ApkCertificateInfo>,
    ): ApkInstalledCompare {
        if (packageName.isBlank()) return ApkInstalledCompare(ApkInstallRelation.NOT_INSTALLED)
        val pm = context.packageManager
        val sigFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val installed = readInstalledPackageInfo(pm, packageName, sigFlag)
            ?: readInstalledPackageInfo(pm, packageName, 0)
            ?: return ApkInstalledCompare(
                resolveMissingPackageRelation(
                    sdkInt = Build.VERSION.SDK_INT,
                    hasQueryAllPackages = hasQueryAllPackagesPermission(context),
                ),
            )

        val installedCode = installed.compatVersionCode()
        val relation = when {
            apkVersionCode > installedCode -> ApkInstallRelation.UPGRADE
            apkVersionCode < installedCode -> ApkInstallRelation.DOWNGRADE
            else -> ApkInstallRelation.SAME_VERSION
        }
        val installedCerts = extractCertificates(installed)
        val sigMatch = if (apkCerts.isNotEmpty() && installedCerts.isNotEmpty()) {
            val apkSet = apkCerts.mapTo(mutableSetOf()) { it.sha256 }
            val instSet = installedCerts.mapTo(mutableSetOf()) { it.sha256 }
            when {
                apkSet == instSet -> true
                // An overlapping rotation history is inconclusive without signer capabilities.
                apkSet.any(instSet::contains) -> null
                else -> false
            }
        } else {
            null
        }
        return ApkInstalledCompare(
            relation = relation,
            installedVersionName = installed.versionName,
            installedVersionCode = installedCode,
            signatureMatches = sigMatch,
        )
    }

    fun hasQueryAllPackagesPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return true
        return context.checkSelfPermission(Manifest.permission.QUERY_ALL_PACKAGES) ==
            PackageManager.PERMISSION_GRANTED
    }

    internal fun resolveMissingPackageRelation(
        sdkInt: Int,
        hasQueryAllPackages: Boolean,
    ): ApkInstallRelation =
        if (sdkInt < Build.VERSION_CODES.R || hasQueryAllPackages) {
            ApkInstallRelation.NOT_INSTALLED
        } else {
            ApkInstallRelation.UNKNOWN
        }

    private fun readInstalledPackageInfo(
        pm: PackageManager,
        packageName: String,
        flags: Int,
    ): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    }.getOrNull()

    private fun buildArchiveFlags(includeComponents: Boolean, includeSignatures: Boolean): Int {
        var flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS
        if (includeComponents) {
            flags = flags or
                PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.MATCH_DISABLED_COMPONENTS
        }
        if (includeSignatures) {
            flags = flags or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
        }
        return flags
    }

    private fun readArchiveInfoSafe(pm: PackageManager, path: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, flags)
        }
    }.getOrNull()

    private fun PackageInfo.compatVersionCode(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode
        else @Suppress("DEPRECATION") versionCode.toLong()

    internal fun extractCertificates(pkgInfo: PackageInfo): List<ApkCertificateInfo> {
        val rawSignatures: Array<out Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners.orEmpty()
                else -> signingInfo.signingCertificateHistory.orEmpty()
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures.orEmpty()
        }
        if (rawSignatures.isEmpty()) return emptyList()
        val cf = runCatching { CertificateFactory.getInstance("X.509") }.getOrNull() ?: return emptyList()
        return rawSignatures.mapNotNull { sig ->
            runCatching {
                val x509 = cf.generateCertificate(ByteArrayInputStream(sig.toByteArray())) as? X509Certificate
                    ?: return@runCatching null
                toCertInfo(x509)
            }.getOrNull()
        }.distinctBy { it.sha256 }
    }

    internal fun readJarFallbackCertificates(file: File): List<ApkCertificateInfo> = runCatching {
        if (!file.isFile) return@runCatching emptyList()
        val cf = CertificateFactory.getInstance("X.509")
        val out = mutableListOf<ApkCertificateInfo>()
        ZipFile(file).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name.uppercase(Locale.ROOT)
                if (!name.startsWith("META-INF/") || entry.isDirectory) continue
                if (!name.endsWith(".RSA") && !name.endsWith(".DSA") && !name.endsWith(".EC")) continue
                runCatching {
                    zf.getInputStream(entry).use { input ->
                        cf.generateCertificates(input).forEach { cert ->
                            (cert as? X509Certificate)?.let { out.add(toCertInfo(it)) }
                        }
                    }
                }
            }
        }
        out.distinctBy { it.sha256 }
    }.getOrDefault(emptyList())

    private fun toCertInfo(cert: X509Certificate): ApkCertificateInfo {
        val encoded = cert.encoded
        val sha256 = ApkArchiveInspector.formatFingerprintColonHex(
            MessageDigest.getInstance("SHA-256").digest(encoded),
        )
        val sha1 = ApkArchiveInspector.formatFingerprintColonHex(
            MessageDigest.getInstance("SHA-1").digest(encoded),
        )
        val now = System.currentTimeMillis()
        val notBefore = cert.notBefore?.time ?: 0L
        val notAfter = cert.notAfter?.time ?: 0L
        return ApkCertificateInfo(
            subject = cert.subjectX500Principal?.name.orEmpty(),
            issuer = cert.issuerX500Principal?.name.orEmpty(),
            sha256 = sha256,
            sha1 = sha1,
            serialNumber = cert.serialNumber.toString(16).uppercase(Locale.ROOT),
            sigAlgName = cert.sigAlgName.orEmpty(),
            notBeforeMs = notBefore,
            notAfterMs = notAfter,
            isExpired = notAfter in 1L until now,
        )
    }

    private fun simplifyComponentName(pkg: String, fullName: String): String =
        if (pkg.isNotEmpty() && fullName.startsWith("$pkg.")) {
            fullName.removePrefix(pkg)
        } else {
            fullName
        }
}
