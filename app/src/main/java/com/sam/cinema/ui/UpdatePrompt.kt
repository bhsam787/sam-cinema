package com.sam.cinema.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.sam.cinema.data.Updater
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

private sealed interface Step {
    data object Offer : Step
    data class Downloading(val progress: Float) : Step
    data object NeedPermission : Step
    data object Installing : Step
    data class Failed(val message: String) : Step
}

/** Shared by the home screen's "Updates" button and [UpdatePrompt]. */
object UpdateUi {
    /** A newer version to offer; the update screen is open while this is set. */
    var release by mutableStateOf<Updater.Release?>(null)
    /** Answer to a manual check ("You have the latest version…"). */
    var notice by mutableStateOf<String?>(null)
    var checking by mutableStateOf(false)
        private set

    /** The "Updates" button: always answers, even when there is nothing new. */
    suspend fun checkNow(ctx: android.content.Context) {
        if (checking) return
        checking = true
        try {
            val latest = runCatching { Updater.latest() }.getOrNull()
            when {
                latest == null -> notice = "Couldn't check for updates.\nCheck the TV's internet connection and try again."
                latest.versionCode > Updater.installedVersionCode(ctx) -> release = latest
                else -> notice = "You have the latest version (Sam Cinema ${Updater.installedVersionName(ctx)})."
            }
        } finally {
            checking = false
        }
    }
}

/**
 * Checks GitHub once when the app starts and, if there is a newer version, offers it:
 * Update now → download → Android's own "Install" screen. "Later" hides it until next start
 * (or until the home screen's "Updates" button is pressed).
 */
@Composable
fun UpdatePrompt() {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(3_000) // let the home screen load first
        if (UpdateUi.release == null) Updater.check(ctx)?.let { UpdateUi.release = it }
    }
    UpdateUi.notice?.let { msg -> NoticeDialog(msg) { UpdateUi.notice = null } }
    val r = UpdateUi.release ?: return
    androidx.compose.runtime.key(r.versionCode) { UpdateDialog(r) }
}

@Composable
private fun UpdateDialog(r: Updater.Release) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Offer) }
    var apk by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun dismiss() {
        job?.cancel()
        Updater.cleanup(ctx)
        UpdateUi.release = null
    }

    fun installOrAsk(file: File) {
        if (Updater.canInstall(ctx)) {
            step = Step.Installing
            runCatching { Updater.install(ctx, file) }
                .onFailure { step = Step.Failed("This TV couldn't open the installer.") }
        } else {
            step = Step.NeedPermission
            Updater.openInstallPermission(ctx)
        }
    }

    fun start() {
        job = scope.launch {
            step = Step.Downloading(0f)
            runCatching { Updater.download(ctx, r) { p -> step = Step.Downloading(p) } }
                .onSuccess { apk = it; installOrAsk(it) }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    step = Step.Failed(e.message?.takeIf { it.startsWith("The download") }
                        ?: "Couldn't download the update. Check the TV's internet connection.")
                }
        }
    }

    Dialog(onDismissRequest = ::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(620.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Update available", color = C.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("Sam Cinema ${r.versionName}", color = C.text, fontSize = 26.sp, fontWeight = FontWeight.Bold)

            when (val s = step) {
                Step.Offer -> {
                    if (r.notes.isNotBlank()) Notes(r.notes)
                    Buttons(
                        primary = "Update now" to ::start,
                        secondary = "Later" to ::dismiss,
                    )
                }
                is Step.Downloading -> {
                    Text(
                        if (s.progress < 0) "Downloading…" else "Downloading… ${(s.progress * 100).toInt()}%",
                        color = C.dim, fontSize = 16.sp,
                    )
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                        Box(
                            Modifier.fillMaxWidth(s.progress.coerceIn(0.02f, 1f)).height(6.dp)
                                .clip(RoundedCornerShape(3.dp)).background(C.accent)
                        )
                    }
                    Buttons(primary = "Cancel" to ::dismiss)
                }
                Step.NeedPermission -> {
                    Text(
                        "One-time step: allow Sam Cinema to install updates.\n" +
                            "Turn ON \"Sam Cinema\" (or \"Allow from this source\") on the screen that opened, " +
                            "press Back, then choose Install.\n\n" +
                            "If no screen opened: Settings → Apps → Security & restrictions → " +
                            "Unknown sources → Sam Cinema.",
                        color = C.dim, fontSize = 15.sp,
                    )
                    Buttons(
                        primary = "Install" to { apk?.let(::installOrAsk) ?: start() },
                        secondary = "Later" to ::dismiss,
                    )
                }
                Step.Installing -> {
                    Text(
                        "Choose \"Install\" on the next screen. Sam Cinema will close and update; " +
                            "your Recently Watched and My List are kept.",
                        color = C.dim, fontSize = 15.sp,
                    )
                    Buttons(
                        primary = "Install" to { apk?.let(::installOrAsk) ?: start() },
                        secondary = "Later" to ::dismiss,
                    )
                }
                is Step.Failed -> {
                    Text(s.message, color = C.dim, fontSize = 15.sp)
                    Buttons(primary = "Try again" to ::start, secondary = "Later" to ::dismiss)
                }
            }
        }
    }
}

@Composable
private fun NoticeDialog(message: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.width(560.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Updates", color = C.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(message, color = C.text, fontSize = 18.sp, lineHeight = 26.sp)
            Buttons(primary = "OK" to onClose)
        }
    }
}

@Composable
private fun Notes(notes: String) {
    val clean = remember(notes) {
        notes.lines().map { it.trim().replace("**", "").replace(Regex("^[-*]\\s+"), "•  ") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }.joinToString("\n")
    }
    Text(
        clean, color = C.dim, fontSize = 15.sp, lineHeight = 22.sp,
        modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
    )
}

@Composable
private fun Buttons(primary: Pair<String, () -> Unit>, secondary: Pair<String, () -> Unit>? = null) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(primary.first) { runCatching { focus.requestFocus() } }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Pill(primary.first, primary.second, Modifier.focusRequester(focus), primary = true)
        secondary?.let { (label, action) -> Pill(label, action) }
    }
}
