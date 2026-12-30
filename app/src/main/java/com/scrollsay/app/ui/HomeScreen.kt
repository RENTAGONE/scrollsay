package com.scrollsay.app.ui

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scrollsay.app.accessibility.AppProfiles
import com.scrollsay.app.accessibility.ScrollSayAccessibilityService
import com.scrollsay.app.core.CustomAction
import com.scrollsay.app.core.CustomCommand
import com.scrollsay.app.core.LogEntry
import com.scrollsay.app.core.LogKind
import com.scrollsay.app.core.ScrollSaySettings
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.core.VoiceControl
import com.scrollsay.app.core.VoiceMode
import com.scrollsay.app.ui.theme.Bowlby
import com.scrollsay.app.ui.theme.SSButter
import com.scrollsay.app.ui.theme.SSCobalt
import com.scrollsay.app.ui.theme.SSInk
import com.scrollsay.app.ui.theme.SSInkMuted
import com.scrollsay.app.ui.theme.SSMint
import com.scrollsay.app.ui.theme.SSPaper
import com.scrollsay.app.ui.theme.SSTomato
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class SetupStepId { MIC, ACCESSIBILITY, OVERLAY, NOTIFICATIONS }

private data class SetupStep(
    val number: Int,
    val title: String,
    val body: String,
    val granted: Boolean,
    val actionLabel: String,
    val id: SetupStepId,
)

private data class PermissionSnapshot(
    val mic: Boolean,
    val accessibility: Boolean,
    val overlay: Boolean,
    val notifications: Boolean,
) {
    val allGranted: Boolean get() = mic && accessibility && overlay && notifications
    val missingCount: Int get() = listOf(mic, accessibility, overlay, notifications).count { !it }
}

private data class CheatItem(val phrase: String, val meaning: String)

