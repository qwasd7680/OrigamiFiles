package com.origami.files.data

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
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

/** Full Android APK analyzer combining [PackageManager] inspection and [ApkArchiveInspector]. */
object ApkAnalyzer {
    suspend fun analyze(context: Context, apkPath: String): ApkAnalysisReport = withContext(Dispatchers.IO) {
        val file = File(apkPath)
        val archive = ApkArchiveInspector.inspectArchive(file, computeSha256 = true)
        val pm = context.packageManager
        var warn: String? = null
        val pkgInfo = readArchiveInfoSafe(pm, apkPath, buildArchiveFlags(includeComponents = true, includeSignatures = true))
            ?: readArchiveInfoSafe(pm, apkPath, buildArchiveFlags(includeComponents = false, includeSignatures = true))
                ?.also { warn = AppStrings.get(R.string.apk_warn_partial_components) }
            ?: readArchiveInfoSafe(pm, apkPath, PackageManager.GET_PERMISSIONS)
                ?.also { warn = AppStrings.get(R.string.apk_warn_partial_components) }
            ?: return@withContext ApkAnalysisReport(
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
        val appInfo = pkgInfo.applicationInfo?.apply {
            sourceDir = apkPath
            publicSourceDir = apkPath
        }
        val pkg = pkgInfo.packageName
        val flags = appInfo?.flags ?: 0
        val vc = pkgInfo.compatVersionCode()
        val certs = extractCertificates(pkgInfo).ifEmpty { readJarFallbackCertificates(file) }
        val sec = ApkSecurityFlags(
            debuggable = (flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            allowBackup = (flags and ApplicationInfo.FLAG_ALLOW_BACKUP) != 0,
            usesCleartextTraffic = (flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0,
            testOnly = (flags and ApplicationInfo.FLAG_TEST_ONLY) != 0,
            largeHeap = (flags and ApplicationInfo.FLAG_LARGE_HEAP) != 0,
            extractNativeLibs = (flags and ApplicationInfo.FLAG_EXTRACT_NATIVE_LIBS) != 0,
        )
        val components = buildList {
            pkgInfo.activities.orEmpty().forEach { add(it.toComp(ApkComponentKind.ACTIVITY, pkg, it.permission)) }
            pkgInfo.services.orEmpty().forEach { add(it.toComp(ApkComponentKind.SERVICE, pkg, it.permission)) }
            pkgInfo.receivers.orEmpty().forEach { add(it.toComp(ApkComponentKind.RECEIVER, pkg, it.permission)) }
            pkgInfo.providers.orEmpty().forEach {
                val perm = it.readPermission?.takeIf(String::isNotBlank) ?: it.writePermission
                add(it.toComp(ApkComponentKind.PROVIDER, pkg, perm))
            }
        }.distinctBy { it.kind to it.name }.sortedWith(
            compareBy<ApkComponentInfo> { it.kind.ordinal }
                .thenByDescending { it.exported }
                .thenBy { it.simpleName.lowercase(Locale.ROOT) },
        )

        val appName = runCatching { appInfo?.let { pm.getApplicationLabel(it).toString() } }
            .getOrNull()
            ?.takeIf(String::isNotBlank)
            ?: pkg
        val versionName = pkgInfo.versionName?.takeIf(String::isNotBlank)
            ?: AppStrings.get(R.string.common_unknown)
        val compileSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appInfo?.compileSdkVersion ?: 0
        } else {
            0
        }
        val permissions = pkgInfo.requestedPermissions.orEmpty()
            .distinct()
            .map(ApkArchiveInspector::classifyPermission)
            .sortedWith(
                compareBy<ApkPermissionInfo> { it.risk.ordinal }
                    .thenBy { it.shortName.lowercase(Locale.ROOT) },
            )
        val features = pkgInfo.reqFeatures.orEmpty()
            .mapNotNull { it.name?.takeIf(String::isNotBlank) }
            .distinct()
            .sorted()

        @Suppress("DEPRECATION")
        ApkAnalysisReport(
            filePath = apkPath,
            fileName = file.name,
            appName = appName,
            packageName = pkg,
            versionName = versionName,
            versionCode = vc,
            minSdk = appInfo?.minSdkVersion ?: 0,
            targetSdk = appInfo?.targetSdkVersion ?: 0,
            compileSdk = compileSdk,
            sharedUserId = pkgInfo.sharedUserId?.takeIf(String::isNotBlank),
            securityFlags = sec,
            installedCompare = compareWithInstalled(context, pkg, vc, certs),
            archive = archive,
            certificates = certs,
            permissions = permissions,
            components = components,
            features = features,
            parseWarning = warn,
        )
    }

    fun compareWithInstalled(
        context: Context,
        packageName: String,
        apkVersionCode: Long,
        apkCerts: List<ApkCertificateInfo>,
    ): ApkInstalledCompare {
        if (packageName.isBlank()) return ApkInstalledCompare(relation = ApkInstallRelation.NOT_INSTALLED)
        val pm = context.packageManager
        val installed = readInstalledPackageInfo(pm, packageName, signatureFlag())
            ?: readInstalledPackageInfo(pm, packageName, 0)
            ?: return ApkInstalledCompare(
                relation = resolveMissingPackageRelation(
                    sdkInt = Build.VERSION.SDK_INT,
                    hasQueryAllPackages = hasQueryAllPackagesPermission(context),
                ),
            )
        val instCode = installed.compatVersionCode()
        val rel = when {
            apkVersionCode > instCode -> ApkInstallRelation.UPGRADE
            apkVersionCode < instCode -> ApkInstallRelation.DOWNGRADE
            else -> ApkInstallRelation.SAME_VERSION
        }
        val instCerts = extractCertificates(installed)
        val sigMatch = if (apkCerts.isNotEmpty() && instCerts.isNotEmpty()) {
            val a = apkCerts.mapTo(mutableSetOf()) { it.sha256 }
            val b = instCerts.mapTo(mutableSetOf()) { it.sha256 }
            when {
                a == b -> true
                a.any(b::contains) -> null
                else -> false
            }
        } else {
            null
        }
        return ApkInstalledCompare(
            relation = rel,
            installedVersionName = installed.versionName,
            installedVersionCode = instCode,
            signatureMatches = sigMatch,
        )
    }

    fun hasQueryAllPackagesPermission(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.R ||
        context.checkSelfPermission(Manifest.permission.QUERY_ALL_PACKAGES) == PackageManager.PERMISSION_GRANTED

    internal fun resolveMissingPackageRelation(sdkInt: Int, hasQueryAllPackages: Boolean): ApkInstallRelation =
        if (sdkInt < Build.VERSION_CODES.R || hasQueryAllPackages) {
            ApkInstallRelation.NOT_INSTALLED
        } else {
            ApkInstallRelation.UNKNOWN
        }

    @Suppress("DEPRECATION")
    private fun signatureFlag(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }

    private fun readInstalledPackageInfo(pm: PackageManager, pkg: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, flags)
        }
    }.getOrNull()

    private fun readArchiveInfoSafe(pm: PackageManager, path: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, flags)
        }
    }.getOrNull()

    private fun buildArchiveFlags(includeComponents: Boolean, includeSignatures: Boolean): Int {
        var f = PackageManager.GET_PERMISSIONS or PackageManager.GET_CONFIGURATIONS
        if (includeComponents) {
            f = f or PackageManager.GET_ACTIVITIES or
                PackageManager.GET_SERVICES or
                PackageManager.GET_RECEIVERS or
                PackageManager.GET_PROVIDERS or
                PackageManager.MATCH_DISABLED_COMPONENTS
        }
        return if (includeSignatures) f or signatureFlag() else f
    }

    private fun PackageInfo.compatVersionCode(): Long = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        longVersionCode
    } else {
        @Suppress("DEPRECATION")
        versionCode.toLong()
    }

    private fun ComponentInfo.toComp(kind: ApkComponentKind, pkg: String, perm: String?) = ApkComponentInfo(
        kind = kind,
        name = name,
        simpleName = if (pkg.isNotEmpty() && name.startsWith("$pkg.")) name.removePrefix(pkg) else name,
        exported = exported,
        enabled = enabled,
        processName = processName?.takeIf { it != pkg },
        permission = perm?.takeIf(String::isNotBlank),
    )

    internal fun extractCertificates(pkgInfo: PackageInfo): List<ApkCertificateInfo> {
        val raw: Array<out Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.signingInfo?.let {
                if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
            }.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures.orEmpty()
        }
        if (raw.isEmpty()) return emptyList()
        val cf = runCatching { CertificateFactory.getInstance("X.509") }.getOrNull() ?: return emptyList()
        return raw.mapNotNull {
            runCatching {
                (cf.generateCertificate(ByteArrayInputStream(it.toByteArray())) as? X509Certificate)?.let(::toCertInfo)
            }.getOrNull()
        }.distinctBy { it.sha256 }
    }

    internal fun readJarFallbackCertificates(file: File): List<ApkCertificateInfo> = runCatching {
        if (!file.isFile) return@runCatching emptyList()
        val cf = CertificateFactory.getInstance("X.509")
        val out = mutableListOf<ApkCertificateInfo>()
        ZipFile(file).use { zf ->
            val en = zf.entries()
            while (en.hasMoreElements()) {
                val e = en.nextElement()
                val n = e.name.uppercase(Locale.ROOT)
                val isSigFile = n.endsWith(".RSA") || n.endsWith(".DSA") || n.endsWith(".EC")
                if (!n.startsWith("META-INF/") || e.isDirectory || !isSigFile) continue
                runCatching {
                    zf.getInputStream(e).use { stream ->
                        cf.generateCertificates(stream).forEach { c ->
                            (c as? X509Certificate)?.let { x -> out += toCertInfo(x) }
                        }
                    }
                }
            }
        }
        out.distinctBy { it.sha256 }
    }.getOrDefault(emptyList())

    internal fun toCertInfo(cert: X509Certificate): ApkCertificateInfo {
        val enc = cert.encoded
        val notAfter = cert.notAfter?.time ?: 0L
        return ApkCertificateInfo(
            subject = cert.subjectX500Principal?.name.orEmpty(),
            issuer = cert.issuerX500Principal?.name.orEmpty(),
            sha256 = ApkArchiveInspector.formatFingerprintColonHex(MessageDigest.getInstance("SHA-256").digest(enc)),
            sha1 = ApkArchiveInspector.formatFingerprintColonHex(MessageDigest.getInstance("SHA-1").digest(enc)),
            serialNumber = cert.serialNumber.toString(16).uppercase(Locale.ROOT),
            sigAlgName = cert.sigAlgName.orEmpty(),
            notBeforeMs = cert.notBefore?.time ?: 0L,
            notAfterMs = notAfter,
            isExpired = notAfter in 1L until System.currentTimeMillis(),
        )
    }
}
