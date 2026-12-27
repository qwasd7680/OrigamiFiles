package com.origami.files

import android.Manifest
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.origami.files.data.AppUpdateDownloadCoordinator
import com.origami.files.i18n.AppStrings
import com.origami.files.i18n.LocaleHelper
import com.origami.files.media.PipSpec
import com.origami.files.media.PlaybackBridge
import com.origami.files.media.PlaybackDisplayPolicy
import com.origami.files.ui.screens.MainViewModel
import com.origami.files.ui.screens.OrigamiApp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        private const val ACTION_PIP_TOGGLE = "com.origami.files.action.PIP_TOGGLE"
        private const val ACTION_PIP_PREV = "com.origami.files.action.PIP_PREV"
        private const val ACTION_PIP_NEXT = "com.origami.files.action.PIP_NEXT"
    }

    private val viewModel: MainViewModel by viewModels()
    private var requestedNotifPermissionThisSession = false
    private val legacyAccess = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onResumeCheckPermission()
    }
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_TOGGLE -> PlaybackBridge.dispatchToggle()
                ACTION_PIP_PREV -> PlaybackBridge.dispatchPrev()
                ACTION_PIP_NEXT -> PlaybackBridge.dispatchNext()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) =
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppStrings.updateContext(this)
        enableEdgeToEdge()
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter().apply {
                addAction(ACTION_PIP_TOGGLE)
                addAction(ACTION_PIP_PREV)
                addAction(ACTION_PIP_NEXT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        PlaybackBridge.bindPipRequester(::tryEnterPipMode)
        AppUpdateDownloadCoordinator.bindNotificationPermissionRequester(::requestNotificationPermissionOnce)
        lifecycleScope.launch {
            PlaybackBridge.pipSpec.collectLatest { spec ->
                runCatching { setPictureInPictureParams(buildPipParams(spec)) }
            }
        }
        handleUpdateNotificationIntent(intent)
        setContent {
            OrigamiApp(
                viewModel = viewModel,
                onRequestStoragePermission = ::requestAllFilesAccess,
                currentLanguage = LocaleHelper.getSavedLanguage(this),
                onSelectLanguage = { LocaleHelper.setLanguage(this, it) },
            )
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppStrings.updateContext(this)
    }

    override fun onStart() {
        super.onStart()
        AppUpdateDownloadCoordinator.setAppForeground(true)
    }

    override fun onStop() {
        AppUpdateDownloadCoordinator.setAppForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleUpdateNotificationIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        PlaybackBridge.setInPipMode(isInPictureInPictureMode)
        viewModel.onResumeCheckPermission()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PlaybackBridge.setInPipMode(isInPictureInPictureMode)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val shouldAutoEnter = Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            PlaybackBridge.pipSpec.value.let { it.enabled && it.autoEnterOnLeave }
        if (shouldAutoEnter) tryEnterPipMode()
    }

    override fun onDestroy() {
        PlaybackBridge.bindPipRequester(null)
        AppUpdateDownloadCoordinator.bindNotificationPermissionRequester(null)
        runCatching { unregisterReceiver(pipActionReceiver) }
        super.onDestroy()
    }

    private fun handleUpdateNotificationIntent(intent: Intent?) {
        when (intent?.action) {
            AppUpdateDownloadCoordinator.ACTION_OPEN_UPDATE_PAGE -> viewModel.openUpdatePage()
            AppUpdateDownloadCoordinator.ACTION_INSTALL_DOWNLOADED_UPDATE -> {
                val apkPath = intent.getStringExtra(AppUpdateDownloadCoordinator.EXTRA_APK_PATH).orEmpty()
                if (apkPath.isNotBlank()) viewModel.handleNotificationInstallUpdate(apkPath)
                else viewModel.openUpdatePage()
            }
        }
    }

    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || requestedNotifPermissionThisSession) return
        val status = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
        if (status == PackageManager.PERMISSION_GRANTED) return
        requestedNotifPermissionThisSession = true
        runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    private fun buildPipParams(spec: PipSpec): PictureInPictureParams {
        val actions = buildList {
            if (spec.hasPrev) {
                add(
                    pipAction(
                        iconRes = android.R.drawable.ic_media_previous,
                        titleRes = R.string.media_prev,
                        action = ACTION_PIP_PREV,
                        reqCode = 201,
                    ),
                )
            }
            add(
                pipAction(
                    iconRes = if (spec.isPlaying) {
                        android.R.drawable.ic_media_pause
                    } else {
                        android.R.drawable.ic_media_play
                    },
                    titleRes = if (spec.isPlaying) R.string.media_pause else R.string.media_play,
                    action = ACTION_PIP_TOGGLE,
                    reqCode = 202,
                ),
            )
            if (spec.hasNext) {
                add(
                    pipAction(
                        iconRes = android.R.drawable.ic_media_next,
                        titleRes = R.string.media_next,
                        action = ACTION_PIP_NEXT,
                        reqCode = 203,
                    ),
                )
            }
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(PlaybackDisplayPolicy.clampPipRational(spec.aspectWidth, spec.aspectHeight))
            .setActions(actions)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(spec.enabled && spec.autoEnterOnLeave)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun tryEnterPipMode(): Boolean =
        PlaybackBridge.pipSpec.value.enabled && runCatching {
            enterPictureInPictureMode(buildPipParams(PlaybackBridge.pipSpec.value))
        }.getOrDefault(false)

    private fun pipAction(iconRes: Int, titleRes: Int, action: String, reqCode: Int): RemoteAction {
        val title = getString(titleRes)
        val pi = PendingIntent.getBroadcast(
            this,
            reqCode,
            Intent(action).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteAction(Icon.createWithResource(this, iconRes), title, title, pi)
    }

    private fun requestAllFilesAccess() {
        if (viewModel.storageRepository.hasAllFilesAccess()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacyAccess.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ),
            )
        } else {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = "package:$packageName".toUri()
                    },
                )
            }.onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    .onFailure { viewModel.showBanner(getString(R.string.storage_settings_unavailable)) }
            }
        }
    }
}