private data class AppTileInfo(val name: String, val mode: String, val initial: String, val accent: Color)

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var permissionTick by remember { mutableIntStateOf(0) }
    var hint by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissions = remember(permissionTick) { readPermissions(context) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionTick++
    }

    val voiceRunning by ScrollSayState.voiceRunning.collectAsStateWithLifecycle()
    val paused by ScrollSayState.paused.collectAsStateWithLifecycle()
    val inSupportedApp by ScrollSayState.inSupportedApp.collectAsStateWithLifecycle()
    val foregroundPackage by ScrollSayState.foregroundPackage.collectAsStateWithLifecycle()
    val shareFlowActive by ScrollSayState.shareFlowActive.collectAsStateWithLifecycle()
    val voiceMode by ScrollSayState.voiceMode.collectAsStateWithLifecycle()
    val settings by ScrollSayState.settings.collectAsStateWithLifecycle()
    val customCommands by ScrollSayState.customCommands.collectAsStateWithLifecycle()
    val speechEngine by ScrollSayState.speechEngine.collectAsStateWithLifecycle()
    val logs by ScrollSayState.logs.collectAsStateWithLifecycle()

    LaunchedEffect(permissions.allGranted) {
        if (permissions.allGranted) hint = null
    }

    val foregroundProfile = AppProfiles.forPackage(foregroundPackage)
    val onAir = voiceRunning && !paused && (inSupportedApp || shareFlowActive)
    val topLabel = when {
        !voiceRunning || paused -> "OFF AIR"
        onAir -> "ON AIR"
        else -> "READY"
    }

    val statusTitle = when {
        !voiceRunning -> "Voice control is off"
        paused -> "Paused"
        shareFlowActive && voiceMode == VoiceMode.SHARE_MESSAGE -> "Say your message"
        shareFlowActive -> "Picking who gets it"
        inSupportedApp && foregroundProfile != null -> "Listening in ${foregroundProfile.displayName}"
        else -> "Standing by"
    }
    val statusDetail = when {
        !voiceRunning -> "Tap the mic to start. Then open Instagram, YouTube or TikTok."
        paused -> "Tap Resume in the notification to keep going, or stop here."
        shareFlowActive && voiceMode == VoiceMode.SHARE_MESSAGE -> "Speak your note, then say Send."
        shareFlowActive -> "Say the number on the person, or say Cancel."
        inSupportedApp && foregroundProfile != null -> "Try: S, see comments, like or share."
        else -> "Open Instagram, YouTube or TikTok. Listening starts by itself there."
    }

    val actionLabel = when {
        voiceRunning -> "Stop voice control"
        !permissions.allGranted -> "Finish setup"
        else -> "Start voice control"
    }

    val onMainClick: () -> Unit = {
        if (voiceRunning) {
            VoiceControl.stop(context)
            hint = null
        } else if (!permissions.allGranted) {
            val steps = permissions.missingCount
            hint = "Finish setup first. $steps step${if (steps == 1) "" else "s"} left."
            scope.launch { listState.animateScrollToItem(1) }
        } else {
            runCatching { VoiceControl.start(context) }
                .onSuccess { hint = null }
                .onFailure { hint = "Android did not start voice control. Try again from this screen." }
        }
    }

    val onStepAction: (SetupStepId) -> Unit = { step ->
        when (step) {
            SetupStepId.MIC -> permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            SetupStepId.NOTIFICATIONS -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            }
            SetupStepId.ACCESSIBILITY -> {
                openSettingsSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            SetupStepId.OVERLAY -> openOverlaySettings(context)
        }
    }

    val setupSteps = listOf(
        SetupStep(
            number = 1,
            title = "Microphone",
            body = "Hears short commands like “S”, “comments” and “like”.",
            granted = permissions.mic,
            actionLabel = "Allow mic",
            id = SetupStepId.MIC,
        ),
        SetupStep(
            number = 2,
            title = "Accessibility",
            body = "Reads on-screen buttons and taps them for you. Turn on ScrollSay voice control in Settings.",
            granted = permissions.accessibility,
            actionLabel = "Open settings",
            id = SetupStepId.ACCESSIBILITY,
        ),
        SetupStep(
            number = 3,
            title = "Display over other apps",
            body = "Draws the listening pill and the numbered badges on the share sheet.",
            granted = permissions.overlay,
            actionLabel = "Allow overlay",
            id = SetupStepId.OVERLAY,
        ),
        SetupStep(
            number = 4,
            title = "Notifications",
            body = "Shows Pause, Resume and Stop at the top of your screen, and from the lock screen.",
            granted = permissions.notifications,
            actionLabel = "Allow",
            id = SetupStepId.NOTIFICATIONS,
        ),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SSButter)
            .statusBarsPadding(),
    ) {
        TopBar(label = topLabel, onAir = onAir)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "hero") {
                HeroCard(
                    statusTitle = statusTitle,
                    statusDetail = statusDetail,
                    reelsActive = voiceRunning && !paused,
                    actionLabel = actionLabel,
                    onMainClick = onMainClick,
                    hint = hint,
                )
            }
            item(key = "setup") {
                SetupCard(steps = setupSteps, onAction = onStepAction)
            }
            item(key = "cheat") {
                CheatSheetCard()
            }
            item(key = "custom") {
                CustomCommandsCard(commands = customCommands)
            }
            item(key = "apps") {
                SupportedAppsCard()
            }
            item(key = "tune") {
                TuneCard(settings = settings, speechEngine = speechEngine, permissionTick = permissionTick)
            }
            item(key = "activity") {
                ActivityCard(logs = logs)
            }
            item(key = "footer") {
                FooterNote()
            }
        }
    }
}

// ------------------------------------------------------------------ top bar

@Composable
private fun TopBar(label: String, onAir: Boolean) {
    val ready = label == "READY"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(SSTomato)
                    .border(1.6.dp, SSInk, CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "ScrollSay",
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                color = SSInk,
            )
        }
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (onAir) SSInk else SSButter)
                .border(1.6.dp, SSInk, RoundedCornerShape(50))
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            onAir -> SSTomato
                            ready -> SSCobalt
                            else -> SSInk.copy(alpha = 0.32f)
                        }
                    ),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                color = if (onAir) SSButter else SSInk.copy(alpha = if (ready) 1f else 0.6f),
            )
        }
    }
}

// --------------------------------------------------------------------- hero

