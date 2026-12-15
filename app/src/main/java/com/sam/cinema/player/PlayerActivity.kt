package com.sam.cinema.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import com.sam.cinema.ui.fullScreen
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.sam.cinema.data.Net
import com.sam.cinema.data.Progress
import com.sam.cinema.data.Store
import com.sam.cinema.data.SubResult
import com.sam.cinema.data.Subtitles
import com.sam.cinema.data.Titles
import com.sam.cinema.ui.SamTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Panel { Audio, Subtitles, Online, Speed, Picture }

data class Track(val id: Int, val name: String)

/** Everything the overlay shows. Mutated on the main thread only. */
class PlayerUi {
    var title by mutableStateOf("")
    var label by mutableStateOf("")
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var time by mutableLongStateOf(0L)
    var length by mutableLongStateOf(0L)
    var seekPreview by mutableStateOf<Long?>(null)
    var controls by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    var interaction by mutableIntStateOf(0)
    var message by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var hasNext by mutableStateOf(false)
    var nextLabel by mutableStateOf("")
    var nextCountdown by mutableStateOf<Int?>(null)
    var audioTracks by mutableStateOf<List<Track>>(emptyList())
    var audioTrack by mutableIntStateOf(-1)
    var subTracks by mutableStateOf<List<Track>>(emptyList())
    var subTrack by mutableIntStateOf(-1)
    var subDelayMs by mutableLongStateOf(0L)
    var subScale by mutableIntStateOf(Store.subtitleScale)
    var rate by mutableFloatStateOf(1f)
    var scale by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
    // online subtitle search
    var subQuery by mutableStateOf("")
    var subLangs by mutableStateOf(Store.subtitleLanguages)
    var subResults by mutableStateOf<List<SubResult>?>(null)
    var subSearching by mutableStateOf(false)
    var subLoadingId by mutableStateOf<String?>(null)
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlayerActivity : ComponentActivity() {

    companion object {
        fun start(
            ctx: Context, urls: List<String>, names: List<String>, index: Int,
            title: String, detailUrl: String, fromStart: Boolean, serverSubs: List<String>,
        ) {
            Pending.urls = urls; Pending.names = names; Pending.subs = serverSubs
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java).apply {
                putExtra("index", index)
                putExtra("title", title)
                putExtra("detail", detailUrl)
                putExtra("fromStart", fromStart)
            })
        }

