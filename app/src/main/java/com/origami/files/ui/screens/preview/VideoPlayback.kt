package com.origami.files.ui.screens.preview

import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.SynchronousMediaCodecAdapter
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import com.origami.files.R
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.PlaybackByteCapture
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteMediaDataSource
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.VideoLibrary
import com.origami.files.data.subtitleLanguage
import com.origami.files.i18n.AppStrings
import java.io.File
import java.util.Locale

private val CodecLabels = mapOf(
    "audio/ac3" to "Dolby Digital · AC-3",
    "audio/eac3" to "Dolby Digital Plus · E-AC-3",
    "audio/eac3-joc" to "Dolby Atmos · E-AC-3 JOC",
    "audio/true-hd" to "Dolby TrueHD",
    "audio/ac4" to "Dolby AC-4",
    "video/dolby-vision" to "Dolby Vision",
    "video/hevc" to "HEVC",
    "video/avc" to "H.264",
    "video/av01" to "AV1",
    "audio/vnd.dts" to "DTS",
    "audio/vnd.dts.hd" to "DTS-HD",
    "audio/alac" to "ALAC",
    "audio/flac" to "FLAC",
    "audio/opus" to "Opus",
    "audio/vorbis" to "Vorbis",
    "audio/raw" to "PCM",
    "audio/mlp" to "MLP",
    "audio/3gpp" to "AMR-NB",
    "audio/amr-wb" to "AMR-WB",
    "audio/alaw" to "PCM A-law",
    "audio/mlaw" to "PCM μ-law",
    "audio/mp4a-latm" to "AAC",
    "audio/mpeg" to "MP3",
    "application/x-subrip" to "SRT",
    "text/x-ssa" to "SSA / ASS",
    "text/vtt" to "WebVTT",
    "application/pgs" to "PGS",
    "application/ttml+xml" to "TTML",
)

@OptIn(UnstableApi::class)
internal fun newMediaPlayer(context: Context, preferExtensionDecoders: Boolean = false): ExoPlayer {
    val renderers = object : DefaultRenderersFactory(context) {
        override fun buildAudioRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            audioSink: AudioSink,
            eventHandler: Handler,
            eventListener: AudioRendererEventListener,
            out: ArrayList<Renderer>,
        ) {
            // Prefer FFmpeg for audio (avoids c2.android.flac.decoder issues); keep video on hardware MediaCodec.
            super.buildAudioRenderers(
                context,
                EXTENSION_RENDERER_MODE_PREFER,
                mediaCodecSelector,
                enableDecoderFallback,
                audioSink,
                eventHandler,
                eventListener,
                out,
            )
            // Avoid Media3 1.11.1 AsynchronousMediaCodecAdapter.useBuffer race under backpressure.
            val syncFactory = SynchronousMediaCodecAdapter.Factory()
            for (i in out.indices) {
                if (out[i] is MediaCodecAudioRenderer) {
                    out[i] = MediaCodecAudioRenderer(
                        context,
                        syncFactory,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        audioSink,
                    )
                }
            }
        }
    }.setEnableDecoderFallback(true).setExtensionRendererMode(
        if (preferExtensionDecoders) {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        } else {
            DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
        },
    )
    val loadControl = DefaultLoadControl.Builder().apply {
        if (preferExtensionDecoders) {
            setBufferDurationsMs(30_000, 180_000, 250, 400)
            setBackBuffer(180_000, false)
        } else {
            setBufferDurationsMs(20_000, 60_000, 1_200, 2_000)
        }
        setPrioritizeTimeOverSizeThresholds(true)
    }.build()
    val audioAttrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(if (preferExtensionDecoders) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context, renderers)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttrs, true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
}

private fun FileItem.mediaUri(): Uri = if (!isRemoteSmb) {
    Uri.fromFile(File(path))
} else {
    Uri.Builder()
        .scheme((remoteProtocol ?: RemoteProtocol.SMB).uriScheme)
        .authority(smbConnectionId)
        .path("/" + smbRelativePath.orEmpty().trimStart('/'))
        .build()
}