@Composable
private fun HeroCard(
    statusTitle: String,
    statusDetail: String,
    reelsActive: Boolean,
    actionLabel: String,
    onMainClick: () -> Unit,
    hint: String?,
) {
    HardCard(
        background = SSCobalt,
        borderColor = SSInk,
        shadowOffset = 6.dp,
        radius = 30.dp,
        contentPadding = 20.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(SSTomato)
                    .border(1.6.dp, SSInk, RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "VOICE REMOTE",
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.1.sp),
                    color = SSPaper,
                )
            }
            TapeReels(
                active = reelsActive,
                modifier = Modifier.size(width = 122.dp, height = 76.dp),
            )
        }

        Spacer(Modifier.height(2.dp))
        Text(
            text = "Hands off.\nReels on.",
            style = androidx.compose.material3.MaterialTheme.typography.displayLarge.copy(
                fontSize = 38.sp,
                lineHeight = 38.sp,
            ),
            color = SSPaper,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Control Instagram, YouTube and TikTok with your voice. Say “S” to move on, then keep your hands where they are.",
            style = androidx.compose.material3.MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = SSPaper.copy(alpha = 0.93f),
        )

        if (hint != null) {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SSInk)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    text = hint,
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                    color = SSButter,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MainMicButton(
                stopping = actionLabel == "Stop voice control",
                label = actionLabel,
                onClick = onMainClick,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = statusTitle,
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                    color = SSPaper,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = statusDetail,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = SSPaper.copy(alpha = 0.86f),
                )
            }
        }
    }
}

@Composable
private fun MainMicButton(stopping: Boolean, label: String, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .offset(x = 3.dp, y = 3.dp)
                .clip(CircleShape)
                .background(SSInk),
        )
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(if (stopping) SSTomato else SSButter)
                .border(2.dp, SSInk, CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (stopping) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = null,
                tint = if (stopping) SSPaper else SSInk,
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

@Composable
private fun TapeReels(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "tape reels")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "reel spin",
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = h * 0.33f
        val cy = h * 0.39f
        val left = Offset(w * 0.27f, cy)
        val right = Offset(w * 0.73f, cy)

        val tape = Path().apply {
            moveTo(left.x, left.y + r * 0.92f)
            cubicTo(
                left.x + w * 0.06f, h * 1.03f,
                right.x - w * 0.06f, h * 1.03f,
                right.x, right.y + r * 0.92f,
            )
        }
        drawPath(
            path = tape,
            color = SSButter,
            style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        listOf(left, right).forEach { center ->
            drawCircle(
                color = SSInk.copy(alpha = 0.55f),
                radius = r + 2.2.dp.toPx(),
                center = Offset(center.x, center.y + 2.5.dp.toPx()),
            )
            drawCircle(color = SSButter, radius = r, center = center)
            drawCircle(color = SSCobalt, radius = r * 0.55f, center = center)
            rotate(degrees = if (active) spin else 0f, pivot = center) {
                drawCircle(color = SSTomato, radius = r * 0.17f, center = center)
                for (i in 0 until 3) {
                    val angle = (i * 120f + 30f) * (PI / 180.0)
                    val hole = Offset(
                        center.x + cos(angle).toFloat() * r * 0.36f,
                        center.y + sin(angle).toFloat() * r * 0.36f,
                    )
                    drawCircle(color = SSButter, radius = r * 0.10f, center = hole)
                }
            }
        }
    }
}

// ------------------------------------------------------------------- setup

@Composable
private fun SetupCard(steps: List<SetupStep>, onAction: (SetupStepId) -> Unit) {
    val done = steps.count { it.granted }
    HardCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Get set up",
                    style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                    color = SSInk,
                )
                Text(
                    text = "Four switches. About a minute.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = SSInkMuted,
                )
            }
            PillTag(text = "$done / ${steps.size}", background = SSButter)
        }
        Spacer(Modifier.height(6.dp))
        steps.forEachIndexed { index, step ->
            SetupRow(step = step, onAction = onAction)
            if (index != steps.lastIndex) {
                HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
            }
        }
        if (done == steps.size) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(SSMint)
                    .border(1.6.dp, SSInk, RoundedCornerShape(16.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = SSInk,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "All set. Start voice control above.",
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = SSInk,
                )
            }
        }
    }
}

