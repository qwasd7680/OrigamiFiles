import java.net.URI
import java.security.MessageDigest
import org.gradle.api.file.ArchiveOperations
import org.gradle.api.file.FileSystemOperations
import org.gradle.process.ExecOperations

// Build only HatchZip's MIT-licensed Android bridge and core. Its optional UnRAR
// backend is deliberately off. RAR is read through unrar5j in the Kotlin layer.
abstract class BuildHatchZip : DefaultTask() {
    @get:Inject abstract val exec: ExecOperations
    @get:Inject abstract val fs: FileSystemOperations
    @get:Inject abstract val archives: ArchiveOperations
    @get:Internal abstract val ndk: DirectoryProperty
    @get:Internal abstract val cache: DirectoryProperty
    @get:Internal abstract val offline: Property<Boolean>
    @get:OutputDirectory abstract val output: DirectoryProperty

    private val revision = "b65cdd0eb7158d1df283706685deeb9839f897e0"
    private val rust = "1.95.0"
    private val targets = mapOf(
        "arm64-v8a" to "aarch64-linux-android",
        "x86_64" to "x86_64-linux-android",
        "armeabi-v7a" to "armv7-linux-androideabi",
        "x86" to "i686-linux-android",
    )

    private fun fetch(url: String, name: String, digest: String): File {
        val file = cache.file(name).get().asFile
        fun matches(f: File): Boolean = f.isFile &&
            MessageDigest.getInstance("SHA-256").digest(f.readBytes()).joinToString("") { "%02x".format(it) } == digest
        if (!matches(file)) {
            check(!offline.get()) { "$name is not cached. Build online once to provision HatchZip." }
            val tmp = File.createTempFile("download-", ".part", file.parentFile)
            try {
                logger.lifecycle("Downloading $name")
                URI.create(url).toURL().openConnection().apply {
                    connectTimeout = 30_000
                    readTimeout = 120_000
                }.getInputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                check(matches(tmp)) { "Checksum mismatch for $name" }
                tmp.copyTo(file, overwrite = true)
            } finally {
                tmp.delete()
            }
        }
        return file
    }

    // Android's ARM native bridge can return a spurious true for the Rust
    // boolean ExceptionCheck, causing jni-rs to panic even on a string read.
    // Inspect the throwable instead. Release the temporary local reference
    // without clearing any pending exception. Never modify Cargo's registry.
    private fun prepareAndroidJni(src: File) {
        val version = "0.22.5"
        val digest = "4248e6ad2d64f22d2571c2797765524dd5b54edb4fa77179bdee2130d85baf34"
        val crate = fetch(
            "https://static.crates.io/crates/jni/jni-$version.crate", "jni-$version.tar.gz", digest,
        )
        val dir = src.parentFile.resolve("jni-android")
        fs.sync {
            from(archives.tarTree(crate)) {
                eachFile { path = path.substringAfter('/') }
                includeEmptyDirs = false
            }
            into(dir)
        }
        fun File.substitute(before: String, after: String) {
            val text = readText().replace("\r\n", "\n")
            check(before in text) { "Unexpected JNI dependency in $name" }
            writeText(text.replace(before, after))
        }
        dir.resolve("src/env.rs").substitute(
            "unsafe { ex_safe_jni_call_no_post_check_ex!(self, v1_2, ExceptionCheck) }",
            """unsafe {
                |            let throwable = ex_safe_jni_call_no_post_check_ex!(self, v1_1, ExceptionOccurred);
                |            if throwable.is_null() {
                |                false
                |            } else {
                |                ex_safe_jni_call_no_post_check_ex!(self, v1_1, DeleteLocalRef, throwable);
                |                true
                |            }
                |        }""".trimMargin(),
        )
        src.resolve("Cargo.toml").substitute(
            "[patch.crates-io]", "[patch.crates-io]\njni = { path = \"../jni-android\" }",
        )
        // Change only the source of the verified crate. Keep --locked for all dependencies.
        val entry = "name = \"jni\"\nversion = \"$version\"\n"
        src.resolve("Cargo.lock").substitute(
            entry + "source = \"registry+https://github.com/rust-lang/crates.io-index\"\nchecksum = \"$digest\"\n",
            entry,
        )
    }

