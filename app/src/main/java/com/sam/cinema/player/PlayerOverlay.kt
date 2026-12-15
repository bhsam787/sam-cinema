package com.sam.cinema.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.sam.cinema.data.Subtitles
import com.sam.cinema.data.Titles
import com.sam.cinema.ui.C
import com.sam.cinema.ui.Glyphs
import com.sam.cinema.ui.Pill
import com.sam.cinema.ui.onPinch
import com.sam.cinema.ui.onTap
import com.sam.cinema.ui.remoteFriendlyTextField
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
fun PlayerOverlay(ui: PlayerUi, a: PlayerActivity) {
    // Auto-hide the controls after 8 s without a key press (unless paused or a panel is open).
    LaunchedEffect(ui.controls, ui.interaction, ui.panel, ui.playing) {
        if (ui.controls && ui.panel == null && ui.playing) { delay(8000); ui.controls = false }
    }

    // Touch (phones): tap = show / hide controls (or close a panel), double-tap the left / right
    // third = -10 s / +10 s, double-tap the middle = pause / play, pinch = zoom to fill / fit.
    // Buttons handle their own taps.
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        detectTapGestures(
            onTap = {
                when {
                    ui.panel != null -> ui.panel = null
                    ui.controls -> ui.controls = false
                    else -> a.showControls()
                }
            },
            onDoubleTap = { p ->
                ui.interaction++
                when {
                    p.x < size.width / 3f -> a.seekBy(-10_000)
                    p.x > size.width * 2f / 3f -> a.seekBy(10_000)
                    else -> a.togglePlay()
                }
            },
        )
    }.onPinch { a.pinchScale(it) }) {
        if (ui.buffering && ui.error == null) Spinner(Modifier.align(Alignment.Center))

        ui.error?.let { err ->
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(16.dp)).background(Color(0xE6141418)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text(err, color = C.text, fontSize = 18.sp)
                val f = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("Try again", { a.retry() }, primary = true, modifier = Modifier.focusRequester(f))
                    Pill("Back", { a.finish() })
                }
            }
        }

        // Seek preview while skipping with ◀ ▶ without the full controls
        val preview = ui.seekPreview
        if (preview != null && !ui.controls) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(horizontal = 48.dp, vertical = 28.dp)) {
                SeekBar(ui, a, focusable = false)
            }
        }

        AnimatedVisibility(ui.controls && ui.panel == null, enter = fadeIn(), exit = fadeOut()) {
            Controls(ui, a)
        }

        AnimatedVisibility(
            ui.panel != null, modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it } + fadeIn(), exit = slideOutHorizontally { it } + fadeOut(),
        ) {
            SidePanel(ui, a)
        }

        ui.nextCountdown?.let { s -> NextUp(ui, a, s, Modifier.align(Alignment.BottomEnd)) }

        ui.message?.let {
            Text(
                it, color = Color.White, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 32.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xCC1E1E24)).padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun Spinner(modifier: Modifier) {
    var dots by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(350); dots = (dots + 1) % 4 } }
    Text(
        "Loading" + ".".repeat(dots), color = Color.White, fontSize = 18.sp,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 24.dp, vertical = 12.dp),
    )
}

@Composable
private fun Controls(ui: PlayerUi, a: PlayerActivity) {
    // Phones are narrower than a TV (TVs are ~960 dp wide): smaller margins, and no −10s / +10s
    // buttons there (double-tap left / right does that), so the row still fits.
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 900
    val side = if (compact) 20.dp else 48.dp
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    Box(Modifier.fillMaxSize()) {
        // top: title
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                .padding(start = side, end = side, top = 28.dp, bottom = 40.dp)
        ) {
            Text(ui.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (ui.label.isNotEmpty()) Text(ui.label, color = C.dim, fontSize = 16.sp)
        }
        // bottom: seek bar + buttons
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                .padding(start = side, end = side, top = 60.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SeekBar(ui, a, focusable = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RoundButton(if (ui.playing) Glyphs.Pause else Icons.Filled.PlayArrow, { a.togglePlay() }, Modifier.focusRequester(playFocus))
                if (!compact) {
                    TextButton("−10s") { a.seekBy(-10_000) }
                    TextButton("+10s") { a.seekBy(10_000) }
                }
                if (ui.hasNext) Pill("Next episode", { a.playNext() }, icon = Glyphs.SkipNext)
                Spacer(Modifier.weight(1f))
                Pill("Audio", { ui.panel = Panel.Audio }, icon = Glyphs.Audio)
                Pill("Subtitles", { ui.panel = Panel.Subtitles }, icon = Glyphs.Subtitles)
                Pill(if (ui.rate == 1f) "Speed" else "${ui.rate}x", { ui.panel = Panel.Speed })
                Pill("Picture", { ui.panel = Panel.Picture }, icon = Icons.Filled.Settings)
            }
        }
    }
}

