package dev.hatchzip.app.engine

import androidx.annotation.Keep

/**
 * JNI names and signatures must match crates/android/src/jni_api.rs in the
 * revision pinned by gradle/hatchzip.gradle.kts. The bridge owns detached FDs.
 */
@Keep
internal object Native {
    init {
        System.loadLibrary("hatchzip_android")
    }

    @JvmStatic external fun init(stateDir: String): String?
    @JvmStatic external fun open(fd: Int, uri: String, name: String, primary: Boolean): String?
    @JvmStatic external fun openSet(parts: String, treeUri: String, primary: Boolean): String?
    @JvmStatic external fun plan(handle: Long, output: String, password: String, otherVolume: Boolean): String?
    @JvmStatic external fun start(handle: Long, output: String, password: String, tree: String, otherVolume: Boolean): String?
    @JvmStatic external fun progress(run: String): String?
    @JvmStatic external fun cancel(run: String): String?
    @JvmStatic external fun finish(run: String): String?
    @JvmStatic external fun listRuns(): String?
    @JvmStatic external fun restoreWith(run: String, password: String): String?
    @JvmStatic external fun release(handle: Long): String?
}