@Composable
private fun SetupRow(step: SetupStep, onAction: (SetupStepId) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (step.granted) SSMint else SSButter)
                .border(1.6.dp, SSInk, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (step.granted) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Ready",
                    tint = SSInk,
                    modifier = Modifier.size(19.dp),
                )
            } else {
                Text(
                    text = step.number.toString(),
                    style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                    color = SSInk,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = step.title,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = SSInk,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = step.body,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = SSInkMuted,
            )
            Spacer(Modifier.height(8.dp))
            if (step.granted) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SSMint)
                        .border(1.5.dp, SSInk, RoundedCornerShape(50))
                        .padding(horizontal = 13.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "Ready",
                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = SSInk,
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SSInk)
                        .clickable(role = Role.Button) { onAction(step.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = step.actionLabel,
                        style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = SSButter,
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------- cheat sheet

@Composable
private fun CheatSheetCard() {
    val items = remember {
        listOf(
            CheatItem("S / scroll", "Go to the next reel. Also: down"),
            CheatItem("Next 3", "Jump 3 reels. Also: scroll 3 times, down 3"),
            CheatItem("Previous / up", "Go back one reel. Also: scroll up, up 3"),
            CheatItem("Reels / Chat", "Open Reels or Chats. Also: home, search"),
            CheatItem("Comments", "Open the comments"),
            CheatItem("Scroll comments", "Move down the comments. Say comments down to go back"),
            CheatItem("Reply 2", "Reply to the second visible Reply button"),
            CheatItem("Like / Unlike", "Like the reel or remove your like"),
            CheatItem("Save / Unsave", "Save it or remove it from saved"),
            CheatItem("Repost", "Repost it. Say unrepost to remove it"),
            CheatItem("Comment", "Open the comment box and speak your comment"),
            CheatItem("Reply", "Reply to the first comment on screen"),
            CheatItem("Open replies", "Open a visible reply thread"),
            CheatItem("Share", "Number the people and apps you can share with"),
            CheatItem("3 or third", "Pick choice number 3"),
            CheatItem("Your message", "Speak your note or comment. Say question mark, cry and more for emoji"),
            CheatItem("Send", "Send a share, comment or reply. Also: post, reply"),
            CheatItem("Cancel", "Stop the current share or comment flow"),
            CheatItem("Pause / Play", "Pause or resume the video"),
            CheatItem("Volume up / down", "Change media volume. Also: louder, quieter"),
            CheatItem("Brightness up / down", "Change screen brightness. Allow Modify system settings first"),
            CheatItem("2x speed", "Hold for 2x on videos that support it. Say normal speed to stop"),
            CheatItem("Off / Start", "Say off to sleep. Say start, wake up or restart to listen again"),
        )
    }
    HardCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Say this",
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                color = SSInk,
            )
            PillTag(text = "English (US)", background = SSInk, foreground = SSButter)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Say S, scroll or scrolls to move on. Say a phrase only once; the mic stays on.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = SSInkMuted,
        )
        Spacer(Modifier.height(6.dp))
        items.forEachIndexed { index, item ->
            CommandRow(item)
            if (index != items.lastIndex) {
                HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
            }
        }
    }
}

