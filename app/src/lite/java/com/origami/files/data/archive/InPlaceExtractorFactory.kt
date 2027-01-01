package com.origami.files.data.archive

import android.content.Context

// Leave any existing Full recovery journals intact when switching editions.
internal fun createInPlaceExtractor(@Suppress("UNUSED_PARAMETER") context: Context): InPlaceEngine? = null