@Composable
private fun SeekBar(ui: PlayerUi, a: PlayerActivity, focusable: Boolean) {
    var focused by remember { mutableStateOf(false) }
    val shown = ui.seekPreview ?: ui.time
    val frac = if (ui.length > 0) (shown.toFloat() / ui.length).coerceIn(0f, 1f) else 0f
    val endsAt = remember(ui.time / 30000, ui.length, ui.rate) {
        if (ui.length > 0) DateFormat.getTimeInstance(DateFormat.SHORT)
            .format(Date(System.currentTimeMillis() + ((ui.length - ui.time) / ui.rate).toLong())) else ""
    }
    var mod = Modifier.fillMaxWidth()
    if (focusable) mod = mod
        .onFocusChanged { focused = it.isFocused }
        .onKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (ev.key) {
                Key.DirectionLeft -> { a.seekBy(-10_000); true }
                Key.DirectionRight -> { a.seekBy(10_000); true }
                Key.DirectionCenter, Key.Enter -> { a.togglePlay(); true }
                else -> false
            }
        }
        .focusable()
        // Touch: tap or drag along the bar to seek (applied when the finger stops, like ◀ ▶).
        .pointerInput(Unit) {
            detectTapGestures { p -> if (ui.length > 0) a.seekTo((p.x / size.width * ui.length).toLong()) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures { change, _ ->
                change.consume()
                if (ui.length > 0) a.seekTo((change.position.x / size.width * ui.length).toLong())
            }
        }
    Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().height(if (focused) 8.dp else 5.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x55FFFFFF))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(C.accent))
        }
        Row {
            Text(Titles.formatTime(shown), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (focused) Text("◀ ▶ to seek", color = C.dim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(
                if (ui.length > 0) "-${Titles.formatTime(ui.length - shown)}  ·  Ends at $endsAt" else "",
                color = C.dim, fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick, modifier = modifier.size(52.dp).onTap(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
    ) { Icon(icon, null, Modifier.align(Alignment.Center).size(28.dp)) }
}

@Composable
private fun TextButton(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = Modifier.height(44.dp).onTap(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x33FFFFFF), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
    ) { Text(text, Modifier.align(Alignment.Center).padding(horizontal = 16.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun NextUp(ui: PlayerUi, a: PlayerActivity, seconds: Int, modifier: Modifier) {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { f.requestFocus() } }
    Column(
        modifier.padding(48.dp).width(360.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEE17171C)).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Up next in $seconds", color = C.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(ui.nextLabel, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Play now", { a.playNext() }, icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.focusRequester(f))
            Pill("Cancel", { a.cancelNext(); a.finish() })
        }
    }
}

// ---------------------------------------------------------------- side panels

@Composable
private fun SidePanel(ui: PlayerUi, a: PlayerActivity) {
    val f = remember { FocusRequester() }
    Column(
        Modifier.fillMaxHeight().width(if (ui.panel == Panel.Online) 520.dp else 380.dp)
            .background(Color(0xF2111115)).padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        when (ui.panel) {
            Panel.Audio -> {
                Header("Audio")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ui.audioTracks.isEmpty()) item { Text("No audio tracks reported yet.", color = C.dim) }
                    val target = ui.audioTracks.firstOrNull { it.id == ui.audioTrack } ?: ui.audioTracks.firstOrNull()
                    items(ui.audioTracks, key = { it.id }) { t ->
                        Option(t.name, t.id == ui.audioTrack, { a.setAudio(t.id) }, if (t == target) f else null)
                    }
                }
            }
            Panel.Subtitles -> {
                Header("Subtitles")
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Option("Search online…", false, { ui.panel = Panel.Online }, f, icon = Icons.Filled.Search, accent = true) }
                    item { Option("Off", ui.subTrack == -1, { a.setSub(-1) }) }
                    items(ui.subTracks, key = { it.id }) { t -> Option(t.name, t.id == ui.subTrack, { a.setSub(t.id) }) }
                    item { SectionLabel("Timing  (${if (ui.subDelayMs >= 0) "+" else ""}${"%.1f".format(ui.subDelayMs / 1000.0)} s)") }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill("−0.5s", { a.shiftSubDelay(-500) })
                            Pill("+0.5s", { a.shiftSubDelay(500) })
                            Pill("Reset", { a.shiftSubDelay(-ui.subDelayMs) })
                        }
                    }
                    item { SectionLabel("Size") }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(PlayerActivity.SUB_SIZES) { (v, label) -> Pill(label, { a.setSubScale(v) }, selected = ui.subScale == v) }
                        }
                    }
                }
            }
            Panel.Online -> OnlineSubtitles(ui, a, f)
            Panel.Speed -> {
                Header("Playback speed")
                PlayerActivity.SPEEDS.forEach { s ->
                    Option(if (s == 1f) "Normal" else "${s}x", ui.rate == s, { a.setRate(s) }, if (ui.rate == s) f else null)
                }
            }
            Panel.Picture -> {
                Header("Picture size")
                PlayerActivity.SCALES.forEach { (s, label) ->
                    Option(label, ui.scale == s, { a.setScale(s) }, if (ui.scale == s) f else null)
                }
            }
            null -> {}
        }
    }
    LaunchedEffect(ui.panel) { delay(80); runCatching { f.requestFocus() } }
}