@Composable
private fun CommandRow(item: CheatItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(118.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(SSButter)
                .border(1.5.dp, SSInk, RoundedCornerShape(12.dp))
                .padding(horizontal = 9.dp, vertical = 8.dp),
        ) {
            Text(
                text = item.phrase,
                style = TextStyle(
                    fontFamily = Bowlby,
                    fontWeight = FontWeight.Normal,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    color = SSInk,
                ),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = item.meaning,
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            ),
            color = SSInk,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------- custom commands

@Composable
private fun CustomCommandsCard(commands: List<CustomCommand>) {
    var phrase by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(CustomAction.NEXT) }
    var target by remember { mutableStateOf("") }
    var repeat by remember { mutableIntStateOf(1) }
    var message by remember { mutableStateOf<String?>(null) }

    val repeatable = action == CustomAction.NEXT || action == CustomAction.PREVIOUS ||
        action == CustomAction.SCROLL_COMMENTS_UP || action == CustomAction.SCROLL_COMMENTS_DOWN
    val canSave = phrase.isNotBlank() && (action != CustomAction.TAP_TEXT || target.isNotBlank())

    HardCard(background = SSButter) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "My commands",
                    style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                    color = SSInk,
                )
                Text(
                    text = "Pick a phrase. Pick what it does. Then say it in a feed.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = SSInkMuted,
                )
            }
            PillTag(text = "${commands.size} saved", background = SSPaper)
        }
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = phrase,
            onValueChange = { phrase = it.take(40); message = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            label = { Text("Phrase to say") },
            textStyle = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(color = SSInk),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "WHAT IT DOES",
            style = androidx.compose.material3.MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.8.sp),
            color = SSInkMuted,
        )
        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            CustomAction.entries.forEach { option ->
                val selected = option == action
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) SSInk else SSPaper)
                        .border(1.5.dp, SSInk, RoundedCornerShape(50))
                        .clickable(role = Role.Button) {
                            action = option
                            message = null
                        }
                        .padding(horizontal = 11.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = option.label,
                        style = androidx.compose.material3.MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                        color = if (selected) SSButter else SSInk,
                        maxLines = 1,
                    )
                }
            }
        }

        if (action == CustomAction.TAP_TEXT) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = target,
                onValueChange = { target = it.take(60); message = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                label = { Text("Button name on screen") },
                placeholder = { Text("For example: Inbox") },
                textStyle = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(color = SSInk),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "Tap a button by name. Open the app, then say the phrase. Use it for buttons like Inbox, Activity or Messages.",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = SSInkMuted,
            )
        }

        if (repeatable) {
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Repeat",
                    style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                    color = SSInk,
                    modifier = Modifier.padding(end = 8.dp),
                )
                listOf(1, 2, 3, 5, 10).forEach { count ->
                    val selected = repeat == count
                    Box(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) SSInk else SSPaper)
                            .border(1.5.dp, SSInk, RoundedCornerShape(50))
                            .clickable(role = Role.Button) { repeat = count }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = "x$count",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                            color = if (selected) SSButter else SSInk,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(11.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (canSave) SSInk else SSInk.copy(alpha = 0.32f))
                    .clickable(enabled = canSave, role = Role.Button) {
                        val saved = ScrollSayState.saveCustomCommand(
                            phrase = phrase,
                            action = action,
                            repeat = if (repeatable) repeat else 1,
                            target = if (action == CustomAction.TAP_TEXT) target else "",
                        )
                        if (saved == null) {
                            message = "Type a phrase" + if (action == CustomAction.TAP_TEXT) " and a button name." else "."
                        } else {
                            message = "Saved “${saved.phrase}” → ${saved.action.label}."
                            phrase = ""
                            target = ""
                            repeat = 1
                        }
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "Add command",
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = SSButter,
                )
            }
            if (message != null) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = message ?: "",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = SSInk,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (commands.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            commands.forEachIndexed { index, command ->
                if (index > 0) HorizontalDivider(color = SSInk.copy(alpha = 0.12f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "“${command.phrase}”",
                            style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
                            color = SSInk,
                        )
                        val extra = when {
                            command.action == CustomAction.TAP_TEXT -> "Tap “${command.target}”"
                            command.repeat > 1 -> "${command.action.label} x${command.repeat}"
                            else -> command.action.label
                        }
                        Text(
                            text = extra,
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                            color = SSInkMuted,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SSPaper)
                            .border(1.5.dp, SSInk, RoundedCornerShape(50))
                            .clickable(role = Role.Button) { ScrollSayState.removeCustomCommand(command.id) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "Remove",
                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            color = SSInk,
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------ supported apps

@Composable
private fun SupportedAppsCard() {
    val apps = remember {
        listOf(
            AppTileInfo("Instagram", "Reels", "I", SSButter),
            AppTileInfo("YouTube", "Shorts", "Y", SSTomato),
            AppTileInfo("TikTok", "For You", "T", SSCobalt),
        )
    }
    HardCard(background = SSMint) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Built for your feed",
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                color = SSInk,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            PillTag(text = "Auto-detect", background = SSInk, foreground = SSButter)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "ScrollSay turns listening on only in these apps. Everywhere else, the microphone stays off.",
            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = SSInk.copy(alpha = 0.82f),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            apps.forEach { app ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(SSPaper)
                        .border(1.6.dp, SSInk, RoundedCornerShape(16.dp))
                        .padding(horizontal = 9.dp, vertical = 10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(27.dp)
                            .clip(CircleShape)
                            .background(app.accent)
                            .border(1.5.dp, SSInk, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = app.initial,
                            style = TextStyle(
                                fontFamily = Bowlby,
                                fontWeight = FontWeight.Normal,
                                fontSize = 13.sp,
                                lineHeight = 15.sp,
                                color = if (app.accent == SSCobalt) SSPaper else SSInk,
                            ),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = app.name,
                        style = androidx.compose.material3.MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                        color = SSInk,
                        maxLines = 1,
                    )
                    Text(
                        text = app.mode,
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = SSInkMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ tune it

@Composable
private fun TuneCard(settings: ScrollSaySettings, speechEngine: String, permissionTick: Int) {
    val context = LocalContext.current
    val canWriteSettings = remember(permissionTick) { Settings.System.canWrite(context) }
    val engineLabel = when (speechEngine) {
        "on-phone" -> "On-phone"
        "system" -> "System"
        else -> "Loading"
    }
    HardCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Tune it",
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                color = SSInk,
            )
            PillTag(
                text = "Speech: $engineLabel",
                background = if (speechEngine == "system") SSButter else SSMint,
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "The on-phone speech engine keeps reel sound playing. It listens while you are in a supported app.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            color = SSInkMuted,
        )
        Spacer(Modifier.height(4.dp))
        ToggleRow(
            title = "Auto-skip ads",
            body = "Moves past Sponsored or Ad labels. Works while voice control is off, if accessibility is on.",
            checked = settings.autoSkipAds,
            onChange = { value -> ScrollSayState.updateSettings { it.copy(autoSkipAds = value) } },
        )
        HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
        ToggleRow(
            title = "Block and report ads",
            body = "On home and feed ads, open the ad menu and choose Not interested, Hide, or Report.",
            checked = settings.aggressiveAdBlock,
            onChange = { value -> ScrollSayState.updateSettings { it.copy(aggressiveAdBlock = value) } },
        )
        HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
        ToggleRow(
            title = "Spoken prompts",
            body = "Reads share steps and errors out loud. This can slow commands and duck reel sound.",
            checked = settings.voiceFeedback,
            onChange = { value -> ScrollSayState.updateSettings { it.copy(voiceFeedback = value) } },
        )
        HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
        Column(modifier = Modifier.padding(top = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Note time",
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = SSInk,
                )
                PillTag(text = "${settings.messageWindowSeconds} sec", background = SSButter)
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = "Time to speak your note before you must say Send. Then you get 12 seconds to say it.",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = SSInkMuted,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(15, 20, 30).forEach { seconds ->
                    val selected = settings.messageWindowSeconds == seconds
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(13.dp))
                            .background(if (selected) SSInk else SSPaper)
                            .border(1.6.dp, SSInk, RoundedCornerShape(13.dp))
                            .clickable(role = Role.Button) {
                                ScrollSayState.updateSettings { it.copy(messageWindowSeconds = seconds) }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$seconds sec",
                            style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                            color = if (selected) SSButter else SSInk,
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = "Brightness control",
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = SSInk,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Needed for “brightness up” and “brightness down”. Volume, pause and 2x speed do not need it.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = SSInkMuted,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (canWriteSettings) SSMint else SSInk)
                    .border(1.6.dp, SSInk, RoundedCornerShape(13.dp))
                    .clickable(role = Role.Button) {
                        if (!canWriteSettings) openWriteSettings(context)
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (canWriteSettings) "Allowed" else "Allow",
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = if (canWriteSettings) SSInk else SSButter,
                )
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    body: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                color = SSInk,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = body,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = SSInkMuted,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = SSButter,
                checkedTrackColor = SSInk,
                checkedBorderColor = SSInk,
                uncheckedThumbColor = SSInk,
                uncheckedTrackColor = SSButter.copy(alpha = 0.55f),
                uncheckedBorderColor = SSInk,
            ),
        )
    }
}

// ------------------------------------------------------------------ activity

@Composable
private fun ActivityCard(logs: List<LogEntry>) {
    val recent = logs.take(6)
    HardCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Recently",
                style = androidx.compose.material3.MaterialTheme.typography.headlineMedium,
                color = SSInk,
            )
            if (recent.isNotEmpty()) {
                Text(
                    text = "Clear",
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    color = SSInk,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(role = Role.Button) { ScrollSayState.clearLogs() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (recent.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(SSButter)
                    .border(1.6.dp, SSInk, RoundedCornerShape(18.dp))
                    .padding(15.dp),
            ) {
                Text(
                    text = "Nothing yet.",
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    color = SSInk,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Start voice control and say S. Your last few actions show up here.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = SSInkMuted,
                )
            }
        } else {
            val now = remember(recent) { System.currentTimeMillis() }
            recent.forEachIndexed { index, entry ->
                ActivityRow(entry = entry, now = now)
                if (index != recent.lastIndex) {
                    HorizontalDivider(color = SSInk.copy(alpha = 0.10f))
                }
            }
        }
    }
}

@Composable
private fun ActivityRow(entry: LogEntry, now: Long) {
    val style = activityStyle(entry.kind)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(style.second)
                .border(1.5.dp, SSInk, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = style.first,
                contentDescription = null,
                tint = style.third,
                modifier = Modifier.size(19.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.message,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = SSInk,
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = formatAgo(entry.at, now),
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                color = SSInkMuted,
            )
        }
    }
}

private fun activityStyle(kind: LogKind): Triple<ImageVector, Color, Color> = when (kind) {
    LogKind.SCROLL -> Triple(Icons.Rounded.KeyboardArrowUp, SSButter, SSInk)
    LogKind.COMMENTS -> Triple(Icons.Rounded.ChatBubbleOutline, SSMint, SSInk)
    LogKind.LIKE -> Triple(Icons.Rounded.Favorite, SSTomato, SSPaper)
    LogKind.UNLIKE -> Triple(Icons.Rounded.Favorite, SSButter, SSInk)
    LogKind.SAVE -> Triple(Icons.Rounded.Bookmark, SSCobalt, SSPaper)
    LogKind.REPOST -> Triple(Icons.Rounded.Repeat, SSMint, SSInk)
    LogKind.COMMENT -> Triple(Icons.Rounded.ChatBubbleOutline, SSButter, SSInk)
    LogKind.REPLY -> Triple(Icons.Rounded.ChatBubbleOutline, SSCobalt, SSPaper)
    LogKind.SHARE -> Triple(Icons.Rounded.Send, SSCobalt, SSPaper)
    LogKind.AD -> Triple(Icons.Rounded.FastForward, SSMint, SSInk)
    LogKind.MESSAGE -> Triple(Icons.Rounded.Mic, SSButter, SSInk)
    LogKind.CUSTOM -> Triple(Icons.Rounded.Mic, SSMint, SSInk)
    LogKind.ERROR -> Triple(Icons.Rounded.ErrorOutline, SSTomato, SSPaper)
    LogKind.SYSTEM -> Triple(Icons.Rounded.Settings, SSMint, SSInk)
}

private fun formatAgo(at: Long, now: Long): String {
    val seconds = ((now - at).coerceAtLeast(0L)) / 1000L
    return when {
        seconds < 45 -> "just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86_400 -> "${seconds / 3600}h ago"
        else -> "${seconds / 86_400}d ago"
    }
}

// -------------------------------------------------------------------- pieces

@Composable
private fun HardCard(
    modifier: Modifier = Modifier,
    background: Color = SSPaper,
    borderColor: Color = SSInk,
    shadowOffset: Dp = 5.dp,
    radius: Dp = 24.dp,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(end = shadowOffset, bottom = shadowOffset),
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = shadowOffset, y = shadowOffset)
                .clip(shape)
                .background(SSInk),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(background)
                .border(2.dp, borderColor, shape)
                .padding(contentPadding),
            content = content,
        )
    }
}

@Composable
private fun PillTag(
    text: String,
    background: Color = SSButter,
    foreground: Color = SSInk,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .border(1.5.dp, SSInk, RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun FooterNote() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "ScrollSay is not made by or connected to Instagram, YouTube or TikTok.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
            color = SSInk.copy(alpha = 0.66f),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Screen labels and share sheets change. Some features may need a tweak later.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
            color = SSInk.copy(alpha = 0.66f),
            textAlign = TextAlign.Center,
        )
    }
}

// ------------------------------------------------------------------ helpers

private fun readPermissions(context: Context): PermissionSnapshot {
    val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
    return PermissionSnapshot(
        mic = mic,
        accessibility = isAccessibilityEnabled(context),
        overlay = Settings.canDrawOverlays(context),
        notifications = notifications,
    )
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val expected = ComponentName(context, ScrollSayAccessibilityService::class.java)
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ) ?: return false
    return enabled.split(':').any { ComponentName.unflattenFromString(it.trim()) == expected }
}

private fun openSettingsSafely(context: Context, intent: Intent): Boolean {
    return runCatching {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

private fun openOverlaySettings(context: Context) {
    val packageUri = Uri.parse("package:${context.packageName}")
    val direct = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
    if (!openSettingsSafely(context, direct)) {
        openSettingsSafely(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
    }
}

private fun openWriteSettings(context: Context) {
    val packageUri = Uri.parse("package:${context.packageName}")
    val direct = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, packageUri)
    if (!openSettingsSafely(context, direct)) {
        openSettingsSafely(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri))
    }
}
