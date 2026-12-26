package com.origami.files.data.apk

import com.origami.files.data.ConnectionVault
import com.origami.files.data.ApkArchiveInspector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.pkcs.EncryptedPrivateKeyInfo as BcEncryptedPrivateKeyInfo
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ApkSigningProfile(
    val id: String,
    val name: String,
    val filePath: String,
    val storeType: String,
    val alias: String,
    val storePassword: String,
    val keyPassword: String,
    val subject: String,
    val sha256: String,
    val isBuiltIn: Boolean = false,
)

data class LoadedSigningKey(
    val profileId: String,
    val profileName: String,
    val privateKey: PrivateKey,
    val certificates: List<X509Certificate>,
    val sha256: String,
)

data class CreateKeystoreRequest(
    val profileName: String,
    val alias: String,
    val storePassword: String,
    val keyPassword: String = storePassword,
    val commonName: String,
    val organization: String = "",
    val validityYears: Int = 25,
)

data class ImportKeystoreRequest(
    val profileName: String,
    val sourceFile: File,
    val storePassword: String,
    val alias: String = "",
    val keyPassword: String = storePassword,
)

/**
 * Manages APK signing profiles (built-in debug key, on-device generated PKCS12 keys,
 * and imported JKS / PKCS12 / BKS keystores) inside app-private storage.
 */
