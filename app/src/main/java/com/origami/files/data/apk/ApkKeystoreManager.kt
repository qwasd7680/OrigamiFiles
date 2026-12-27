package com.origami.files.data.apk

import com.origami.files.data.ApkArchiveInspector
import com.origami.files.data.AtomicPersistence
import com.origami.files.data.ConnectionVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import org.bouncycastle.asn1.pkcs.EncryptedPrivateKeyInfo as BcEncryptedPrivateKeyInfo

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

/** Manages APK signing profiles (built-in debug, generated PKCS12, imported JKS/PKCS12/BKS). */
class ApkKeystoreManager(
    private val baseDir: File,
    private val profileKey: () -> SecretKey = { ConnectionVault.androidKey("origami.apk.profiles.v1") },
) {
    companion object {
        const val BUILTIN_DEBUG_ID = "builtin_debug"
        private const val BUILTIN_DEBUG_FILE = "origami_debug.p12"
        private const val BUILTIN_DEBUG_ALIAS = "origamidebug"
        private const val BUILTIN_DEBUG_PASS = "origami_debug_store"
        const val MAX_KEYSTORE_BYTES = 8 * 1024 * 1024
        private const val ENCRYPTED_PREFIX = "origami-keystore-v1:"
        private const val PROFILES_TSV = "profiles.tsv"
        private val bcProvider: BouncyCastleProvider by lazy { BouncyCastleProvider() }
        private val KEYSTORE_CANDIDATES by lazy {
            listOf(
                "PKCS12" to null,
                "PKCS12" to bcProvider,
                "BKS" to bcProvider,
                "UBER" to bcProvider,
                "JKS" to null,
            )
        }

        internal fun copyBounded(input: InputStream, output: OutputStream) {
            val buf = ByteArray(8192)
            var count = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) return
                count += n
                require(count <= MAX_KEYSTORE_BYTES) { "Keystore exceeds 8 MiB" }
                output.write(buf, 0, n)
            }
        }

        private fun readKeystoreBytes(file: File): ByteArray {
            require(file.isFile) { "Keystore file does not exist: ${file.absolutePath}" }
            require(file.length() in 1..MAX_KEYSTORE_BYTES.toLong()) { "Invalid keystore size (max 8 MiB)" }
            return file.inputStream().use { input ->
                ByteArrayOutputStream().also { copyBounded(input, it) }.toByteArray()
            }
        }

        fun generateSelfSignedRsaKeyPair(
            commonName: String,
            organization: String,
            validityYears: Int,
        ): Pair<PrivateKey, X509Certificate> {
            val pair = KeyPairGenerator.getInstance("RSA")
                .apply { initialize(2048, SecureRandom()) }
                .generateKeyPair()
            val now = System.currentTimeMillis()
            val subject = X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.CN, commonName.ifBlank { "Origami Signer" })
                .apply { if (organization.isNotBlank()) addRDN(BCStyle.O, organization) }
                .build()
            val holder = JcaX509v3CertificateBuilder(
                subject,
                BigInteger(128, SecureRandom()).abs().max(BigInteger.ONE),
                Date(now - 60_000L),
                Date(now + validityYears.coerceIn(1, 100).toLong() * 365L * 86_400_000L),
                subject,
                pair.public,
            ).build(JcaContentSignerBuilder("SHA256withRSA").setProvider(bcProvider).build(pair.private))
            return pair.private to JcaX509CertificateConverter().setProvider(bcProvider).getCertificate(holder)
        }

        fun certSha256(cert: X509Certificate): String =
            ApkArchiveInspector.formatFingerprintColonHex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))

        /** Reads a private key & X.509 cert chain from PKCS12, BKS, UBER, or JKS (pure-Kotlin fallback). */
        fun loadKeyFromFile(
            file: File,
            storePassword: String,
            preferredAlias: String = "",
            keyPassword: String = storePassword,
        ): Triple<String, String, Pair<PrivateKey, List<X509Certificate>>> {
            val raw = readKeystoreBytes(file)
            val errors = mutableListOf<String>()
            if (JksKeyStoreReader.isJksHeader(raw)) {
                runCatching {
                    val r = JksKeyStoreReader.readPrivateKeyEntry(
                        bytes = raw,
                        storePassword = storePassword,
                        preferredAlias = preferredAlias,
                        keyPassword = keyPassword,
                    )
                    return Triple("JKS", r.alias, r.privateKey to r.certificates)
                }.onFailure { errors += "JKS: ${it.message}" }
            }
            for ((type, provider) in KEYSTORE_CANDIDATES) {
                runCatching {
                    val ks = if (provider != null) KeyStore.getInstance(type, provider) else KeyStore.getInstance(type)
                    ByteArrayInputStream(raw).use { ks.load(it, storePassword.toCharArray()) }
                    val aliases = ks.aliases().toList().filter(ks::isKeyEntry)
                    require(aliases.isNotEmpty()) { "No private key entry found in keystore" }
                    val alias = when {
                        preferredAlias.isBlank() -> aliases.first()
                        preferredAlias in aliases -> preferredAlias
                        else -> aliases.firstOrNull { it.equals(preferredAlias, true) }
                            ?: error("Alias '$preferredAlias' not found (available: ${aliases.joinToString()})")
                    }
                    val recovered = try {
                        ks.getKey(alias, keyPassword.toCharArray())
                    } catch (_: UnrecoverableKeyException) {
                        null
                    } ?: ks.getKey(alias, storePassword.toCharArray())
                    val key = recovered as? PrivateKey
                        ?: error("Failed to recover private key for alias '$alias'")
                    val certs = ks.getCertificateChain(alias)
                        ?.mapNotNull { it as? X509Certificate }
                        ?.takeIf { it.isNotEmpty() }
                        ?: listOfNotNull(ks.getCertificate(alias) as? X509Certificate)
                    require(certs.isNotEmpty()) { "No X.509 certificate found for alias '$alias'" }
                    return Triple(type, alias, key to certs)
                }.onFailure { errors += "$type: ${it.message}" }
            }
            error(errors.firstOrNull() ?: "Unsupported keystore format or wrong password")
        }

        /** Inspects private-key aliases inside a keystore file without importing it. */
        fun listAliases(file: File, storePassword: String): Result<List<String>> = runCatching {
            val raw = readKeystoreBytes(file)
            if (JksKeyStoreReader.isJksHeader(raw)) {
                JksKeyStoreReader.listKeyAliases(raw, storePassword)
                    .takeIf { it.isNotEmpty() }
                    ?.let { return@runCatching it }
            }
            var lastErr: Throwable? = null
            for ((type, provider) in KEYSTORE_CANDIDATES) {
                try {
                    val ks = if (provider != null) KeyStore.getInstance(type, provider) else KeyStore.getInstance(type)
                    ByteArrayInputStream(raw).use { ks.load(it, storePassword.toCharArray()) }
                    return@runCatching ks.aliases().toList().filter(ks::isKeyEntry)
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            throw (lastErr ?: IllegalArgumentException("Unable to read keystore"))
        }
    }

    private val storeDir: File get() = File(baseDir, "apk_keystores").apply { mkdirs() }
    private val profilesFile: File get() = File(storeDir, PROFILES_TSV)

    @Volatile
    private var cachedBuiltInProfile: ApkSigningProfile? = null

    suspend fun listProfiles(): List<ApkSigningProfile> = withContext(Dispatchers.IO) {
        listOf(ensureBuiltInDebugProfile()) + readSavedProfiles().filter { File(it.filePath).isFile }
    }

    suspend fun loadSigningKey(profileId: String): Result<LoadedSigningKey> = withContext(Dispatchers.IO) {
        runCatching {
            val p = requireNotNull(listProfiles().firstOrNull { it.id == profileId }) {
                "Selected signing key is unavailable"
            }
            val (_, _, kp) = loadKeyFromFile(
                file = File(p.filePath),
                storePassword = p.storePassword,
                preferredAlias = p.alias,
                keyPassword = p.keyPassword,
            )
            val sha = certSha256(kp.second.first())
            check(sha == p.sha256) { "Signing certificate changed" }
            LoadedSigningKey(
                profileId = p.id,
                profileName = p.name,
                privateKey = kp.first,
                certificates = kp.second,
                sha256 = sha,
            )
        }
    }

    suspend fun createKeystore(request: CreateKeystoreRequest): Result<ApkSigningProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(request.profileName.isNotBlank()) { "Profile name cannot be blank" }
            require(request.alias.isNotBlank()) { "Key alias cannot be blank" }
            require(request.storePassword.length >= 6) { "Password must be at least 6 characters" }
            val keyPass = request.keyPassword.ifBlank { request.storePassword }
            val alias = request.alias.trim()
            val (privKey, cert) = generateSelfSignedRsaKeyPair(
                commonName = request.commonName.ifBlank { request.profileName },
                organization = request.organization,
                validityYears = request.validityYears,
            )
            val id = UUID.randomUUID().toString()
            val target = File(storeDir, "ks_${id.take(8)}.p12")
            KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry(alias, privKey, keyPass.toCharArray(), arrayOf(cert))
                FileOutputStream(target).use { store(it, request.storePassword.toCharArray()) }
            }
            ApkSigningProfile(
                id = id,
                name = request.profileName.trim(),
                filePath = target.absolutePath,
                storeType = "PKCS12",
                alias = alias,
                storePassword = request.storePassword,
                keyPassword = keyPass,
                subject = cert.subjectX500Principal?.name.orEmpty(),
                sha256 = certSha256(cert),
                isBuiltIn = false,
            ).also {
                synchronized(this@ApkKeystoreManager) {
                    writeSavedProfiles(readSavedProfiles() + it)
                }
            }
        }
    }

    suspend fun importKeystore(request: ImportKeystoreRequest): Result<ApkSigningProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(request.sourceFile.isFile) { "Keystore file not found" }
            val keyPass = request.keyPassword.ifBlank { request.storePassword }
            val (type, alias, kp) = loadKeyFromFile(
                file = request.sourceFile,
                storePassword = request.storePassword,
                preferredAlias = request.alias.trim(),
                keyPassword = keyPass,
            )
            val cert = kp.second.first()
            val id = UUID.randomUUID().toString()
            val ext = request.sourceFile.extension.lowercase(Locale.ROOT).ifBlank { "keystore" }
            val copied = File(storeDir, "imp_${id.take(8)}.$ext")
            request.sourceFile.copyTo(copied, overwrite = true)
            ApkSigningProfile(
                id = id,
                name = request.profileName.trim().ifBlank { request.sourceFile.nameWithoutExtension },
                filePath = copied.absolutePath,
                storeType = type,
                alias = alias,
                storePassword = request.storePassword,
                keyPassword = keyPass,
                subject = cert.subjectX500Principal?.name.orEmpty(),
                sha256 = certSha256(cert),
                isBuiltIn = false,
            ).also {
                synchronized(this@ApkKeystoreManager) {
                    writeSavedProfiles(readSavedProfiles() + it)
                }
            }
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
        cachedBuiltInProfile?.takeIf { it.filePath == file.absolutePath && file.isFile }?.let { return it }
        if (!file.isFile) {
            val (privKey, cert) = generateSelfSignedRsaKeyPair(
                commonName = "Origami Debug",
                organization = "Origami Files",
                validityYears = 25,
            )
            KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry(BUILTIN_DEBUG_ALIAS, privKey, BUILTIN_DEBUG_PASS.toCharArray(), arrayOf(cert))
                FileOutputStream(file).use { store(it, BUILTIN_DEBUG_PASS.toCharArray()) }
            }
        }
        val cert = loadKeyFromFile(
            file = file,
            storePassword = BUILTIN_DEBUG_PASS,
            preferredAlias = BUILTIN_DEBUG_ALIAS,
            keyPassword = BUILTIN_DEBUG_PASS,
        ).third.second.first()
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
        ).also { cachedBuiltInProfile = it }
    }

    @Synchronized
    private fun readSavedProfiles(): List<ApkSigningProfile> {
        if (!profilesFile.isFile) return emptyList()
        val raw = profilesFile.readText()
        val encrypted = raw.startsWith(ENCRYPTED_PREFIX)
        val text = if (encrypted) {
            try {
                ConnectionVault.decrypt(raw.removePrefix(ENCRYPTED_PREFIX), profileKey())
            } catch (_: AEADBadTagException) {
                return emptyList()
            } catch (_: Throwable) {
                return emptyList()
            }
        } else {
            raw
        }
        val decoder = Base64.getDecoder()
        fun dec(s: String): String = String(decoder.decode(s), Charsets.UTF_8)
        val profiles = text.lines().filter(String::isNotBlank).map { line ->
            val c = line.split('\t')
            require(c.size >= 9) { "Invalid signing profile" }
            ApkSigningProfile(
                id = dec(c[0]),
                name = dec(c[1]),
                filePath = dec(c[2]),
                storeType = dec(c[3]),
                alias = dec(c[4]),
                storePassword = dec(c[5]),
                keyPassword = dec(c[6]),
                subject = dec(c[7]),
                sha256 = dec(c[8]),
                isBuiltIn = false,
            )
        }
        if (!encrypted) writeSavedProfiles(profiles)
        return profiles
    }

    private fun writeSavedProfiles(profiles: List<ApkSigningProfile>) {
        val enc = Base64.getEncoder()
        val text = profiles.joinToString("\n") { p ->
            listOf(p.id, p.name, p.filePath, p.storeType, p.alias, p.storePassword, p.keyPassword, p.subject, p.sha256)
                .joinToString("\t") { enc.encodeToString(it.toByteArray(Charsets.UTF_8)) }
        }
        AtomicPersistence.writeTextAtomic(profilesFile, ENCRYPTED_PREFIX + ConnectionVault.encrypt(text, profileKey()))
    }
}