@Composable
private fun OnlineSubtitles(ui: PlayerUi, a: PlayerActivity, f: FocusRequester) {
    val keyboard = LocalSoftwareKeyboardController.current
    var fieldFocused by remember { mutableStateOf(false) }
    val firstResult = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (ui.subResults == null && !ui.subSearching) a.searchSubtitles() }
    LaunchedEffect(ui.subResults) {
        if (!ui.subResults.isNullOrEmpty()) { delay(150); runCatching { firstResult.requestFocus() } }
    }

    Header("Find subtitles online")
    Text("From OpenSubtitles · no login · removed when you close the video", color = C.faint, fontSize = 12.sp)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
        items(Subtitles.languages) { (code, name) ->
            val on = code in ui.subLangs
            Pill(name, {
                ui.subLangs = if (on) (ui.subLangs - code).ifEmpty { listOf("eng") } else ui.subLangs + code
            }, selected = on, modifier = if (code == "eng") Modifier.focusRequester(f) else Modifier)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(C.surface)
                .border(2.dp, if (fieldFocused) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            BasicTextField(
                value = ui.subQuery, onValueChange = { ui.subQuery = it }, singleLine = true,
                textStyle = TextStyle(color = C.text, fontSize = 16.sp), cursorBrush = SolidColor(C.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); a.searchSubtitles() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { fieldFocused = it.isFocused }.remoteFriendlyTextField(),
            )
        }
        Pill("Search", { a.searchSubtitles() }, icon = Icons.Filled.Search, primary = true)
    }
    Spacer(Modifier.height(8.dp))
    when {
        ui.subSearching -> Text("Searching…", color = C.dim)
        ui.subResults?.isEmpty() == true -> Text("Nothing found. Try another language or edit the name.", color = C.dim)
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(ui.subResults.orEmpty(), key = { it.id }) { r ->
            val shape = RoundedCornerShape(10.dp)
            Surface(
                onClick = { a.downloadSubtitle(r) },
                modifier = Modifier.fillMaxWidth().onTap({ a.downloadSubtitle(r) })
                    .let { if (r == ui.subResults?.firstOrNull()) it.focusRequester(firstResult) else it },
                shape = ClickableSurfaceDefaults.shape(shape),
                colors = ClickableSurfaceDefaults.colors(containerColor = Color(0x14FFFFFF), focusedContainerColor = C.surfaceHi, contentColor = C.text, focusedContentColor = Color.White),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape)),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(r.fileName, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (r.exactMatch) Text("★ Matched by file", color = C.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(r.language, color = C.dim, fontSize = 12.sp)
                        Text("${r.downloads} downloads", color = C.faint, fontSize = 12.sp)
                        if (ui.subLoadingId == r.id) Text("Adding…", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(text, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = C.dim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

@Composable
private fun Option(
    text: String, selected: Boolean, onClick: () -> Unit, focus: FocusRequester? = null,
    icon: ImageVector? = null, accent: Boolean = false,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().onTap(onClick).let { if (focus != null) it.focusRequester(focus) else it },
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (accent) Color(0x33FF4D5A) else Color.Transparent, contentColor = C.text,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(30.dp)) {
                if (selected) Icon(Icons.Filled.Check, null, Modifier.size(20.dp))
                else if (icon != null) Icon(icon, null, Modifier.size(20.dp))
            }
            Text(text, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