@OptIn(UnstableApi::class)
internal fun mediaSource(
    context: Context,
    item: FileItem,
    remoteFiles: RemoteFiles,
    library: VideoLibrary? = null,
    prebufferCache: PrebufferHeadCache? = null,
    chunkCache: ChunkBlockCache? = null,
    capture: PlaybackByteCapture? = null,
): MediaSource {
    val sidecars = library?.subtitlesFor(item).orEmpty().associateBy { it.mediaUri() }
    val configs = sidecars.map { (uri, file) ->
        val mime = when (file.extension) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ssa", "ass" -> MimeTypes.TEXT_SSA
            "ttml" -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val selectionFlags = if (file.name.substringBeforeLast('.') == item.name.substringBeforeLast('.')) {
            C.SELECTION_FLAG_DEFAULT
        } else {
            0
        }
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLabel(AppStrings.get(R.string.video_ext_sub_label, file.name))
            .setLanguage(subtitleLanguage(file.name))
            .setSelectionFlags(selectionFlags)
            .build()
    }
    val media = MediaItem.Builder()
        .setMediaId(item.path)
        .setUri(item.mediaUri())
        .setSubtitleConfigurations(configs)
        .build()
    val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
    val factory = if (item.isRemoteSmb) {
        val remote = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
        val resolvedChunkCache = chunkCache ?: ChunkBlockCache(maxChunks = if (library == null) 48 else 12)
        DefaultMediaSourceFactory(
            RemoteMediaDataSource.Factory(
                repository = remote,
                item = item,
                sidecars = sidecars,
                chunkCache = resolvedChunkCache,
                prebufferCache = prebufferCache,
                capture = capture,
            ),
            extractors,
        )
    } else {
        DefaultMediaSourceFactory(context, extractors)
    }
    return factory.createMediaSource(media)
}

internal data class TrackChoice(
    val group: Tracks.Group,
    val index: Int,
    val name: String,
    val description: String,
    val selected: Boolean,
    val supported: Boolean,
)

internal fun codecLabel(mime: String?, codecs: String? = null): String = when {
    mime == "application/x-media3-cues" -> codecs?.let { codecLabel(it) }.orEmpty()
    mime != null && mime in CodecLabels -> CodecLabels.getValue(mime)
    codecs?.contains('/') == true -> codecLabel(codecs)
    else -> codecs?.substringBefore('.')?.uppercase() ?: mime?.substringAfter('/')?.uppercase().orEmpty()
}

private fun languageName(language: String?): String? = when (language?.lowercase()) {
    null, "", "und" -> null
    "chi", "zho", "zh" -> AppStrings.get(R.string.lang_zh)
    "eng", "en" -> AppStrings.get(R.string.lang_en)
    "jpn", "ja" -> AppStrings.get(R.string.lang_ja)
    "kor", "ko" -> AppStrings.get(R.string.lang_ko)
    "yue" -> AppStrings.get(R.string.lang_yue)
    else -> Locale.forLanguageTag(language).getDisplayName(AppStrings.activeLocale()).ifBlank { language }
}

internal fun Tracks.choices(type: Int): List<TrackChoice> = buildList {
    for (group in groups) {
        if (group.type == type) {
            for (i in 0 until group.length) {
                val f = group.getTrackFormat(i)
                val lang = languageName(f.language)
                val label = f.label?.takeIf { it.isNotBlank() && it != lang }
                val name = listOfNotNull(lang, label).joinToString(" · ").ifEmpty {
                    AppStrings.get(
                        if (type == C.TRACK_TYPE_AUDIO) R.string.video_track_audio_n else R.string.video_track_sub_n,
                        size + 1,
                    )
                }
                val desc = buildList {
                    codecLabel(f.sampleMimeType, f.codecs).takeIf { it.isNotBlank() }?.let(::add)
                    when (f.channelCount) {
                        1 -> add(AppStrings.get(R.string.audio_ch_mono))
                        2 -> add(AppStrings.get(R.string.audio_ch_stereo))
                        in 3..Int.MAX_VALUE -> add(AppStrings.get(R.string.audio_ch_n, f.channelCount))
                    }
                    if (f.sampleRate > 0) add("${f.sampleRate / 1000f} kHz")
                    if (f.selectionFlags and C.SELECTION_FLAG_FORCED != 0) {
                        add(AppStrings.get(R.string.video_track_forced))
                    }
                    if (!group.isTrackSupported(i)) add(AppStrings.get(R.string.video_track_unsupported))
                }.joinToString(" · ")
                add(
                    TrackChoice(
                        group = group,
                        index = i,
                        name = name,
                        description = desc,
                        selected = group.isTrackSelected(i),
                        supported = group.isTrackSupported(i),
                    ),
                )
            }
        }
    }
}

internal fun Player.selectTrack(type: Int, choice: TrackChoice?, disabled: Boolean = false) {
    trackSelectionParameters = trackSelectionParameters.buildUpon()
        .clearOverridesOfType(type)
        .setTrackTypeDisabled(type, disabled)
        .apply {
            if (choice != null) {
                setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
            }
        }
        .build()
}

@OptIn(UnstableApi::class)
internal fun Format.videoDescription(): String = listOfNotNull(
    if (width > 0 && height > 0) "${width}×$height" else null,
    codecLabel(sampleMimeType, codecs).takeIf { it.isNotBlank() },
    when (colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR PQ"
        C.COLOR_TRANSFER_HLG -> "HDR HLG"
        else -> null
    },
).joinToString(" · ")