class ApkKeystoreManager(
    private val baseDir: File,
    private val profileKey: () -> javax.crypto.SecretKey = { ConnectionVault.androidKey("origami.apk.profiles.v1") },
) {

    companion object {
        const val BUILTIN_DEBUG_ID = "builtin_debug"
        private const val BUILTIN_DEBUG_FILE = "origami_debug.p12"
        private const val BUILTIN_DEBUG_ALIAS = "origamidebug"
        private const val BUILTIN_DEBUG_PASS = "origami_debug_store"
        const val MAX_KEYSTORE_BYTES = 8 * 1024 * 1024
        internal fun copyBounded(input: java.io.InputStream, output: java.io.OutputStream) {
            val buffer = ByteArray(8192)
            var count = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) return
                count += n
                require(count <= MAX_KEYSTORE_BYTES) { "Keystore exceeds 8 MiB" }
                output.write(buffer, 0, n)
            }
        }

        private const val ENCRYPTED_PREFIX = "origami-keystore-v1:"
        private const val PROFILES_TSV = "profiles.tsv"

        private val bcProvider: BouncyCastleProvider by lazy { BouncyCastleProvider() }

        fun generateSelfSignedRsaKeyPair(
            commonName: String,
            organization: String,
            validityYears: Int,
        ): Pair<PrivateKey, X509Certificate> {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val pair = kpg.generateKeyPair()

            val now = System.currentTimeMillis()
            val notBefore = Date(now - 60_000L)
            val years = validityYears.coerceIn(1, 100).toLong()
            val notAfter = Date(now + years * 365L * 24L * 3600L * 1000L)
            val serial = BigInteger(128, SecureRandom()).abs().max(BigInteger.ONE)

            val nameBuilder = X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.CN, commonName.ifBlank { "Origami Signer" })
            if (organization.isNotBlank()) {
                nameBuilder.addRDN(BCStyle.O, organization)
            }
            val subject = nameBuilder.build()

            val builder = JcaX509v3CertificateBuilder(
                subject,
                serial,
                notBefore,
                notAfter,
                subject,
                pair.public,
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider(bcProvider)
                .build(pair.private)
            val certHolder = builder.build(signer)
            val cert = JcaX509CertificateConverter()
                .setProvider(bcProvider)
                .getCertificate(certHolder)
            return pair.private to cert
        }

        fun certSha256(cert: X509Certificate): String =
            ApkArchiveInspector.formatFingerprintColonHex(
                MessageDigest.getInstance("SHA-256").digest(cert.encoded),
            )

        /**
         * Reads a private key and X.509 certificate chain from a PKCS12, BKS, or JKS keystore.
         * Includes a pure-Kotlin JKS reader so Android Studio `.jks` files work natively on Android
         * where the platform JVM does not ship the Sun `JKS` provider.
         */
        fun loadKeyFromFile(
            file: File,
            storePassword: String,
            preferredAlias: String = "",
            keyPassword: String = storePassword,
        ): Triple<String, String, Pair<PrivateKey, List<X509Certificate>>> {
            require(file.isFile) { "Keystore file does not exist: ${file.absolutePath}" }
            require(file.length() in 1..MAX_KEYSTORE_BYTES.toLong()) { "Invalid keystore size (max 8 MiB)" }
            val rawBytes = file.inputStream().use { input ->
                java.io.ByteArrayOutputStream().also { copyBounded(input, it) }.toByteArray()
            }
            val errors = mutableListOf<String>()

            // Detect JKS magic (0xFEEDFEED) first so .jks works identically on Android & JVM
            if (JksKeyStoreReader.isJksHeader(rawBytes)) {
                runCatching {
                    val result = JksKeyStoreReader.readPrivateKeyEntry(
                        bytes = rawBytes,
                        storePassword = storePassword,
                        preferredAlias = preferredAlias,
                        keyPassword = keyPassword,
                    )
                    return Triple("JKS", result.alias, result.privateKey to result.certificates)
                }.onFailure { errors += "JKS: ${it.message}" }
            }

            // Try PKCS12, BKS (BouncyCastle), and platform JKS (JVM fallback)
            val candidates = listOf(
                "PKCS12" to null, "PKCS12" to bcProvider,
                "BKS" to bcProvider,
                "UBER" to bcProvider,
                "JKS" to null,
            )
            for ((type, provider) in candidates) {
                runCatching {
                    val ks = if (provider != null) KeyStore.getInstance(type, provider) else KeyStore.getInstance(type)
                    ByteArrayInputStream(rawBytes).use { ks.load(it, storePassword.toCharArray()) }
                    val keyAliases = buildList {
                        val en = ks.aliases()
                        while (en.hasMoreElements()) {
                            val a = en.nextElement()
                            if (ks.isKeyEntry(a)) add(a)
                        }
                    }
                    require(keyAliases.isNotEmpty()) { "No private key entry found in keystore" }
                    val resolvedAlias = when {
                        preferredAlias.isBlank() -> keyAliases.first()
                        preferredAlias in keyAliases -> preferredAlias
                        else -> keyAliases.firstOrNull { it.equals(preferredAlias, ignoreCase = true) }
                            ?: error("Alias '$preferredAlias' not found (available: ${keyAliases.joinToString()})")
                    }
                    val key = (try { ks.getKey(resolvedAlias, keyPassword.toCharArray()) } catch (_: java.security.UnrecoverableKeyException) { null }
                        ?: ks.getKey(resolvedAlias, storePassword.toCharArray())) as? PrivateKey
                        ?: error("Failed to recover private key for alias '$resolvedAlias'")
                    val certs = ks.getCertificateChain(resolvedAlias)
                        ?.mapNotNull { it as? X509Certificate }
                        ?.takeIf { it.isNotEmpty() }
                        ?: listOfNotNull(ks.getCertificate(resolvedAlias) as? X509Certificate)
                    require(certs.isNotEmpty()) { "No X.509 certificate found for alias '$resolvedAlias'" }
                    return Triple(type, resolvedAlias, key to certs)
                }.onFailure { errors += "$type: ${it.message}" }
            }

            error(errors.firstOrNull() ?: "Unsupported keystore format or wrong password")
        }

        /**
         * Inspects private-key aliases inside a keystore file without importing it.
         */
        fun listAliases(file: File, storePassword: String): Result<List<String>> = runCatching {
            require(file.length() in 1..MAX_KEYSTORE_BYTES.toLong()) { "Invalid keystore size (max 8 MiB)" }
            val rawBytes = file.inputStream().use { input ->
                java.io.ByteArrayOutputStream().also { copyBounded(input, it) }.toByteArray()
            }
            if (JksKeyStoreReader.isJksHeader(rawBytes)) {
                val aliases = JksKeyStoreReader.listKeyAliases(rawBytes, storePassword)
                if (aliases.isNotEmpty()) return@runCatching aliases
            }
            val candidates = listOf("PKCS12" to null, "PKCS12" to bcProvider, "BKS" to bcProvider, "JKS" to null)
            var lastErr: Throwable? = null
            for ((type, provider) in candidates) {
                try {
                    val ks = if (provider != null) KeyStore.getInstance(type, provider) else KeyStore.getInstance(type)
                    ByteArrayInputStream(rawBytes).use { ks.load(it, storePassword.toCharArray()) }
                    val aliases = buildList {
                        val en = ks.aliases()
                        while (en.hasMoreElements()) {
                            val a = en.nextElement()
                            if (ks.isKeyEntry(a)) add(a)
                        }
                    }
                    return@runCatching aliases
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            throw (lastErr ?: IllegalArgumentException("Unable to read keystore"))
        }
    }

    private val storeDir: File get() = File(baseDir, "apk_keystores").apply { mkdirs() }
    private val profilesFile: File get() = File(storeDir, PROFILES_TSV)

    suspend fun listProfiles(): List<ApkSigningProfile> = withContext(Dispatchers.IO) {
        val builtIn = ensureBuiltInDebugProfile()
        val saved = readSavedProfiles().filter { File(it.filePath).isFile }
        listOf(builtIn) + saved
    }

    suspend fun loadSigningKey(profileId: String): Result<LoadedSigningKey> = withContext(Dispatchers.IO) {
        runCatching {
            val all = listProfiles()
            val profile = requireNotNull(all.firstOrNull { it.id == profileId }) { "Selected signing key is unavailable" }
            val (_, _, keyPair) = loadKeyFromFile(
                file = File(profile.filePath),
                storePassword = profile.storePassword,
                preferredAlias = profile.alias,
                keyPassword = profile.keyPassword,
            )
            check(certSha256(keyPair.second.first()) == profile.sha256) { "Signing certificate changed" }
            LoadedSigningKey(
                profileId = profile.id,
                profileName = profile.name,
                privateKey = keyPair.first,
                certificates = keyPair.second,
                sha256 = certSha256(keyPair.second.first()),
            )
        }
    }

    suspend fun createKeystore(request: CreateKeystoreRequest): Result<ApkSigningProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(request.profileName.isNotBlank()) { "Profile name cannot be blank" }
            require(request.alias.isNotBlank()) { "Key alias cannot be blank" }
            require(request.storePassword.length >= 6) { "Password must be at least 6 characters" }
            val effectiveKeyPass = request.keyPassword.ifBlank { request.storePassword }

            val (privKey, cert) = generateSelfSignedRsaKeyPair(
                commonName = request.commonName.ifBlank { request.profileName },
                organization = request.organization,
                validityYears = request.validityYears,
            )
            val id = UUID.randomUUID().toString()
            val targetFile = File(storeDir, "ks_${id.take(8)}.p12")

            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry(request.alias.trim(), privKey, effectiveKeyPass.toCharArray(), arrayOf(cert))
            FileOutputStream(targetFile).use { ks.store(it, request.storePassword.toCharArray()) }

            val profile = ApkSigningProfile(
                id = id,
                name = request.profileName.trim(),
                filePath = targetFile.absolutePath,
                storeType = "PKCS12",
                alias = request.alias.trim(),
                storePassword = request.storePassword,
                keyPassword = effectiveKeyPass,
                subject = cert.subjectX500Principal?.name.orEmpty(),
                sha256 = certSha256(cert),
                isBuiltIn = false,
            )
            synchronized(this@ApkKeystoreManager) { writeSavedProfiles(readSavedProfiles() + profile) }
            profile
        }
    }

    suspend fun importKeystore(request: ImportKeystoreRequest): Result<ApkSigningProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(request.sourceFile.isFile) { "Keystore file not found" }
            val effectiveKeyPass = request.keyPassword.ifBlank { request.storePassword }
            val (storeType, resolvedAlias, keyPair) = loadKeyFromFile(
                file = request.sourceFile,
                storePassword = request.storePassword,
                preferredAlias = request.alias.trim(),
                keyPassword = effectiveKeyPass,
            )
            val cert = keyPair.second.first()
            val id = UUID.randomUUID().toString()
            val ext = request.sourceFile.extension.lowercase(Locale.ROOT).ifBlank { "keystore" }
            val copied = File(storeDir, "imp_${id.take(8)}.$ext")
            request.sourceFile.copyTo(copied, overwrite = true)

            val profile = ApkSigningProfile(
                id = id,
                name = request.profileName.trim().ifBlank { request.sourceFile.nameWithoutExtension },
                filePath = copied.absolutePath,
                storeType = storeType,
                alias = resolvedAlias,
                storePassword = request.storePassword,
                keyPassword = effectiveKeyPass,
                subject = cert.subjectX500Principal?.name.orEmpty(),
                sha256 = certSha256(cert),
                isBuiltIn = false,
            )
            synchronized(this@ApkKeystoreManager) { writeSavedProfiles(readSavedProfiles() + profile) }
            profile
        }
    }

    suspend fun deleteProfile(profileId: String): Boolean = withContext(Dispatchers.IO) {
        if (profileId == BUILTIN_DEBUG_ID) return@withContext false
        synchronized(this@ApkKeystoreManager) {
            val current = readSavedProfiles()
            val target = current.firstOrNull { it.id == profileId } ?: return@synchronized false
            writeSavedProfiles(current.filterNot { it.id == profileId })
            runCatching { File(target.filePath).delete() }
            true
        }
    }

    @Synchronized
    private fun ensureBuiltInDebugProfile(): ApkSigningProfile {
        val file = File(storeDir, BUILTIN_DEBUG_FILE)
        if (!file.isFile) {
            val (privKey, cert) = generateSelfSignedRsaKeyPair(
                commonName = "Origami Debug",
                organization = "Origami Files",
                validityYears = 25,
            )
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry(BUILTIN_DEBUG_ALIAS, privKey, BUILTIN_DEBUG_PASS.toCharArray(), arrayOf(cert))
            FileOutputStream(file).use { ks.store(it, BUILTIN_DEBUG_PASS.toCharArray()) }
        }
        val (_, _, keyPair) = loadKeyFromFile(file, BUILTIN_DEBUG_PASS, BUILTIN_DEBUG_ALIAS, BUILTIN_DEBUG_PASS)
        val cert = keyPair.second.first()
        return ApkSigningProfile(
            id = BUILTIN_DEBUG_ID,
            name = "Origami Debug",
            filePath = file.absolutePath,
            storeType = "PKCS12",
            alias = BUILTIN_DEBUG_ALIAS,
            storePassword = BUILTIN_DEBUG_PASS,
            keyPassword = BUILTIN_DEBUG_PASS,
            subject = cert.subjectX500Principal?.name.orEmpty(),
            sha256 = certSha256(cert),
            isBuiltIn = true,
        )
    }

    @Synchronized
    private fun readSavedProfiles(): List<ApkSigningProfile> {
        if (!profilesFile.isFile) return emptyList()
        val raw = profilesFile.readText()
        val encrypted = raw.startsWith(ENCRYPTED_PREFIX)
        val text = if (encrypted) {
            runCatching { ConnectionVault.decrypt(raw.removePrefix(ENCRYPTED_PREFIX), profileKey()) }
                .getOrNull() ?: return emptyList()
        } else {
            raw
        }
        val profiles = run {
            val decoder = Base64.getDecoder()
            fun dec(s: String): String = String(decoder.decode(s), Charsets.UTF_8)
            text.lines()
                .filter { it.isNotBlank() }
                .mapNotNull { line ->
                    val cols = line.split('\t')
                    require(cols.size >= 9) { "Invalid signing profile" }
                    ApkSigningProfile(
                        id = dec(cols[0]),
                        name = dec(cols[1]),
                        filePath = dec(cols[2]),
                        storeType = dec(cols[3]),
                        alias = dec(cols[4]),
                        storePassword = dec(cols[5]),
                        keyPassword = dec(cols[6]),
                        subject = dec(cols[7]),
                        sha256 = dec(cols[8]),
                        isBuiltIn = false,
                    )
                }
        }
        if (!encrypted) writeSavedProfiles(profiles)
        return profiles
    }

    private fun writeSavedProfiles(profiles: List<ApkSigningProfile>) {
        val encoder = Base64.getEncoder()
        fun enc(s: String): String = encoder.encodeToString(s.toByteArray(Charsets.UTF_8))
        val text = profiles.joinToString("\n") { p ->
            listOf(
                enc(p.id),
                enc(p.name),
                enc(p.filePath),
                enc(p.storeType),
                enc(p.alias),
                enc(p.storePassword),
                enc(p.keyPassword),
                enc(p.subject),
                enc(p.sha256),
            ).joinToString("\t")
        }
        val sealed = ENCRYPTED_PREFIX + ConnectionVault.encrypt(text, profileKey())
        val tmp = File.createTempFile("profiles", ".tmp", storeDir)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(sealed.toByteArray())
                out.fd.sync()
            }
            java.nio.file.Files.move(tmp.toPath(), profilesFile.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }
}