/** Pure-Kotlin reader for Java KeyStore (JKS v1/v2, magic `0xFEEDFEED`) private key entries. */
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

    private data class RawEntry(
        val alias: String,
        val encKey: ByteArray,
        val certs: List<X509Certificate>,
    )

    fun isJksHeader(bytes: ByteArray): Boolean = bytes.size >= 12 &&
        (
            ((bytes[0].toInt() and 0xFF) shl 24) or
                ((bytes[1].toInt() and 0xFF) shl 16) or
                ((bytes[2].toInt() and 0xFF) shl 8) or
                (bytes[3].toInt() and 0xFF)
            ) == JKS_MAGIC

    private fun readBoundedBytes(dis: DataInputStream, len: Int, maxRem: Int): ByteArray {
        require(len in 0..maxRem) { "Invalid JKS field length: $len" }
        return ByteArray(len).also(dis::readFully)
    }

    private fun parseEntries(bytes: ByteArray, storePassword: String, readPayloads: Boolean): List<RawEntry> {
        verifyIntegrity(bytes, storePassword)
        val dis = DataInputStream(ByteArrayInputStream(bytes))
        require(dis.readInt() == JKS_MAGIC) { "Not a valid JKS file" }
        val version = dis.readInt()
        require(version == 1 || version == 2) { "Unsupported JKS version: $version" }
        val count = dis.readInt()
        require(count in 0..bytes.size) { "Invalid JKS entry count: $count" }
        val cf = if (readPayloads) CertificateFactory.getInstance("X.509") else null
        return buildList {
            repeat(count) {
                val tag = dis.readInt()
                val alias = dis.readUTF()
                dis.readLong()
                when (tag) {
                    TAG_PRIVATE_KEY -> {
                        val keyLen = dis.readInt()
                        val encKey = if (readPayloads) {
                            readBoundedBytes(dis, keyLen, bytes.size)
                        } else {
                            require(keyLen in 0..bytes.size) { "Invalid JKS key length: $keyLen" }
                            skipExact(dis, keyLen)
                            ByteArray(0)
                        }
                        val certCount = dis.readInt()
                        require(certCount in 0..(bytes.size / 4)) { "Invalid JKS cert count: $certCount" }
                        val certs = if (readPayloads) ArrayList<X509Certificate>(certCount) else mutableListOf()
                        repeat(certCount) {
                            if (version == 2) dis.readUTF()
                            val certLen = dis.readInt()
                            if (readPayloads) {
                                val certFactory = checkNotNull(cf) { "CertificateFactory unavailable" }
                                val certBytes = readBoundedBytes(dis, certLen, bytes.size)
                                certs += certFactory.generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
                            } else {
                                require(certLen in 0..bytes.size) { "Invalid JKS cert length: $certLen" }
                                skipExact(dis, certLen)
                            }
                        }
                        add(RawEntry(alias = alias, encKey = encKey, certs = certs))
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
        }
    }

    fun listKeyAliases(bytes: ByteArray, storePassword: String): List<String> =
        parseEntries(bytes = bytes, storePassword = storePassword, readPayloads = false).map { it.alias }

    fun readPrivateKeyEntry(
        bytes: ByteArray,
        storePassword: String,
        preferredAlias: String,
        keyPassword: String,
    ): JksKeyEntry {
        val entries = parseEntries(bytes = bytes, storePassword = storePassword, readPayloads = true)
        require(entries.isNotEmpty()) { "No private key entry in JKS keystore" }
        val picked = if (preferredAlias.isBlank()) {
            entries.first()
        } else {
            entries.firstOrNull { it.alias == preferredAlias }
                ?: entries.firstOrNull { it.alias.equals(preferredAlias, true) }
                ?: error("Alias '$preferredAlias' not found in JKS")
        }
        val alg = picked.certs.first().publicKey.algorithm
        val key = runCatching {
            decryptJksPrivateKey(encryptedKeyInfoBytes = picked.encKey, keyPassword = keyPassword, algHint = alg)
        }.getOrElse {
            if (keyPassword != storePassword) {
                decryptJksPrivateKey(encryptedKeyInfoBytes = picked.encKey, keyPassword = storePassword, algHint = alg)
            } else {
                throw it
            }
        }
        return JksKeyEntry(alias = picked.alias, privateKey = key, certificates = picked.certs)
    }

    private fun verifyIntegrity(bytes: ByteArray, storePassword: String) {
        require(bytes.size > 20) { "Truncated JKS file" }
        val dataLen = bytes.size - 20
        val md = MessageDigest.getInstance("SHA-1").apply {
            update(passwordToUtf16Be(storePassword))
            update(WHITENING)
            update(bytes, 0, dataLen)
        }
        require(MessageDigest.isEqual(md.digest(), bytes.copyOfRange(dataLen, bytes.size))) {
            "Incorrect JKS keystore password or corrupted file"
        }
    }

    private fun decryptJksPrivateKey(
        encryptedKeyInfoBytes: ByteArray,
        keyPassword: String,
        algHint: String,
    ): PrivateKey {
        val epki = BcEncryptedPrivateKeyInfo.getInstance(encryptedKeyInfoBytes)
        val oid = epki.encryptionAlgorithm.algorithm.id
        require(oid == SUN_KEY_PROTECTOR_OID) { "Unsupported JKS key encryption algorithm OID: $oid" }
        val prot = epki.encryptedData
        require(prot.size > 40) { "Invalid protected private key length" }
        val salt = prot.copyOfRange(0, 20)
        val encLen = prot.size - 40
        val enc = prot.copyOfRange(20, 20 + encLen)
        val check = prot.copyOfRange(20 + encLen, prot.size)
        val pass = passwordToUtf16Be(keyPassword)
        val md = MessageDigest.getInstance("SHA-1")
        var digest = salt
        val plain = ByteArray(encLen)
        var off = 0
        while (off < encLen) {
            md.reset()
            md.update(pass)
            md.update(digest)
            digest = md.digest()
            val chunk = minOf(20, encLen - off)
            for (i in 0 until chunk) {
                plain[off + i] = (enc[off + i].toInt() xor digest[i].toInt()).toByte()
            }
            off += chunk
        }
        md.reset()
        md.update(pass)
        md.update(plain)
        require(MessageDigest.isEqual(md.digest(), check)) { "Incorrect private key password" }
        val spec = PKCS8EncodedKeySpec(plain)
        for (alg in listOf(algHint, "RSA", "EC", "DSA").distinct()) {
            runCatching { return KeyFactory.getInstance(alg).generatePrivate(spec) }
        }
        error("Unable to decode PKCS#8 private key (algorithm: $algHint)")
    }

    private fun passwordToUtf16Be(pw: String): ByteArray = ByteArray(pw.length * 2).also { out ->
        for (i in pw.indices) {
            val c = pw[i].code
            out[i * 2] = ((c ushr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (c and 0xFF).toByte()
        }
    }

    private fun skipExact(dis: DataInputStream, count: Int) {
        var rem = count
        while (rem > 0) {
            val s = dis.skipBytes(rem)
            if (s <= 0) {
                if (dis.read() == -1) error("Unexpected EOF in JKS")
                rem--
            } else {
                rem -= s
            }
        }
    }
}