    @TaskAction
    fun build() {
        val root = cache.get().asFile.apply { mkdirs() }
        val host = when {
            System.getProperty("os.name").startsWith("Windows") -> "windows-x86_64"
            System.getProperty("os.name").startsWith("Mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val windows = host.startsWith("windows")
        val bin = ndk.get().asFile.resolve("toolchains/llvm/prebuilt/$host/bin")
        check(bin.isDirectory) { "Android NDK not found at $bin" }
        val archive = fetch(
            "https://codeload.github.com/xevrion/hatchzip/zip/$revision", "hatchzip-$revision.zip",
            "e97a96c3bcf699681a9c3d4b5907c5004dfa499107afced8296a89508398da5e",
        )
        val src = root.resolve("src")
        // Syncing on every Gradle clean touches every Rust input and needlessly
        // invalidates Cargo's incremental build for all four targets.
        val extracted = src.resolve(".revision")
        val prepared = "$revision-android-jni-1"
        if (!extracted.isFile || extracted.readText() != prepared || !root.resolve("jni-android/src/env.rs").isFile) {
            fs.sync {
                from(archives.zipTree(archive)) {
                    include("*/Cargo.*", "*/.cargo/**", "*/crates/**", "*/vendor/**", "*/LICENSE-MIT")
                    eachFile { path = path.substringAfter('/') }
                    includeEmptyDirs = false
                }
                into(src)
            }
            prepareAndroidJni(src)
            extracted.writeText(prepared)
        }

        // A private minimal toolchain keeps rustup away from the developer's
        // profile, default toolchain and PATH. A clean APK build needs only the
        // usual host linker, JDK and Android SDK. Unit tests never run this task.
        val cargoHome = root.resolve("cargo")
        val rustupHome = root.resolve("rustup")
        val cargo = cargoHome.resolve(if (windows) "bin/cargo.exe" else "bin/cargo")
        val baseEnv = mapOf(
            "CARGO_HOME" to cargoHome.path,
            "RUSTUP_HOME" to rustupHome.path,
            "RUSTUP_TOOLCHAIN" to rust,
        )
        val installed = root.resolve("ready-$rust")
        if (!cargo.isFile || !installed.isFile || installed.readText() != targets.values.joinToString(",")) {
            check(!offline.get()) { "Build online once to install the local Rust toolchain." }
            val (triple, sha) = when {
                windows -> "x86_64-pc-windows-msvc" to "0dc87b5146cae6cc2f7dd73ba0c44d5937cdbb50b3937d6a5bb3b9a8f303876b"
                host.startsWith("linux") -> "x86_64-unknown-linux-gnu" to "dd881cd289f588cae10e098b675fe77e2dc66cba7246a2ef2381f33a0f363c13"
                System.getProperty("os.arch") == "aarch64" -> "aarch64-apple-darwin" to "217d1f3386b158fa54c14e234bf59b060abfb955d511e2603e94ace0467796f8"
                else -> "x86_64-apple-darwin" to "f97e49b1b02ec47930267463c8f1167971e1cef8b664ef98eabb891cdd420d40"
            }
            val name = if (windows) "rustup-init.exe" else "rustup-init"
            val installer = fetch("https://static.rust-lang.org/rustup/archive/1.29.4/$triple/$name", name, sha)
            if (!windows) check(installer.setExecutable(true))
            exec.exec {
                workingDir(root)
                environment(baseEnv)
                commandLine(installer.path, "-y", "--no-modify-path", "--profile", "minimal",
                    "--default-toolchain", rust, "--target", targets.values.joinToString(","))
            }
            installed.writeText(targets.values.joinToString(","))
        }

        val targetDir = root.resolve("target")
        val env = baseEnv.toMutableMap()
        env["CARGO_TARGET_DIR"] = targetDir.path
        env["PATH"] = bin.path + File.pathSeparator + System.getenv("PATH")
        for (target in targets.values) {
            val key = target.replace('-', '_')
            val clang = target.replace("armv7-", "armv7a-") + "28-clang" + if (windows) ".cmd" else ""
            env["CC_$key"] = clang
            env["AR_$key"] = "llvm-ar"
            env["CARGO_TARGET_${key.uppercase()}_LINKER"] = clang
            env["CARGO_TARGET_${key.uppercase()}_RUSTFLAGS"] = "-C link-arg=-Wl,-z,max-page-size=16384"
        }
        exec.exec {
            workingDir(src)
            environment(env)
            commandLine(cargo.path, "build", "--release", "--locked", "-p", "hatchzip-android", "-j", "2")
            targets.values.forEach { args("--target", it) }
            if (offline.get()) args("--offline")
        }
        for ((abi, target) in targets) {
            val lib = "libhatchzip_android.so"
            targetDir.resolve("$target/release/$lib").copyTo(output.file("$abi/$lib").get().asFile, overwrite = true)
        }
    }
}

@Suppress("UNCHECKED_CAST")
val hatchZipTask = tasks.register<BuildHatchZip>("buildHatchZip") {
    ndk.set(project.extra["hatchZipNdk"] as Provider<Directory>)
    output.set(project.extra["hatchZipOutput"] as Provider<Directory>)
    cache.set(rootProject.layout.projectDirectory.dir(".gradle/hatchzip"))
    offline.set(gradle.startParameter.isOffline)
    inputs.file(rootProject.file("gradle/hatchzip.gradle.kts"))
    inputs.file(ndk.file("source.properties"))
}

tasks.matching { it.name.startsWith("mergeFull") && it.name.endsWith("JniLibFolders") }
    .configureEach { dependsOn(hatchZipTask) }