/**
 * Pure-Kotlin reader for Java KeyStore (JKS v1/v2, magic `0xFEEDFEED`) private key entries,
 * implementing the Sun JKS SHA-1 integrity verification and Sun KeyProtector XOR decryption so
 * Android Studio `.jks` files work seamlessly on Android devices where the `JKS` provider is absent.
 */
internal object JksKeyStoreReader {
    private const val JKS_MAGIC = 0xFEEDFEED.toInt()
    private const val TAG_PRIVATE_KEY = 1
    private const val TAG_TRUSTED_CERT = 2
    private const val SUN_KEY_PROTECTOR_OID = "1.3.6.1.4.1.42.2.17.1.1"
    private val WHITENING = "Mighty Aphrodite".toByteArray(Charsets.UTF_8)

    data class JksKeyEntry(
        val alias: String,
        val privateKey: PrivateKey,
        val certificates: List<X509Certificate>,
    )

    fun isJksHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val magic = ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
        return magic == JKS_MAGIC
    }

    private fun readBoundedBytes(dis: DataInputStream, len: Int, maxRemaining: Int): ByteArray {
        require(len in 0..maxRemaining) { "Invalid JKS field length: $len" }
        val buf = ByteArray(len)
        dis.readFully(buf)
        return buf
    }

    fun listKeyAliases(bytes: ByteArray, storePassword: String): List<String> {
        verifyIntegrity(bytes, storePassword)
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        val magic = dis.readInt()
        require(magic == JKS_MAGIC) { "Not a valid JKS file" }
        val version = dis.readInt()
        require(version == 1 || version == 2) { "Unsupported JKS version: $version" }
        val count = dis.readInt()
        require(count in 0..bytes.size) { "Invalid JKS entry count: $count" }
        val aliases = mutableListOf<String>()
        for (i in 0 until count) {
            val tag = dis.readInt()
            val alias = dis.readUTF()
            dis.readLong() // timestamp
            when (tag) {
                TAG_PRIVATE_KEY -> {
                    aliases += alias
                    val keyLen = dis.readInt()
                    require(keyLen in 0..bytes.size) { "Invalid JKS key length: $keyLen" }
                    skipExact(dis, keyLen)
                    val certCount = dis.readInt()
                    require(certCount in 0..(bytes.size / 4)) { "Invalid JKS cert count: $certCount" }
                    repeat(certCount) {
                        if (version == 2) dis.readUTF()
                        val certLen = dis.readInt()
                        require(certLen in 0..bytes.size) { "Invalid JKS cert length: $certLen" }
                        skipExact(dis, certLen)
                    }
                }
                TAG_TRUSTED_CERT -> {
                    if (version == 2) dis.readUTF()
                    val certLen = dis.readInt()
                    require(certLen in 0..bytes.size) { "Invalid JKS cert length: $certLen" }
                    skipExact(dis, certLen)
                }
                else -> error("Unknown JKS entry tag: $tag")
            }
        }
        return aliases
    }

    fun readPrivateKeyEntry(
        bytes: ByteArray,
        storePassword: String,
        preferredAlias: String,
        keyPassword: String,
    ): JksKeyEntry {
        verifyIntegrity(bytes, storePassword)
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        val magic = dis.readInt()
        require(magic == JKS_MAGIC) { "Not a valid JKS file" }
        val version = dis.readInt()
        require(version == 1 || version == 2) { "Unsupported JKS version: $version" }
        val count = dis.readInt()
        require(count in 0..bytes.size) { "Invalid JKS entry count: $count" }
        val cf = CertificateFactory.getInstance("X.509")

        val rawEntries = mutableListOf<Triple<String, ByteArray, List<X509Certificate>>>()
        for (i in 0 until count) {
            val tag = dis.readInt()
            val alias = dis.readUTF()
            dis.readLong()
            when (tag) {
                TAG_PRIVATE_KEY -> {
                    val keyLen = dis.readInt()
                    val encKey = readBoundedBytes(dis, keyLen, bytes.size)
                    val certCount = dis.readInt()
                    require(certCount in 0..(bytes.size / 4)) { "Invalid JKS cert count: $certCount" }
                    val certs = ArrayList<X509Certificate>(certCount)
                    repeat(certCount) {
                        if (version == 2) dis.readUTF()
                        val certLen = dis.readInt()
                        val certBytes = readBoundedBytes(dis, certLen, bytes.size)
                        val cert = cf.generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
                        certs += cert
                    }
                    rawEntries += Triple(alias, encKey, certs)
                }
                TAG_TRUSTED_CERT -> {
                    if (version == 2) dis.readUTF()
                    val certLen = dis.readInt()
                    skipExact(dis, certLen)
                }
                else -> error("Unknown JKS entry tag: $tag")
            }
        }
        require(rawEntries.isNotEmpty()) { "No private key entry in JKS keystore" }
        val picked = when {
            preferredAlias.isBlank() -> rawEntries.first()
            else -> rawEntries.firstOrNull { it.first == preferredAlias }
                ?: rawEntries.firstOrNull { it.first.equals(preferredAlias, ignoreCase = true) }
                ?: error("Alias '$preferredAlias' not found in JKS")
        }
        val (alias, encKeyBytes, certs) = picked
        val privateKey = runCatching {
            decryptJksPrivateKey(encKeyBytes, keyPassword, certs.first().publicKey.algorithm)
        }.getOrElse { firstErr ->
            if (keyPassword != storePassword) {
                decryptJksPrivateKey(encKeyBytes, storePassword, certs.first().publicKey.algorithm)
            } else {
                throw firstErr
            }
        }
        return JksKeyEntry(alias, privateKey, certs)
    }

    private fun verifyIntegrity(bytes: ByteArray, storePassword: String) {
        require(bytes.size > 20) { "Truncated JKS file" }
        val dataLen = bytes.size - 20
        val md = MessageDigest.getInstance("SHA-1")
        md.update(passwordToUtf16Be(storePassword))
        md.update(WHITENING)
        md.update(bytes, 0, dataLen)
        val expected = md.digest()
        val actual = bytes.copyOfRange(dataLen, bytes.size)
        require(MessageDigest.isEqual(expected, actual)) { "Incorrect JKS keystore password or corrupted file" }
    }

    private fun decryptJksPrivateKey(
        encryptedKeyInfoBytes: ByteArray,
        keyPassword: String,
        keyAlgorithmHint: String,
    ): PrivateKey {
        val epki = BcEncryptedPrivateKeyInfo.getInstance(encryptedKeyInfoBytes)
        val algOid = epki.encryptionAlgorithm.algorithm.id
        require(algOid == SUN_KEY_PROTECTOR_OID) {
            "Unsupported JKS key encryption algorithm OID: $algOid"
        }
        val protectedKey = epki.encryptedData
        require(protectedKey.size > 40) { "Invalid protected private key length" }

        val salt = protectedKey.copyOfRange(0, 20)
        val encLen = protectedKey.size - 40
        val encrypted = protectedKey.copyOfRange(20, 20 + encLen)
        val checkDigest = protectedKey.copyOfRange(20 + encLen, protectedKey.size)
        val passBytes = passwordToUtf16Be(keyPassword)

        val md = MessageDigest.getInstance("SHA-1")
        var digest = salt
        val plain = ByteArray(encLen)
        var offset = 0
        while (offset < encLen) {
            md.reset()
            md.update(passBytes)
            md.update(digest)
            digest = md.digest()
            val chunk = minOf(20, encLen - offset)
            for (i in 0 until chunk) {
                plain[offset + i] = (encrypted[offset + i].toInt() xor digest[i].toInt()).toByte()
            }
            offset += chunk
        }

        md.reset()
        md.update(passBytes)
        md.update(plain)
        val computedCheck = md.digest()
        require(MessageDigest.isEqual(computedCheck, checkDigest)) { "Incorrect private key password" }

        val keySpec = PKCS8EncodedKeySpec(plain)
        val algorithms = listOf(keyAlgorithmHint, "RSA", "EC", "DSA").distinct()
        for (kAlg in algorithms) {
            runCatching { return KeyFactory.getInstance(kAlg).generatePrivate(keySpec) }
        }
        error("Unable to decode PKCS#8 private key (algorithm: $keyAlgorithmHint)")
    }

    private fun passwordToUtf16Be(password: String): ByteArray {
        val out = ByteArray(password.length * 2)
        for (i in password.indices) {
            val c = password[i].code
            out[i * 2] = ((c ushr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (c and 0xFF).toByte()
        }
        return out
    }

    private fun skipExact(dis: DataInputStream, count: Int) {
        var remaining = count
        while (remaining > 0) {
            val skipped = dis.skipBytes(remaining)
            if (skipped <= 0) {
                if (dis.read() == -1) error("Unexpected EOF in JKS")
                remaining--
            } else {
                remaining -= skipped
            }
        }
    }
}
