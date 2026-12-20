package com.origami.files

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.origami.files.ui.screens.MainViewModel
import com.origami.files.ui.screens.OrigamiApp

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val legacyAccess = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onResumeCheckPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OrigamiApp(
                viewModel = viewModel,
                onRequestStoragePermission = ::requestAllFilesAccess,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeCheckPermission()
    }

    private fun requestAllFilesAccess() {
        if (viewModel.storageRepository.hasAllFilesAccess()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacyAccess.launch(arrayOf(
                android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ))
        } else {
            runCatching {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }.onFailure {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }
}
