@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.origami.files.media

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.origami.files.R
import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.AppPreferences
import com.origami.files.data.AudioLibrary
import com.origami.files.data.AudioMetadataLoader
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.FileFormatters
import com.origami.files.data.FileItem
import com.origami.files.data.OnlineLyricCandidate
import com.origami.files.data.OnlineLyricsMatcher
import com.origami.files.data.ParsedLyrics
import com.origami.files.data.PipelinedChunkStream
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PrebufferHeadCache
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.ResolvedAudioMetadata
import com.origami.files.data.SmbPathUtils
import com.origami.files.i18n.AppStrings
import com.origami.files.media.alignment.MAX_REMOTE_AUDIO_BYTES
import com.origami.files.media.alignment.OnDeviceAlignment
import com.origami.files.media.alignment.RemoteAlignmentAudio
import com.origami.files.ui.screens.preview.codecLabel
import com.origami.files.ui.screens.preview.mediaSource
import com.origami.files.ui.screens.preview.newMediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

enum class AudioLoopMode(@StringRes val labelRes: Int) {
    LIST(R.string.repeat_list),
    SINGLE(R.string.repeat_single),
    SHUFFLE(R.string.repeat_shuffle);

    val label: String get() = AppStrings.get(labelRes)
}

@Immutable
data class OnlineLyricsSearchState(
    val isLoading: Boolean = false,
    val query: String = "",
    val candidates: List<OnlineLyricCandidate> = emptyList(),
    val searchedOnce: Boolean = false,
)

@Immutable
data class AudioPlayerState(
    val library: AudioLibrary? = null,
    val tracks: List<FileItem> = emptyList(),
    val trackIndex: Int = 0,
    val currentTrack: FileItem? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val loopMode: AudioLoopMode = AudioLoopMode.LIST,
    val audioFormatSummary: String? = null,
    val decoderLabel: String? = null,
    val resolvedMeta: ResolvedAudioMetadata = ResolvedAudioMetadata(
        title = "",
        artist = null,
        album = null,
        artworkBitmap = null,
        ambientColorArgb = null,
        artworkSourceLabel = null,
        lyrics = ParsedLyrics(emptyList(), isSynced = false),
    ),
    val playerMetaTitle: String? = null,
    val playerMetaArtist: String? = null,
    val playerMetaAlbum: String? = null,
    val resumeBannerMs: Long? = null,
    val errorMessage: String? = null,
    val keepAliveOnClose: Boolean = false,
    val hasOnlineLyricOverride: Boolean = false,
    val timelineEpoch: Long = 0L,
) {
    val hasActiveTrack: Boolean get() = currentTrack != null

    val displayTitle: String
        get() {
            val track = currentTrack ?: return ""
            val fallback = track.name.substringBeforeLast('.').ifBlank { track.name }
            return resolvedMeta.title.takeIf { it.isNotBlank() && it != fallback }
                ?: playerMetaTitle?.takeIf { it.isNotBlank() }
                ?: resolvedMeta.title.ifBlank { fallback }
        }

    val displayArtist: String?
        get() = resolvedMeta.artist ?: playerMetaArtist

    val displayAlbum: String?
        get() = resolvedMeta.album ?: playerMetaAlbum

    val displaySubtitle: String
        get() {
            val track = currentTrack ?: return ""
            return listOfNotNull(displayArtist, displayAlbum).joinToString(" · ").ifBlank {
                buildString {
                    if (track.isRemoteSmb) {
                        append(AppStrings.get(R.string.audio_remote_stream_prefix, (track.remoteProtocol ?: RemoteProtocol.SMB).label))
                    }
                    if (track.sizeBytes > 0L) {
                        append(FileFormatters.formatBytes(track.sizeBytes))
                    } else {
                        append(track.extension.uppercase())
                    }
                }
            }
        }
}

/**
 * ViewModel-scoped persistent audio playback manager so music continues seamlessly after exiting
 * the full-screen audio player UI (and across app backgrounding via [PlaybackKeepAliveService]).
 */
class AudioPlaybackManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val remoteFiles: RemoteFiles,
    private val historyStore: PlaybackHistoryStore,
    private val preferences: StateFlow<AppPreferences>,
    private val onStopRequestedFromNotification: () -> Unit = {},
    private val onRemoteConnectionError: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private val onlineLyricsMatcher = OnlineLyricsMatcher(appContext)
    private val _lyricsSearchState = MutableStateFlow(OnlineLyricsSearchState())
    val lyricsSearchState: StateFlow<OnlineLyricsSearchState> = _lyricsSearchState.asStateFlow()

    private var exoPlayer: ExoPlayer? = null
    private var playerListener: Player.Listener? = null
    private var analyticsListener: AnalyticsListener? = null

    private var loadJob: Job? = null
    private var metaJob: Job? = null
    private var onlineLyricsJob: Job? = null
    private var lyricsSearchJob: Job? = null
    private var prebufferJob: Job? = null
    private var artworkDecodeJob: Job? = null
    private var tickerJob: Job? = null
    private var progressSaveJob: Job? = null
    private var resumeBannerJob: Job? = null
    private var bufferingIndicatorJob: Job? = null
    @Volatile private var trackGeneration = 0L
    private var loadedTrackPath: String? = null

    // Neighbor track prebuffering caches (prev, next, next+1): instant cover/palette/lyrics + 4 MB head bytes
    // Plus a single bounded 64 MB chunk cache shared across active track seeks & M4A/ALAC moov tail warming
    // (entries are keyed by "$connId:$normalizedPath:$length" so tracks never collide or wipe the active song).
    private val prebufferHeadCache = PrebufferHeadCache(maxTracks = 5)
    private val audioChunkCache = ChunkBlockCache(maxChunks = 64)
    @Volatile internal var remoteTiming: RemoteAlignmentAudio? = null
        private set
    private val metaCacheLock = Any()
    private val metaCache = object : LinkedHashMap<String, ResolvedAudioMetadata>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolvedAudioMetadata>?): Boolean =
            size > 8
    }

    init {
        scope.launch {
            preferences
                .map { it.autoLyricTiming }
                .distinctUntilChanged()
                .collect { enabled ->
                    val timing = remoteTiming ?: return@collect
                    val cur = _state.value
                    val dur = cur.durationMs.takeIf { it > 0L } ?: timing.item.durationMs
                    timing.collecting = enabled &&
                        (dur == null || dur <= OnDeviceAlignment.MAX_DURATION_MS) &&
                        !cur.resolvedMeta.lyrics.hasWordTiming
                }
        }
    }

    private companion object {
        const val PREBUFFER_HEAD_BYTES = 4 * 1024 * 1024 // 4 MB head per neighbor track (instant start)
        const val PREBUFFER_DELAY_MS = 320L
        const val BUFFERING_INDICATOR_DELAY_MS = 450L
    }

    private fun updateBufferingState(isBufferingNow: Boolean, gen: Long) {
        if (!isBufferingNow) {
            bufferingIndicatorJob?.cancel()
            bufferingIndicatorJob = null
            if (_state.value.isBuffering) {
                _state.update { it.copy(isBuffering = false) }
            }
            return
        }
        // Debounce transient seeks & prebuffered track switches (< 450ms) so the buffering spinner
        // only shows when a remote stream genuinely stalls on slow networks.
        if (_state.value.isBuffering || bufferingIndicatorJob?.isActive == true) return
        bufferingIndicatorJob = scope.launch {
            delay(BUFFERING_INDICATOR_DELAY_MS)
            if (gen == trackGeneration && exoPlayer?.playbackState == Player.STATE_BUFFERING) {
                _state.update { it.copy(isBuffering = true) }
            }
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }
        val player = newMediaPlayer(appContext, preferExtensionDecoders = true)
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                _state.update { it.copy(isPlaying = playing) }
                if (playing) {
                    startTickers()
                } else {
                    stopTickers()
                    flushProgressNow()
                }
                syncNotification()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val timing = remoteTiming
                timing?.ready = playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_ENDED) {
                    timing?.loadedToEnd = true
                }
                val buffering = playbackState == Player.STATE_BUFFERING
                updateBufferingState(buffering, trackGeneration)
                val rawDur = player.duration
                if (rawDur > OnDeviceAlignment.MAX_DURATION_MS) {
                    timing?.collecting = false
                }
                _state.update {
                    it.copy(
                        errorMessage = if (playbackState == Player.STATE_READY) null else it.errorMessage,
                        durationMs = if (rawDur > 0L) rawDur else it.durationMs,
                    )
                }
                if (playbackState == Player.STATE_READY) {
                    syncNotification()
                    val cur = _state.value
                    val lib = cur.library
                    if (lib != null && prebufferJob == null) {
                        scheduleNeighborPrebuffer(gen = trackGeneration, currentIndex = cur.trackIndex, library = lib)
                    }
                } else if (playbackState == Player.STATE_ENDED && loadedTrackPath != null) {
                    advanceTrack(manual = false)
                }
            }

            override fun onIsLoadingChanged(isLoading: Boolean) {
                val timing = remoteTiming ?: return
                if (isLoading) {
                    if (player.playbackState != Player.STATE_ENDED) {
                        timing.loadedToEnd = false
                    }
                } else {
                    val rawDur = player.duration
                    if (rawDur > 0L && player.bufferedPosition >= rawDur - 1_000L) {
                        timing.loadedToEnd = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val activeAudio = tracks.groups
                    .asSequence()
                    .filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { g -> (0 until g.length).asSequence().filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) } }
                    .firstOrNull()
                if (activeAudio != null) {
                    val summary = buildList {
                        codecLabel(activeAudio.sampleMimeType, activeAudio.codecs)
                            .takeIf { it.isNotBlank() }?.let { add(it) }
                        if (activeAudio.sampleRate > 0) {
                            val khz = activeAudio.sampleRate / 1000f
                            val khzText = if (khz % 1f == 0f) "${khz.toInt()} kHz" else String.format(java.util.Locale.ROOT, "%.1f kHz", khz)
                            add(khzText)
                        }
                        when (activeAudio.channelCount) {
                            1 -> add(AppStrings.get(R.string.audio_ch_mono))
                            2 -> add(AppStrings.get(R.string.audio_ch_stereo))
                            in 3..Int.MAX_VALUE -> add(AppStrings.get(R.string.audio_ch_n, activeAudio.channelCount))
                        }
                    }.joinToString(" · ").takeIf { it.isNotBlank() }
                    _state.update { it.copy(audioFormatSummary = summary) }
                }
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                var changed = false
                _state.update { cur ->
                    val t = mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: cur.playerMetaTitle
                    val ar = mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: cur.playerMetaArtist
                    val al = mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: cur.playerMetaAlbum
                    if (t != cur.playerMetaTitle || ar != cur.playerMetaArtist || al != cur.playerMetaAlbum) {
                        changed = true
                    }
                    cur.copy(playerMetaTitle = t, playerMetaArtist = ar, playerMetaAlbum = al)
                }
                val rawArt = mediaMetadata.artworkData?.takeIf { it.isNotEmpty() }
                if (rawArt != null && _state.value.resolvedMeta.artworkBitmap == null) {
                    decodeFallbackArtwork(rawArt, trackGeneration)
                }
                if (changed) syncNotification()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("AudioPlaybackManager", "onPlayerError code=${error.errorCodeName}(${error.errorCode})", error)
                val failedTrack = _state.value.currentTrack
                _state.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        errorMessage = AppStrings.get(R.string.audio_unsupported_err, error.errorCodeName.removePrefix("ERROR_CODE_")),
                    )
                }
                syncNotification()
                if (failedTrack?.isRemoteSmb == true) {
                    failedTrack.smbConnectionId?.let(onRemoteConnectionError)
                }
            }
        }

        val analytics = object : AnalyticsListener {
            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                val label = if (decoderName.contains("ffmpeg", ignoreCase = true)) {
                    "FFmpeg"
                } else {
                    AppStrings.get(R.string.audio_decoder_system)
                }
                _state.update { it.copy(decoderLabel = label) }
            }
        }

        player.addListener(listener)
        player.addAnalyticsListener(analytics)
        exoPlayer = player
        playerListener = listener
        analyticsListener = analytics
        return player
    }

    fun play(
        item: FileItem,
        library: AudioLibrary,
        keepAliveOnClose: Boolean,
    ) {
        val tracks = library.tracks.ifEmpty { listOf(item) }
        val index = tracks.indexOfFirst { it.path == item.path }.coerceAtLeast(0)
        val cur = _state.value
        val sameTrackActive = cur.currentTrack?.path == item.path && cur.errorMessage == null && exoPlayer != null

        if (sameTrackActive) {
            _state.update {
                it.copy(
                    library = library,
                    tracks = tracks,
                    trackIndex = index,
                    keepAliveOnClose = keepAliveOnClose,
                )
            }
            registerBridgeControls()
            syncNotification()
            return
        }

        flushProgressNow()
        _state.update {
            it.copy(
                library = library,
                tracks = tracks,
                trackIndex = index,
                keepAliveOnClose = keepAliveOnClose,
            )
        }
        loadAndStartTrack(tracks[index], library)
    }

    fun selectTrack(nextIndex: Int) {
        val cur = _state.value
        val tracks = cur.tracks
        val lib = cur.library ?: return
        if (tracks.isEmpty()) return
        val wrapped = ((nextIndex % tracks.size) + tracks.size) % tracks.size
        if (wrapped == cur.trackIndex && cur.errorMessage == null) return
        flushProgressNow()
        _state.update { it.copy(trackIndex = wrapped) }
        loadAndStartTrack(tracks[wrapped], lib)
    }

    fun advanceTrack(manual: Boolean) {
        val cur = _state.value
        val item = cur.currentTrack ?: return
        if (!manual && !preferences.value.playerModeEnabled) {
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
        }
        val tracks = cur.tracks
        if (tracks.size <= 1) {
            if (!manual && cur.loopMode == AudioLoopMode.SINGLE) {
                seekTo(0L, ensurePlaying = true)
            }
            return
        }
        when (cur.loopMode) {
            AudioLoopMode.SINGLE -> {
                if (manual) selectTrack(cur.trackIndex + 1)
                else seekTo(0L, ensurePlaying = true)
            }
            AudioLoopMode.SHUFFLE -> {
                var next = Random.nextInt(tracks.size)
                if (next == cur.trackIndex) next = (cur.trackIndex + 1) % tracks.size
                selectTrack(next)
            }
            AudioLoopMode.LIST -> selectTrack(cur.trackIndex + 1)
        }
    }

    fun previousTrack() {
        val cur = _state.value
        val pos = exoPlayer?.currentPosition ?: cur.positionMs
        if (pos > 3_500L || cur.tracks.size <= 1) {
            seekTo(0L, ensurePlaying = false)
        } else {
            selectTrack(cur.trackIndex - 1)
        }
    }

    fun togglePlayPause() {
        val player = exoPlayer ?: return
        if (player.isPlaying) player.pause() else play()
    }

    fun play() {
        val player = exoPlayer ?: return
        registerBridgeControls()
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
        player.play()
    }

    fun pause() {
        exoPlayer?.pause()
    }

    fun livePositionMs(): Long =
        exoPlayer?.currentPosition?.coerceAtLeast(0L) ?: _state.value.positionMs

    fun seekTo(targetMs: Long, ensurePlaying: Boolean = false) {
        val player = exoPlayer ?: return
        val dur = player.duration.coerceAtLeast(_state.value.durationMs)
        val clamped = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped, timelineEpoch = it.timelineEpoch + 1L) }
        if (ensurePlaying && !player.isPlaying) {
            player.play()
        }
        syncNotification()
    }

    fun cycleLoopMode() {
        _state.update { cur ->
            val next = when (cur.loopMode) {
                AudioLoopMode.LIST -> AudioLoopMode.SINGLE
                AudioLoopMode.SINGLE -> AudioLoopMode.SHUFFLE
                AudioLoopMode.SHUFFLE -> AudioLoopMode.LIST
            }
            cur.copy(loopMode = next)
        }
    }

    fun restartFromBeginning() {
        val item = _state.value.currentTrack ?: return
        _state.update { it.copy(resumeBannerMs = null) }
        seekTo(0L, ensurePlaying = true)
        if (!preferences.value.playerModeEnabled) {
            historyStore.markCompletedAsync(PlaybackHistoryStore.mediaKeyFor(item))
        }
    }

    fun flushProgressNow() {
        val cur = _state.value
        val track = cur.currentTrack ?: return
        if (loadedTrackPath != track.path) return
        val prefs = preferences.value
        // In Origami Player mode, audio songs do not track or resume playback history
        if (!prefs.playbackHistoryEnabled || prefs.playerModeEnabled) return
        val pos = exoPlayer?.currentPosition ?: cur.positionMs
        val dur = exoPlayer?.duration ?: cur.durationMs
        if (dur <= 0L) return
        historyStore.recordProgressAsync(
            mediaKey = PlaybackHistoryStore.mediaKeyFor(track),
            title = track.name,
            positionMs = pos.coerceAtLeast(0L),
            durationMs = dur,
            isVideo = false,
            retentionDays = prefs.playbackHistoryRetentionDays,
        )
    }

    fun stopAndClear() {
        flushProgressNow()
        loadedTrackPath = null
        trackGeneration++
        loadJob?.cancel()
        metaJob?.cancel()
        onlineLyricsJob?.cancel()
        lyricsSearchJob?.cancel()
        prebufferJob?.cancel()
        prebufferJob = null
        artworkDecodeJob?.cancel()
        resumeBannerJob?.cancel()
        bufferingIndicatorJob?.cancel()
        bufferingIndicatorJob = null
        stopTickers()
        remoteTiming = null
        prebufferHeadCache.clear()
        audioChunkCache.clear()
        synchronized(metaCacheLock) { metaCache.clear() }
        _lyricsSearchState.value = OnlineLyricsSearchState()
        exoPlayer?.apply {
            pause()
            stop()
            clearMediaItems()
        }
        PlaybackBridge.syncBackgroundService(appContext, null)
        PlaybackBridge.clearControls()
        _state.value = AudioPlayerState(
            loopMode = _state.value.loopMode,
            timelineEpoch = _state.value.timelineEpoch + 1L,
        )
    }

    fun release() {
        stopAndClear()
        exoPlayer?.let { p ->
            analyticsListener?.let(p::removeAnalyticsListener)
            playerListener?.let(p::removeListener)
            p.release()
        }
        exoPlayer = null
        playerListener = null
        analyticsListener = null
    }

    private fun ResolvedAudioMetadata.withFallbackArtwork(previous: ResolvedAudioMetadata) =
        if (artworkBitmap != null || previous.artworkBitmap == null) this else copy(
            artworkBitmap = previous.artworkBitmap,
            ambientColorArgb = previous.ambientColorArgb,
            artworkSourceLabel = previous.artworkSourceLabel,
        )

    private fun loadAndStartTrack(item: FileItem, library: AudioLibrary) {
        val gen = ++trackGeneration
        loadedTrackPath = null
        exoPlayer?.stop()
        exoPlayer?.clearMediaItems()
        loadJob?.cancel()
        metaJob?.cancel()
        onlineLyricsJob?.cancel()
        lyricsSearchJob?.cancel()
        prebufferJob?.cancel()
        prebufferJob = null
        artworkDecodeJob?.cancel()
        resumeBannerJob?.cancel()
        bufferingIndicatorJob?.cancel()
        bufferingIndicatorJob = null
        _lyricsSearchState.value = OnlineLyricsSearchState()

        // The alignment consumer never owns or opens the playback connection.
        val autoTimingEnabled = preferences.value.autoLyricTiming
        val cachedMeta = synchronized(metaCacheLock) { metaCache[item.path] }
        val initialMeta = cachedMeta ?: ResolvedAudioMetadata(
            title = item.displayMediaTitle,
            artist = item.mediaArtist,
            album = item.mediaAlbum,
            artworkBitmap = null,
            ambientColorArgb = null,
            artworkSourceLabel = null,
            lyrics = ParsedLyrics(emptyList(), isSynced = false),
        )
        val timing = if (item.isRemoteSmb && item.sizeBytes in 1..MAX_REMOTE_AUDIO_BYTES &&
            item.smbConnectionId != null && item.smbRelativePath != null) {
            RemoteAlignmentAudio(item, prebufferHeadCache, audioChunkCache).apply {
                collecting = autoTimingEnabled &&
                    (item.durationMs == null || item.durationMs <= OnDeviceAlignment.MAX_DURATION_MS) &&
                    !initialMeta.lyrics.hasWordTiming
            }
        } else null
        remoteTiming = timing
        _state.update {
            it.copy(
                currentTrack = item,
                isBuffering = false,
                positionMs = 0L,
                durationMs = item.durationMs ?: 0L,
                resumeBannerMs = null,
                errorMessage = null,
                audioFormatSummary = null,
                decoderLabel = null,
                resolvedMeta = initialMeta,
                playerMetaTitle = null,
                playerMetaArtist = null,
                playerMetaAlbum = null,
                hasOnlineLyricOverride = false,
                timelineEpoch = it.timelineEpoch + 1L,
            )
        }
        if (item.isRemoteSmb && prebufferHeadCache.get(item.path) == null) {
            updateBufferingState(true, gen)
        }

        val player = ensurePlayer()
        PlaybackBridge.clearPipSpec()
        registerBridgeControls()
        syncNotification()

        loadJob = scope.launch {
            val prefs = preferences.value
            val mediaKey = PlaybackHistoryStore.mediaKeyFor(item)
            // In Origami Player mode, songs always start cleanly without playback history resume
            val savedPosMs = if (prefs.playbackHistoryEnabled && !prefs.playerModeEnabled) {
                withContext(Dispatchers.IO) {
                    historyStore.loadResumePosition(mediaKey, prefs.playbackHistoryRetentionDays)
                }
            } else null
            if (gen != trackGeneration) return@launch

            val source = mediaSource(
                context = appContext,
                item = item,
                remoteFiles = remoteFiles,
                prebufferCache = prebufferHeadCache,
                chunkCache = if (item.isRemoteSmb) audioChunkCache else null,
                capture = timing?.capture,
            )
            if (savedPosMs != null && savedPosMs >= PlaybackHistoryStore.MIN_SAVE_POSITION_MS) {
                player.setMediaSource(source, savedPosMs)
                _state.update { it.copy(positionMs = savedPosMs, resumeBannerMs = savedPosMs) }
                resumeBannerJob = scope.launch {
                    delay(4_500L)
                    if (gen == trackGeneration) {
                        _state.update { it.copy(resumeBannerMs = null) }
                    }
                }
            } else {
                player.setMediaSource(source)
            }
            loadedTrackPath = item.path
            player.prepare()
            player.play()
            syncNotification()
        }

        if (cachedMeta == null) {
            metaJob = scope.launch {
                val loaded = AudioMetadataLoader.loadForTrack(item, library, remoteFiles)
                synchronized(metaCacheLock) { metaCache[item.path] = loaded }
                val cachedOnline = withContext(Dispatchers.IO) { onlineLyricsMatcher.loadCached(item.path) }
                if (gen != trackGeneration) return@launch
                val merged = loaded.withFallbackArtwork(_state.value.resolvedMeta)
                if (cachedOnline != null) {
                    if (cachedOnline.hasWordTiming) remoteTiming?.collecting = false
                    _state.update {
                        it.copy(
                            resolvedMeta = merged.copy(lyrics = cachedOnline),
                            hasOnlineLyricOverride = true,
                        )
                    }
                } else {
                    if (merged.lyrics.hasWordTiming) remoteTiming?.collecting = false
                    _state.update {
                        it.copy(
                            resolvedMeta = merged,
                            hasOnlineLyricOverride = false,
                        )
                    }
                    maybeFetchOnlineLyrics(gen, item, loaded)
                }
                syncNotification()
            }
        } else {
            metaJob = scope.launch {
                val cachedOnline = withContext(Dispatchers.IO) { onlineLyricsMatcher.loadCached(item.path) }
                if (gen != trackGeneration) return@launch
                if (cachedOnline != null) {
                    if (cachedOnline.hasWordTiming) remoteTiming?.collecting = false
                    _state.update {
                        it.copy(
                            resolvedMeta = cachedMeta.copy(lyrics = cachedOnline),
                            hasOnlineLyricOverride = true,
                        )
                    }
                } else {
                    maybeFetchOnlineLyrics(gen, item, cachedMeta)
                }
            }
        }
    }

    private fun maybeFetchOnlineLyrics(gen: Long, item: FileItem, meta: ResolvedAudioMetadata) {
        if (!preferences.value.onlineLyricsEnabled) return
        val localLyrics = meta.lyrics
        if (localLyrics.isSynced && localLyrics.lines.isNotEmpty()) return
        onlineLyricsJob?.cancel()
        onlineLyricsJob = scope.launch {
            val cur = _state.value
            val queryTitle = meta.title.takeIf { it.isNotBlank() } ?: cur.displayTitle
            val queryArtist = meta.artist ?: cur.displayArtist
            val queryAlbum = meta.album ?: cur.displayAlbum
            val durationMs = cur.durationMs.takeIf { it > 0L } ?: item.durationMs
            val matched = onlineLyricsMatcher.autoMatch(
                track = item,
                title = queryTitle,
                artist = queryArtist,
                album = queryAlbum,
                durationMs = durationMs,
            ) ?: return@launch
            if (gen != trackGeneration) return@launch
            val shouldApply = localLyrics.lines.isEmpty() || matched.isSynced
            if (shouldApply) {
                if (matched.hasWordTiming) remoteTiming?.collecting = false
                _state.update { state ->
                    state.copy(
                        resolvedMeta = state.resolvedMeta.copy(lyrics = matched),
                        hasOnlineLyricOverride = true,
                    )
                }
            }
        }
    }

    fun resetLyricsSearchState(initialQuery: String? = null) {
        lyricsSearchJob?.cancel()
        val cur = _state.value
        val fallbackQuery = listOfNotNull(
            cur.displayTitle.takeIf { it.isNotBlank() },
            cur.displayArtist?.takeIf { it.isNotBlank() },
        ).joinToString(" ")
        _lyricsSearchState.value = _lyricsSearchState.value.copy(
            query = initialQuery ?: fallbackQuery,
            isLoading = false,
            searchedOnce = false,
        )
    }

    fun searchOnlineLyrics(query: String) {
        val cur = _state.value
        val track = cur.currentTrack ?: return
        val trimmed = query.trim()
        _lyricsSearchState.update { it.copy(query = query, isLoading = trimmed.isNotEmpty(), searchedOnce = false) }
        lyricsSearchJob?.cancel()
        if (trimmed.isEmpty()) {
            _lyricsSearchState.update { it.copy(isLoading = false, candidates = emptyList(), searchedOnce = true) }
            return
        }
        val gen = trackGeneration
        lyricsSearchJob = scope.launch {
            val results = onlineLyricsMatcher.search(
                query = trimmed,
                targetTitle = cur.displayTitle,
                targetArtist = cur.displayArtist,
                targetAlbum = cur.displayAlbum,
                targetDurationMs = cur.durationMs.takeIf { it > 0L } ?: track.durationMs,
            )
            if (gen != trackGeneration) return@launch
            _lyricsSearchState.update {
                it.copy(
                    isLoading = false,
                    candidates = results,
                    searchedOnce = true,
                )
            }
        }
    }

    fun applyOnlineLyric(candidate: OnlineLyricCandidate) {
        val track = _state.value.currentTrack ?: return
        val parsed = candidate.toParsedLyrics()
        if (parsed.lines.isEmpty()) return
        if (parsed.hasWordTiming) remoteTiming?.collecting = false
        scope.launch(Dispatchers.IO) {
            onlineLyricsMatcher.saveCached(track.path, candidate)
        }
        _state.update {
            it.copy(
                resolvedMeta = it.resolvedMeta.copy(lyrics = parsed),
                hasOnlineLyricOverride = true,
            )
        }
    }

    fun clearOnlineLyricOverride() {
        val cur = _state.value
        val track = cur.currentTrack ?: return
        val lib = cur.library ?: return
        val gen = trackGeneration
        onlineLyricsJob?.cancel()
        scope.launch {
            withContext(Dispatchers.IO) { onlineLyricsMatcher.clearCached(track.path) }
            val cachedRaw = synchronized(metaCacheLock) { metaCache[track.path] }
            val localMeta = cachedRaw ?: AudioMetadataLoader.loadForTrack(track, lib, remoteFiles).also {
                synchronized(metaCacheLock) { metaCache[track.path] = it }
            }
            if (gen != trackGeneration) return@launch
            _state.update {
                it.copy(
                    resolvedMeta = localMeta,
                    hasOnlineLyricOverride = false,
                )
            }
        }
    }

    private fun scheduleNeighborPrebuffer(gen: Long, currentIndex: Int, library: AudioLibrary) {
        val tracks = _state.value.tracks
        if (tracks.size <= 1) return
        val nextIdx = (currentIndex + 1) % tracks.size
        val next2Idx = (currentIndex + 2) % tracks.size
        val prevIdx = (currentIndex - 1 + tracks.size) % tracks.size
        val neighbors = buildList {
            if (nextIdx != currentIndex) add(tracks[nextIdx])
            if (prevIdx != currentIndex && prevIdx != nextIdx) add(tracks[prevIdx])
            if (tracks.size > 3 && next2Idx != currentIndex && next2Idx != nextIdx && next2Idx != prevIdx) {
                add(tracks[next2Idx])
            }
        }
        if (neighbors.isEmpty()) return

        prebufferJob = scope.launch(Dispatchers.IO) {
            delay(PREBUFFER_DELAY_MS)
            for (neighbor in neighbors) {
                if (gen != trackGeneration) return@launch
                if (neighbor.isRemoteSmb) {
                    val connId = neighbor.smbConnectionId
                    if (connId != null && remoteFiles[neighbor.remoteProtocol ?: RemoteProtocol.SMB].isRecentlyUnreachable(connId)) {
                        continue
                    }
                }
                val hasMeta = synchronized(metaCacheLock) { neighbor.path in metaCache }
                if (!hasMeta) {
                    val loaded = runCatching { AudioMetadataLoader.loadForTrack(neighbor, library, remoteFiles) }.getOrNull()
                    if (loaded != null) {
                        synchronized(metaCacheLock) { metaCache[neighbor.path] = loaded }
                    }
                }
                if (gen != trackGeneration) return@launch
                if (neighbor.isRemoteSmb && neighbor.sizeBytes > 0L && prebufferHeadCache.get(neighbor.path) == null) {
                    val connId = neighbor.smbConnectionId
                    val relPath = neighbor.smbRelativePath
                    if (connId != null && relPath != null) {
                        runCatching {
                            val repo = remoteFiles[neighbor.remoteProtocol ?: RemoteProtocol.SMB]
                            val targetBytes = minOf(PREBUFFER_HEAD_BYTES.toLong(), neighbor.sizeBytes).toInt()
                            val buf = ByteArray(targetBytes)
                            var filled = 0
                            repo.openProbeStreamAt(connId, relPath, 0L, chunkCache = null).use { stream ->
                                val tmp = ByteArray(64 * 1024)
                                while (filled < targetBytes && gen == trackGeneration) {
                                    val want = minOf(tmp.size, targetBytes - filled)
                                    val r = stream.read(tmp, 0, want)
                                    if (r <= 0) break
                                    System.arraycopy(tmp, 0, buf, filled, r)
                                    filled += r
                                }
                            }
                            if (filled > 0 && gen == trackGeneration) {
                                prebufferHeadCache.put(neighbor.path, if (filled == targetBytes) buf else buf.copyOf(filled))
                            }
                            // For MP4/M4A/ALAC whose moov atom may sit at EOF, also warm the tail 1-2 aligned
                            // chunks into audioChunkCache so track switches start with zero EOF round-trip.
                            val ext = neighbor.extension.lowercase()
                            if ((ext == "m4a" || ext == "mp4" || ext == "alac" || ext == "mov") &&
                                neighbor.sizeBytes > targetBytes &&
                                gen == trackGeneration
                            ) {
                                val chunkSize = PipelinedChunkStream.DEFAULT_CHUNK_SIZE.toLong()
                                val lastChunkIdx = (neighbor.sizeBytes - 1L) / chunkSize
                                val lastChunkBytes = neighbor.sizeBytes - lastChunkIdx * chunkSize
                                val firstTailChunkIdx = if (lastChunkBytes < 512L * 1024L && lastChunkIdx > 0L) {
                                    lastChunkIdx - 1L
                                } else {
                                    lastChunkIdx
                                }
                                val baseKey = "$connId:${SmbPathUtils.normalize(relPath)}"
                                val fullCacheKey = "$baseKey:${neighbor.sizeBytes}"
                                audioChunkCache.putLength(baseKey, neighbor.sizeBytes)
                                for (cIdx in firstTailChunkIdx..lastChunkIdx) {
                                    if (gen != trackGeneration) break
                                    if (audioChunkCache.get(fullCacheKey, cIdx) != null) continue
                                    val cStart = cIdx * chunkSize
                                    val wantBytes = minOf(chunkSize, neighbor.sizeBytes - cStart).toInt().coerceAtLeast(1)
                                    val tailBuf = ByteArray(wantBytes)
                                    var tailFilled = 0
                                    repo.openProbeStreamAt(connId, relPath, cStart, chunkCache = null).use { tailStream ->
                                        val tmp = ByteArray(64 * 1024)
                                        while (tailFilled < wantBytes && gen == trackGeneration) {
                                            val r = tailStream.read(tmp, 0, minOf(tmp.size, wantBytes - tailFilled))
                                            if (r <= 0) break
                                            System.arraycopy(tmp, 0, tailBuf, tailFilled, r)
                                            tailFilled += r
                                        }
                                    }
                                    if (tailFilled > 0 && gen == trackGeneration) {
                                        audioChunkCache.put(
                                            fullCacheKey,
                                            cIdx,
                                            if (tailFilled == wantBytes) tailBuf else tailBuf.copyOf(tailFilled),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun decodeFallbackArtwork(rawBytes: ByteArray, gen: Long) {
        artworkDecodeJob?.cancel()
        artworkDecodeJob = scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                val bmp = AudioMetadataLoader.decodeSampledBitmap(rawBytes, maxDim = 720)
                val palette = bmp?.let(AlbumPaletteExtractor::fromBitmap)
                bmp to palette
            }
            if (gen != trackGeneration) return@launch
            val bmp = decoded.first ?: return@launch
            val palette = decoded.second
            _state.update { cur ->
                if (cur.resolvedMeta.artworkBitmap != null) cur
                else cur.copy(
                    resolvedMeta = cur.resolvedMeta.copy(
                        artworkBitmap = bmp,
                        ambientColorArgb = palette?.accentArgb,
                        albumPalette = palette,
                        artworkSourceLabel = AppStrings.get(R.string.audio_source_embedded_cover),
                    ),
                )
            }
            syncNotification()
        }
    }

    private fun startTickers() {
        if (tickerJob?.isActive != true) {
            tickerJob = scope.launch {
                while (true) {
                    val player = exoPlayer
                    if (player != null) {
                        val rawDur = player.duration
                        _state.update { cur ->
                            cur.copy(
                                positionMs = player.currentPosition.coerceAtLeast(0L),
                                durationMs = if (rawDur > 0L) rawDur else cur.durationMs,
                            )
                        }
                    }
                    delay(150L)
                }
            }
        }
        if (progressSaveJob?.isActive != true) {
            progressSaveJob = scope.launch {
                while (true) {
                    delay(5_000L)
                    flushProgressNow()
                }
            }
        }
    }

    private fun stopTickers() {
        tickerJob?.cancel()
        tickerJob = null
        progressSaveJob?.cancel()
        progressSaveJob = null
    }

    private fun registerBridgeControls() {
        val hasQueue = _state.value.tracks.size > 1
        PlaybackBridge.registerControls(
            onToggle = ::togglePlayPause,
            onPlay = ::play,
            onPause = ::pause,
            onPrev = if (hasQueue) ::previousTrack else null,
            onNext = if (hasQueue) ({ advanceTrack(manual = true) }) else null,
            onSeekTo = { target -> seekTo(target, ensurePlaying = false) },
            onStop = {
                stopAndClear()
                onStopRequestedFromNotification()
            },
        )
    }

    private fun syncNotification() {
        val cur = _state.value
        val track = cur.currentTrack ?: return
        val player = exoPlayer
        PlaybackBridge.syncBackgroundService(
            appContext,
            ActivePlaybackNotification(
                title = cur.displayTitle,
                subtitle = cur.displaySubtitle,
                isPlaying = cur.isPlaying,
                hasPrev = cur.tracks.size > 1,
                hasNext = cur.tracks.size > 1,
                isVideo = false,
                artist = cur.displayArtist,
                album = cur.displayAlbum,
                artwork = cur.resolvedMeta.artworkBitmap,
                positionMs = (player?.currentPosition ?: cur.positionMs).coerceAtLeast(0L),
                durationMs = (player?.duration ?: cur.durationMs).coerceAtLeast(0L),
                playbackSpeed = player?.playbackParameters?.speed ?: 1f,
            ),
        )
    }
}