        val SCALES = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom (fill, crop edges)",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch",
        )
        /** Playlist handed over in memory: a 1,000-episode show is too big for Intent extras. */
        private object Pending { var urls: List<String> = emptyList(); var names: List<String> = emptyList(); var subs: List<String> = emptyList() }

        private val junkLabel = Regex("""\.\w{2,4}\b|www|http|hub|mkv|rip""", RegexOption.IGNORE_CASE)

        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        val SUB_SIZES = listOf(70 to "Small", 100 to "Normal", 130 to "Large", 165 to "Extra large")
    }

    val ui = PlayerUi()
    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView

    private lateinit var urls: List<String>
    private lateinit var names: List<String>
    private lateinit var serverSubs: List<String>
    private var index = 0
    private var title = ""
    private var detailUrl = ""

    /** External subtitle for the current video: original file + the shifted copy actually used. */
    private var extSubOriginal: File? = null
    private var lastSaved = 0L
    private var earlyEndRetried = false
    private var shiftJob: Job? = null
    /** The audio track the viewer picked, re-applied when the item is re-prepared (e.g. subtitle added). */
    private var wantedAudio: Triple<String?, Int, String?>? = null
    private var pendingSeek: Long? = null
    private var countdownJob: Job? = null
    private var messageJob: Job? = null
    private val audioMap = mutableListOf<Pair<Tracks.Group, Int>>()
    private val textMap = mutableListOf<Pair<Tracks.Group, Int>>()
    private val handler = Handler(Looper.getMainLooper())
    private val applySeek = Runnable {
        pendingSeek?.let { player.seekTo(it); ui.time = it }
        pendingSeek = null
        ui.seekPreview = null
    }
    private val ticker = object : Runnable {
        override fun run() {
            if (pendingSeek == null) ui.time = player.currentPosition
            if (player.duration > 0) ui.length = player.duration
            if (player.isPlaying && System.currentTimeMillis() - lastSaved > 10_000) saveProgress()
            handler.postDelayed(this, if (ui.controls || ui.seekPreview != null) 500 else 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        fullScreen(intoCutout = true)

        urls = Pending.urls; names = Pending.names; serverSubs = Pending.subs
        index = intent.getIntExtra("index", 0)
        title = intent.getStringExtra("title").orEmpty()
        detailUrl = intent.getStringExtra("detail").orEmpty()
        if (urls.isEmpty()) { finish(); return }

        // Hardware decoders first; FFmpeg only as a fallback for audio the TV can't decode (AC3/DTS/TrueHD).
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        // Modest buffer: smooth on LAN without eating the TV's RAM.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 40_000, 1_500, 3_000)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            // DefaultDataSource: local files (downloaded subtitles) + http via OkHttp (videos)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, OkHttpDataSource.Factory(Net.client)), SamExtractors()))
            .build()
        player.addListener(listener)
        Store.audioLanguage?.let { lang ->
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(lang).build()
        }

        view = PlayerView(this).apply {
            useController = false
            player = this@PlayerActivity.player
            setShutterBackgroundColor(android.graphics.Color.BLACK)
            setKeepContentOnPlayerReset(true)
            subtitleView?.setStyle(
                CaptionStyleCompat(
                    android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null,
                )
            )
            subtitleView?.setApplyEmbeddedStyles(false)
            subtitleView?.setBottomPaddingFraction(0.06f)
        }
        applySubScale()
        val overlay = ComposeView(this).apply {
            // The picture may use the notch strip; the buttons and text stay clear of it.
            setContent { SamTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.windowInsetsPadding(WindowInsets.displayCutout)) {
                    PlayerOverlay(ui, this@PlayerActivity)
                }
            } }
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ui.panel == Panel.Online -> ui.panel = Panel.Subtitles
                    ui.panel != null -> ui.panel = null
                    ui.nextCountdown != null -> cancelNext()
                    ui.controls -> ui.controls = false
                    else -> finish()
                }
            }
        })

        load(index, intent.getBooleanExtra("fromStart", false))
        handler.post(ticker)
    }

    override fun onStop() {
        if (countdownJob != null) cancelNext()
        saveProgress()
        if (::player.isInitialized) player.pause()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) {
            player.removeListener(listener)
            player.release()
        }
        Subtitles.clearCache(this) // subtitles never stay on the TV
        super.onDestroy()
    }

    // ------------------------------------------------------------------ loading

    private val currentUrl get() = urls[index]

    private fun labelFor(i: Int): String =
        if (urls.size > 1 || Titles.episode(names[i]) != null) Titles.episodeLabel(names[i]) else ""

    fun load(i: Int, fromStart: Boolean) {
        saveProgress()
        cancelNext()
        Subtitles.clearCache(this)
        extSubOriginal = null
        index = i
        ui.title = title
        ui.label = labelFor(i)
        ui.hasNext = i < urls.lastIndex
        ui.nextLabel = if (ui.hasNext) labelFor(i + 1) else ""
        ui.error = null
        ui.buffering = true
        ui.time = 0
        ui.length = 0
        ui.subDelayMs = 0
        ui.subResults = null
        ui.subQuery = title

        val saved = Store.progress(currentUrl)
        val start = if (!fromStart && saved != null && saved.position > 10_000 && saved.fraction < 0.93f) saved.position else 0L
        if (start > 0) flash("Resuming from ${Titles.formatTime(start)}")
        prepare(null, start, true)
        autoLoadServerSubtitle()
    }

    private fun prepare(subtitle: File?, positionMs: Long, play: Boolean) {
        val item = MediaItem.Builder().setUri(currentUrl).apply {
            if (subtitle != null) setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitle))
                    .setMimeType(mimeFor(subtitle))
                    .setLanguage("ext")
                    .setLabel("Added subtitle")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
                    .build()
            ))
        }.build()
        player.setMediaItem(item, positionMs)
        player.setPlaybackSpeed(ui.rate)
        if (subtitle != null) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage("ext")
                .build()
        }
        player.prepare()
        player.playWhenReady = play
    }

    private fun mimeFor(f: File) = when (f.extension.lowercase()) {
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "vtt" -> MimeTypes.TEXT_VTT
        else -> MimeTypes.APPLICATION_SUBRIP
    }

    /** Uses a subtitle file sitting next to the video on the server, if there is a good match. */
    private fun autoLoadServerSubtitle() {
        if (serverSubs.isEmpty()) return
        val base = names[index].substringBeforeLast('.').lowercase()
        val pick = serverSubs.firstOrNull { Uri.decode(it.substringAfterLast('/')).lowercase().startsWith(base) }
            ?: serverSubs.takeIf { urls.size == 1 }?.let { subs -> subs.firstOrNull { it.contains("eng", true) } ?: subs.first() }
            ?: return
        val forIndex = index
        lifecycleScope.launch {
            runCatching { Subtitles.fetchServerSub(this@PlayerActivity, pick) }
                .onSuccess { if (forIndex == index) attachSubtitle(it, announce = false) }
        }
    }

    private fun attachSubtitle(f: File, announce: Boolean = true) {
        extSubOriginal = f
        ui.subDelayMs = 0
        prepare(f, player.currentPosition.coerceAtLeast(0), player.playWhenReady)
        if (announce) flash("Subtitle added")
    }

    // ------------------------------------------------------------------ events

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            ui.playing = isPlaying
            if (isPlaying) ui.buffering = false
        }

        override fun onPlaybackStateChanged(state: Int) {
            ui.buffering = state == Player.STATE_BUFFERING
            if (state == Player.STATE_READY && player.duration > 0) ui.length = player.duration
            android.util.Log.i("SamPlayer", "state=$state pos=${player.currentPosition} dur=${player.duration}")
            if (state == Player.STATE_ENDED) {
                val d = player.duration; val pos = player.currentPosition
                // Only a real end counts; a reload (e.g. adding subtitles) must never close the player.
                if (d <= 0 || pos >= d - 15_000 || earlyEndRetried) { earlyEndRetried = false; onEnded() }
                else { earlyEndRetried = true; player.seekTo(pos); player.prepare(); player.play() }
            }
        }

        override fun onTracksChanged(tracks: Tracks) = refreshTracks(tracks)

        override fun onPlayerError(error: PlaybackException) {
            ui.buffering = false
            ui.error = when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Can't reach the DhakaFlix server.\nCheck the TV's network and try again."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server didn't send this file (it may have been moved)."
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "Your TV can't decode this video format.\nTry another version (e.g. 720p) of this title."
                else -> "This video couldn't be played.\n(${error.errorCodeName})"
            }
        }
    }

    private fun trackName(g: Tracks.Group, i: Int, n: Int): String {
        val f = g.getTrackFormat(i)
        val lang = f.language?.takeIf { it != "und" && it != "ext" }?.let { java.util.Locale(it).displayLanguage }
        val label = f.label?.takeIf { l -> !junkLabel.containsMatchIn(l) }
        val codec = when (f.sampleMimeType) {
            MimeTypes.AUDIO_AAC, "audio/mp4a-latm" -> "AAC"
            MimeTypes.AUDIO_AC3 -> "Dolby"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_TRUEHD -> "TrueHD"
            MimeTypes.AUDIO_MPEG -> "MP3"
            MimeTypes.AUDIO_OPUS -> "Opus"
            else -> null
        }.takeIf { g.type == C.TRACK_TYPE_AUDIO }
        val parts = listOfNotNull(
            lang ?: label, label.takeIf { lang != null && it != null && !it.equals(lang, true) },
            f.channelCount.takeIf { it > 0 && g.type == C.TRACK_TYPE_AUDIO }?.let { if (it >= 6) "5.1" else if (it == 2) "Stereo" else "${it}ch" },
            codec,
        ).distinct()
        return parts.joinToString(" · ").ifEmpty { "Track $n" }
    }

    private fun refreshTracks(tracks: Tracks = player.currentTracks) {
        audioMap.clear(); textMap.clear()
        val audio = mutableListOf<Track>(); val text = mutableListOf<Track>()
        var selA = -1; var selT = -1
        for (g in tracks.groups) {
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i, true)) continue
                when (g.type) {
                    C.TRACK_TYPE_AUDIO -> {
                        audioMap += g to i; audio += Track(audio.size, trackName(g, i, audio.size + 1))
                        if (g.isTrackSelected(i)) selA = audio.size - 1
                    }
                    C.TRACK_TYPE_TEXT -> {
                        textMap += g to i; text += Track(text.size, trackName(g, i, text.size + 1))
                        if (g.isTrackSelected(i)) selT = text.size - 1
                    }
                }
            }
        }
        // Re-apply the viewer's audio choice if a reload picked a different track.
        wantedAudio?.let { (lang, ch, label) ->
            val want = audioMap.indexOfFirst { (g, i) -> g.getTrackFormat(i).let { it.language == lang && it.channelCount == ch && it.label == label } }
            if (want >= 0 && want != selA) {
                val (g, i) = audioMap[want]
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                selA = want
            }
        }
        ui.audioTracks = audio; ui.audioTrack = selA
        ui.subTracks = text; ui.subTrack = selT
    }

    private fun onEnded() {
        cancelNext()
        ui.playing = false
        Store.markWatched(currentUrl)
        if (ui.hasNext) {
            Store.saveProgress(Progress(urls[index + 1], title, labelFor(index + 1), detailUrl, 1, 0, System.currentTimeMillis()))
            countdownJob = lifecycleScope.launch {
                for (s in 10 downTo 1) { ui.nextCountdown = s; delay(1000) }
                ui.nextCountdown = null
                load(index + 1, fromStart = true)
            }
        } else finish()
    }

    fun cancelNext() {
        countdownJob?.cancel(); countdownJob = null
        ui.nextCountdown = null
    }

    private fun saveProgress() {
        if (!::player.isInitialized || urls.isEmpty()) return
        val len = player.duration; val t = player.currentPosition
        if (len <= 0 || t <= 0 || player.playbackState == Player.STATE_ENDED) return
        lastSaved = System.currentTimeMillis()
        Store.saveProgress(Progress(currentUrl, title, labelFor(index), detailUrl, t, len, lastSaved))
    }

    // ------------------------------------------------------------------ actions (called by the overlay)

    fun togglePlay() {
        if (ui.error != null) return
        if (player.playbackState == Player.STATE_ENDED) { cancelNext(); player.seekTo(0); player.play(); return }
        if (player.isPlaying) { player.pause(); saveProgress() } else player.play()
    }

    fun seekBy(deltaMs: Long) {
        val len = player.duration
        val from = pendingSeek ?: player.currentPosition
        val target = (from + deltaMs).coerceIn(0, if (len > 0) (len - 2000).coerceAtLeast(0) else Long.MAX_VALUE)
        pendingSeek = target
        ui.seekPreview = target
        handler.removeCallbacks(applySeek)
        handler.postDelayed(applySeek, 650)
    }

    /** Jump to a position (touch: tap / drag on the seek bar). Applied once the finger stops. */
    fun seekTo(positionMs: Long) {
        val len = player.duration
        val target = positionMs.coerceIn(0, if (len > 0) (len - 2000).coerceAtLeast(0) else Long.MAX_VALUE)
        ui.interaction++
        pendingSeek = target
        ui.seekPreview = target
        handler.removeCallbacks(applySeek)
        handler.postDelayed(applySeek, 650)
    }

    fun playNext() { if (ui.hasNext) load(index + 1, fromStart = true) }

    fun retry() {
        ui.error = null
        val pos = player.currentPosition
        player.prepare(); player.seekTo(pos); player.play()
    }

    fun setAudio(id: Int) {
        audioMap.getOrNull(id)?.let { (g, i) ->
            val f = g.getTrackFormat(i)
            f.language?.let { Store.audioLanguage = it }
            wantedAudio = Triple(f.language, f.channelCount, f.label)
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
        }
        ui.audioTrack = id; ui.panel = null
    }

    fun setSub(id: Int) {
        val b = player.trackSelectionParameters.buildUpon()
        val t = textMap.getOrNull(id)
        if (t == null) b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        else b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(t.first.mediaTrackGroup, t.second))
        player.trackSelectionParameters = b.build()
        ui.subTrack = id; ui.panel = null
    }

    /** Media3 has no subtitle offset, so we re-time the downloaded file and reload it. */
    fun shiftSubDelay(deltaMs: Long) {
        val src = extSubOriginal
        if (src == null) { flash("Timing works on added subtitles (online / server)"); return }
        val newDelay = ui.subDelayMs + deltaMs
        ui.subDelayMs = newDelay
        shiftJob?.cancel()
        shiftJob = lifecycleScope.launch {
            delay(400) // wait for the last of several quick presses
            val shifted = runCatching {
                withContext(Dispatchers.IO) { SubShift.shift(src, newDelay, File(Subtitles.dir(this@PlayerActivity), "shift_${System.nanoTime()}.${src.extension}")) }
            }.getOrElse { flash("Couldn't adjust the subtitle timing"); return@launch }
            Subtitles.dir(this@PlayerActivity).listFiles()?.filter { it.name.startsWith("shift_") && it != shifted }?.forEach { it.delete() }
            prepare(shifted, player.currentPosition.coerceAtLeast(0), player.playWhenReady)
        }
    }

    fun setSubScale(scale: Int) {
        ui.subScale = scale
        Store.subtitleScale = scale
        applySubScale()
    }

    private fun applySubScale() {
        view.subtitleView?.setFractionalTextSize(0.0533f * ui.subScale / 100f)
    }

    fun setRate(r: Float) { player.setPlaybackSpeed(r); ui.rate = r; ui.panel = null }

    fun setScale(s: Int) { view.resizeMode = s; ui.scale = s; ui.panel = null }

    fun searchSubtitles() {
        val q = ui.subQuery.trim().ifEmpty { title }
        Store.subtitleLanguages = ui.subLangs
        ui.subSearching = true
        ui.subResults = null
        val ep = Titles.episode(names[index])
        lifecycleScope.launch {
            ui.subResults = runCatching {
                Subtitles.search(q, ui.subLangs, currentUrl, ep?.first, ep?.second)
            }.getOrElse { flash("Subtitle search failed — check internet"); emptyList() }
            ui.subSearching = false
        }
    }

    fun downloadSubtitle(r: SubResult) {
        ui.subLoadingId = r.id
        lifecycleScope.launch {
            runCatching { Subtitles.download(this@PlayerActivity, r) }
                .onSuccess { attachSubtitle(it); ui.panel = null }
                .onFailure { flash("Couldn't download that subtitle") }
            ui.subLoadingId = null
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) fullScreen(intoCutout = true) // bars can come back after a dialog or the swipe
    }

    /** Pinch on a phone: spread = fill the screen (crop edges), pinch together = whole picture. */
    fun pinchScale(fill: Boolean) {
        val s = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        if (s != ui.scale) { setScale(s); flash(if (fill) "Zoom: fill screen" else "Fit: whole picture") }
    }

    fun flash(msg: String) {
        messageJob?.cancel()
        ui.message = msg
        messageJob = lifecycleScope.launch { delay(2500); ui.message = null }
    }

    fun showControls() { ui.controls = true; ui.interaction++ }

    // ------------------------------------------------------------------ remote control keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            ui.interaction++
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePlay(); showControls(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); showControls(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { playNext(); return true }
                KeyEvent.KEYCODE_CAPTIONS -> { showControls(); ui.panel = Panel.Subtitles; return true }
            }
            val idle = !ui.controls && ui.panel == null && ui.nextCountdown == null && ui.error == null
            if (idle) {
                val step = 10_000L * (1 + event.repeatCount / 6).coerceAtMost(6)
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        togglePlay(); showControls(); return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-step); return true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(step); return true }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> { showControls(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

/** Shifts SRT / VTT / ASS timestamps by a fixed offset. */
object SubShift {
    private val srt = Regex("""(?:(\d{1,2}):)?(\d{2}):(\d{2})[,.](\d{3})""")
    private val ass = Regex("""(?<=,)(\d):(\d{2}):(\d{2})\.(\d{2})(?=,)""")

    fun shift(src: File, deltaMs: Long, out: File): File {
        val text = src.readText()
        val result = if (src.extension.lowercase() in setOf("ass", "ssa")) {
            text.lines().joinToString("\n") { line ->
                if (!line.startsWith("Dialogue:")) line else ass.replace(line) { m ->
                    val (h, mi, s, cs) = m.destructured
                    fmtAss(h.toLong() * 3600000 + mi.toLong() * 60000 + s.toLong() * 1000 + cs.toLong() * 10 + deltaMs)
                }
            }
        } else srt.replace(text) { m ->
            val (h, mi, sec, ms) = m.destructured
            val sep = if (m.value.contains(',')) ',' else '.'
            val t = (h.ifEmpty { "0" }.toLong() * 3600000 + mi.toLong() * 60000 + sec.toLong() * 1000 + ms.toLong() + deltaMs).coerceAtLeast(0)
            if (h.isEmpty() && t < 3600000) "%02d:%02d%c%03d".format(t / 60000 % 60, t / 1000 % 60, sep, t % 1000)
            else fmtSrt(t, sep)
        }
        out.writeText(result)
        return out
    }

    private fun fmtSrt(t0: Long, sep: Char): String {
        val t = t0.coerceAtLeast(0)
        return "%02d:%02d:%02d%c%03d".format(t / 3600000, t / 60000 % 60, t / 1000 % 60, sep, t % 1000)
    }

    private fun fmtAss(t0: Long): String {
        val t = t0.coerceAtLeast(0)
        return "%d:%02d:%02d.%02d".format(t / 3600000, t / 60000 % 60, t / 1000 % 60, t % 1000 / 10)
    }
}
