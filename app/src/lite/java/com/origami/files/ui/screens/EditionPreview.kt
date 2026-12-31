package com.origami.files.ui.screens

import androidx.compose.runtime.Composable

internal fun MainViewModel.createApkAction(): ApkExtraAction? = null

@Composable
internal fun EditionPreview(preview: PreviewRequest, viewModel: MainViewModel) = Unit

internal fun editionLibraries(): Array<OssComp> = emptyArray()
