package com.origami.files.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.core.content.edit
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

enum class AppLanguage(val tag: String, val nativeName: String?) {
    SYSTEM("", null),
    ZH_CN("zh-CN", "简体中文"),
    EN("en", "English"),
    JA("ja", "日本語");

    companion object {
        fun fromTag(tag: String?): AppLanguage {
            val normalized = tag?.trim().orEmpty()
            if (normalized.isEmpty()) return SYSTEM
            return when {
                normalized.startsWith("zh", ignoreCase = true) -> ZH_CN
                normalized.startsWith("ja", ignoreCase = true) -> JA
                normalized.startsWith("en", ignoreCase = true) -> EN
                else -> SYSTEM
            }
        }
    }
}

object AppStrings {
    private val contextRef = AtomicReference<Context?>(null)

    /**
     * Optional resolver for pure JVM unit tests where Android Resources are unavailable.
     */
    @Volatile
    internal var testResolver: ((resId: Int, formatArgs: Array<out Any>) -> String)? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        val config = Configuration(context.resources.configuration)
        contextRef.set(appCtx.createConfigurationContext(config))
    }

    fun updateContext(context: Context) {
        val appCtx = context.applicationContext ?: context
        val config = Configuration(context.resources.configuration)
        contextRef.set(appCtx.createConfigurationContext(config))
    }

    fun get(@StringRes resId: Int, vararg formatArgs: Any): String {
        testResolver?.let { resolver ->
            return resolver(resId, formatArgs)
        }
        val ctx = contextRef.get() ?: return ""
        return runCatching {
            if (formatArgs.isEmpty()) {
                ctx.getString(resId)
            } else {
                ctx.getString(resId, *formatArgs)
            }
        }.getOrDefault("")
    }

    fun activeLocale(): Locale {
        val ctx = contextRef.get()
        if (ctx != null) {
            val locales = ctx.resources.configuration.locales
            if (!locales.isEmpty) return locales[0]
        }
        return Locale.getDefault()
    }
}

object LocaleHelper {
    private const val PREFS_NAME = "origami_locale"
    private const val KEY_LANGUAGE_TAG = "language_tag"

    fun getSavedLanguage(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            val appLocales = localeManager?.applicationLocales
            if (appLocales != null && !appLocales.isEmpty) {
                return AppLanguage.fromTag(appLocales[0].toLanguageTag())
            }
            return AppLanguage.SYSTEM
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE_TAG, ""))
    }

    fun setLanguage(activity: Activity, language: AppLanguage) {
        val current = getSavedLanguage(activity)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = activity.getSystemService(LocaleManager::class.java)
            val locales = if (language == AppLanguage.SYSTEM) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(language.tag)
            }
            localeManager?.applicationLocales = locales
            // Keep mirror updated for any early reads / consistency.
            activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                putString(KEY_LANGUAGE_TAG, language.tag)
            }
            AppStrings.updateContext(wrapContext(activity.applicationContext, language))
            return
        }
        if (current == language) return
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putString(KEY_LANGUAGE_TAG, language.tag)
        }
        val wrapped = wrapContext(activity.applicationContext, language)
        AppStrings.updateContext(wrapped)
        activity.recreate()
    }

    fun wrapContext(base: Context, overrideLanguage: AppLanguage? = null): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && overrideLanguage == null) {
            // Android 13+ manages per-app locale natively on Context.
            return base
        }
        val language = overrideLanguage ?: readStoredLanguageLegacy(base)
        if (language == AppLanguage.SYSTEM) {
            val systemLocales = android.content.res.Resources.getSystem().configuration.locales
            if (systemLocales.isEmpty) return base
            Locale.setDefault(systemLocales[0])
            val config = Configuration(base.resources.configuration)
            config.setLocales(systemLocales)
            return base.createConfigurationContext(config)
        }
        val locale = Locale.forLanguageTag(language.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLocales(LocaleList(locale))
        return base.createConfigurationContext(config)
    }

    private fun readStoredLanguageLegacy(context: Context): AppLanguage {
        return runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE_TAG, ""))
        }.getOrDefault(AppLanguage.SYSTEM)
    }
}
