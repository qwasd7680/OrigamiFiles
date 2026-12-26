package com.origami.files.ui.screens.preview

import com.origami.files.R
import com.origami.files.i18n.AppStrings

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
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileItem
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteMediaDataSource
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.VideoLibrary
import com.origami.files.data.subtitleLanguage
import java.io.File
import java.util.Locale

@OptIn(UnstableApi::class)
internal fun newMediaPlayer(
    context: Context,
    preferExtensionDecoders: Boolean = false,
): ExoPlayer {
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
            // Prefer FFmpeg extension renderer for audio (avoids c2.android.flac.decoder bugs on
            // multi-channel/24-bit BluRay FLAC) while keeping video strictly on hardware MediaCodec.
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
            // Work around Media3 1.11.1 AsynchronousMediaCodecAdapter.useBuffer race that throws
            // IllegalArgumentException in DefaultAudioSink.handleBuffer under backpressure.
            val syncAdapterFactory = SynchronousMediaCodecAdapter.Factory()
            for (i in out.indices) {
                if (out[i] is MediaCodecAudioRenderer) {
                    out[i] = MediaCodecAudioRenderer(
                        context,
                        syncAdapterFactory,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        audioSink,
                    )
                }
            }
        }
    }
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(
            if (preferExtensionDecoders) {
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            } else {
                DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
            },
        )
    val loadControl = if (preferExtensionDecoders) {
        // Audio playback: keep a 3-minute back-buffer + 3-minute forward buffer and ultra-low
        // resume thresholds so clicking any lyric line (forward or backward) seeks instantaneously
        // from RAM with zero SMB rebuffering.
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 180_000,
                /* bufferForPlaybackMs = */ 250,
                /* bufferForPlaybackAfterRebufferMs = */ 400,
            )
            .setBackBuffer(
                /* backBufferDurationMs = */ 180_000,
                /* retainBackBufferFromKeyframe = */ false,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    } else {
        DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 20_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_000,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
    }
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(if (preferExtensionDecoders) C.AUDIO_CONTENT_TYPE_MUSIC else C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context, renderers)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()
}

private fun FileItem.mediaUri(): Uri = if (!isRemoteSmb) Uri.fromFile(File(path)) else {
    Uri.Builder().scheme((remoteProtocol ?: RemoteProtocol.SMB).uriScheme)
        .authority(smbConnectionId).path("/" + smbRelativePath.orEmpty().trimStart('/')).build()
}

@OptIn(UnstableApi::class)
internal fun mediaSource(
    context: Context,
    item: FileItem,
    remoteFiles: RemoteFiles,
    library: VideoLibrary? = null,
    prebufferCache: PrebufferHeadCache? = null,
    chunkCache: ChunkBlockCache? = null,
    capture: com.origami.files.data.PlaybackByteCapture? = null,
): MediaSource {
    val sidecars = library?.subtitlesFor(item).orEmpty().associateBy { it.mediaUri() }
    val configs = sidecars.map { (uri, file) ->
        val mime = when (file.extension) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ssa", "ass" -> MimeTypes.TEXT_SSA
            "ttml" -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLabel(AppStrings.get(R.string.video_ext_sub_label, file.name))
            .setLanguage(subtitleLanguage(file.name))
            .setSelectionFlags(if (file.name.substringBeforeLast('.') == item.name.substringBeforeLast('.'))
                C.SELECTION_FLAG_DEFAULT else 0)
            .build()
    }
    val media = MediaItem.Builder().setMediaId(item.path).setUri(item.mediaUri())
        .setSubtitleConfigurations(configs).build()
    val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
    val factory = if (item.isRemoteSmb) {
        val remote = remoteFiles[item.remoteProtocol ?: RemoteProtocol.SMB]
        val resolvedChunkCache = chunkCache ?: ChunkBlockCache(maxChunks = if (library == null) 48 else 12)
        DefaultMediaSourceFactory(
            RemoteMediaDataSource.Factory(
                remote,
                item,
                sidecars,
                chunkCache = resolvedChunkCache,
                prebufferCache = prebufferCache,
                capture = capture,
            ),
            extractors,
        )
    } else DefaultMediaSourceFactory(context, extractors)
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

internal fun codecLabel(mime: String?, codecs: String? = null): String = when (mime) {
    // Media3 normalizes parsed subtitle tracks to cues and preserves the original MIME in codecs.
    "application/x-media3-cues" -> codecs?.let { codecLabel(it) }.orEmpty()
    "audio/ac3" -> "Dolby Digital · AC-3"
    "audio/eac3" -> "Dolby Digital Plus · E-AC-3"
    "audio/eac3-joc" -> "Dolby Atmos · E-AC-3 JOC"
    "audio/true-hd" -> "Dolby TrueHD"
    "audio/ac4" -> "Dolby AC-4"
    "video/dolby-vision" -> "Dolby Vision"
    "video/hevc" -> "HEVC"
    "video/avc" -> "H.264"
    "video/av01" -> "AV1"
    "audio/vnd.dts" -> "DTS"
    "audio/vnd.dts.hd" -> "DTS-HD"
    "audio/alac" -> "ALAC"
    "audio/flac" -> "FLAC"
    "audio/opus" -> "Opus"
    "audio/vorbis" -> "Vorbis"
    "audio/raw" -> "PCM"
    "audio/mlp" -> "MLP"
    "audio/3gpp" -> "AMR-NB"
    "audio/amr-wb" -> "AMR-WB"
    "audio/alaw" -> "PCM A-law"
    "audio/mlaw" -> "PCM μ-law"
    "audio/mp4a-latm" -> "AAC"
    "audio/mpeg" -> "MP3"
    "application/x-subrip" -> "SRT"
    "text/x-ssa" -> "SSA / ASS"
    "text/vtt" -> "WebVTT"
    "application/pgs" -> "PGS"
    "application/ttml+xml" -> "TTML"
    else -> if (codecs?.contains('/') == true) codecLabel(codecs)
        else codecs?.substringBefore('.')?.uppercase() ?: mime?.substringAfter('/')?.uppercase().orEmpty()
}

private fun languageName(language: String?): String? {
    if (language.isNullOrBlank() || language == "und") return null
    return when (language.lowercase()) {
        "chi", "zho", "zh" -> AppStrings.get(R.string.lang_zh)
        "eng", "en" -> AppStrings.get(R.string.lang_en)
        "jpn", "ja" -> AppStrings.get(R.string.lang_ja)
        "kor", "ko" -> AppStrings.get(R.string.lang_ko)
        "yue" -> AppStrings.get(R.string.lang_yue)
        else -> Locale.forLanguageTag(language).getDisplayName(AppStrings.activeLocale()).ifBlank { language }
    }
}

internal fun Tracks.choices(type: Int): List<TrackChoice> = buildList {
    for (group in groups) {
        if (group.type != type) continue
        for (i in 0 until group.length) {
            val format = group.getTrackFormat(i)
            val language = languageName(format.language)
            val label = format.label?.takeIf { it.isNotBlank() && it != language }
            val name = listOfNotNull(language, label).joinToString(" · ").ifEmpty {
                AppStrings.get(if (type == C.TRACK_TYPE_AUDIO) R.string.video_track_audio_n else R.string.video_track_sub_n, size + 1)
            }
            val description = buildList {
                codecLabel(format.sampleMimeType, format.codecs).takeIf { it.isNotBlank() }?.let { add(it) }
                when (format.channelCount) {
                    1 -> add(AppStrings.get(R.string.audio_ch_mono))
                    2 -> add(AppStrings.get(R.string.audio_ch_stereo))
                    in 3..Int.MAX_VALUE -> add(AppStrings.get(R.string.audio_ch_n, format.channelCount))
                }
                if (format.sampleRate > 0) add("${format.sampleRate / 1000f} kHz")
                if (format.selectionFlags and C.SELECTION_FLAG_FORCED != 0) add(AppStrings.get(R.string.video_track_forced))
                if (!group.isTrackSupported(i)) add(AppStrings.get(R.string.video_track_unsupported))
            }.joinToString(" · ")
            add(TrackChoice(group, i, name, description, group.isTrackSelected(i), group.isTrackSupported(i)))
        }
    }
}

internal fun Player.selectTrack(type: Int, choice: TrackChoice?, disabled: Boolean = false) {
    val builder = trackSelectionParameters.buildUpon().clearOverridesOfType(type)
        .setTrackTypeDisabled(type, disabled)
    if (choice != null) {
        builder.setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
    }
    trackSelectionParameters = builder.build()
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
