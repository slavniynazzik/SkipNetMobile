package com.skipnet.mobile.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.skipnet.mobile.BuildConfig
import com.skipnet.mobile.LogEntry
import com.skipnet.mobile.ProxyController
import com.skipnet.mobile.ProxyService
import com.skipnet.mobile.R
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.EngineStatus
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.ProxyConfig
import com.skipnet.mobile.core.StatsSnapshot
import com.skipnet.mobile.core.dpi.DpiPreset
import com.skipnet.mobile.core.dpi.DpiStatsSnapshot
import com.skipnet.mobile.dpi.DpiController
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---- SkipNet desktop design tokens ------------------------------------------
// Mirrors src/renderer/src/assets/main.css (dark theme) in the desktop app:
// pure-black background, transparent cards with a 10% white stroke, graphite
// fields, light primary buttons, red/green radial power discs.
private val Bg = Color(0xFF000000)
private val BgRail = Color(0xFF090909)
internal val CardBorder = Color(0x1AFFFFFF)
internal val FieldBg = Color(0xFF262626)
internal val FieldBorder = Color(0xFF4A4A4E)
internal val StrokeColor = Color(0xFF606065)
internal val TextPrimary = Color(0xFFFAFAFA)
internal val TextSecondary = Color(0xFFA1A1A6)
internal val TextTertiary = Color(0xFF6E6E73)
internal val Green = Color(0xFF26B35C)
internal val GreenBright = Color(0xFF4CD47D)
private val GreenDeep = Color(0xFF1B8C49)
private val GradStartOn = Color(0xFF63E391)
private val GradEndOn = Color(0xFF26B35C)
private val OffStroke = Color(0xFFB05948)
private val GradStartOff = Color(0xFFE6664F)
private val GradEndOff = Color(0xFF83352A)
internal val Amber = Color(0xFFE5A93D)
internal val Red = Color(0xFFF2635A)
internal val White = Color.White

private val VersionTag = "v${BuildConfig.VERSION_NAME}"
private const val SecretMask = "••••••••••••••••"

private val PageTitles = listOf("Главная", "Настройки", "Логи", "Информация")

private val SkipTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun SkipNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = TextPrimary,
            onPrimary = Color(0xFF111111),
            secondary = FieldBg,
            onSecondary = TextPrimary,
            background = Bg,
            onBackground = TextPrimary,
            surface = Color(0xFF111111),
            onSurface = TextPrimary,
            surfaceVariant = FieldBg,
            onSurfaceVariant = TextSecondary,
            outline = StrokeColor,
            error = Red,
        ),
        typography = SkipTypography,
        content = content,
    )
}

@Composable
fun SkipNetApp() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val status by ProxyController.status.collectAsState()
    val logs by ProxyController.logs.collectAsState()
    val stats by ProxyController.stats.collectAsState()
    val startedAt by ProxyController.startedAt.collectAsState()
    val dpiStatus by DpiController.status.collectAsState()
    val dpiLogs by DpiController.logs.collectAsState()
    val dpiStats by DpiController.stats.collectAsState()
    val dpiStartedAt by DpiController.startedAt.collectAsState()
    var config by remember { mutableStateOf(ProxyController.currentConfig()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            ProxyController.refreshStats()
            DpiController.refreshStats()
            delay(1000)
        }
    }

    // Live session timer, driven by the controller so it survives rotations.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.state, startedAt) {
        while (status.state == EngineState.RUNNING) {
            now = System.currentTimeMillis()
            delay(1000)
        }
        now = System.currentTimeMillis()
    }
    val running = status.state == EngineState.RUNNING
    val startedAtValue = startedAt
    val elapsed = if (running && startedAtValue != null) {
        (now - startedAtValue).coerceAtLeast(0L)
    } else {
        0L
    }
    val timerText = formatDuration(elapsed)

    val dpiRunning = dpiStatus.state == EngineState.RUNNING
    val dpiStarting = dpiStatus.state == EngineState.STARTING
    var dpiNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(dpiStatus.state, dpiStartedAt) {
        while (dpiStatus.state == EngineState.RUNNING) {
            dpiNow = System.currentTimeMillis()
            delay(1000)
        }
        dpiNow = System.currentTimeMillis()
    }
    val dpiStartedAtValue = dpiStartedAt
    val dpiElapsed = if (dpiRunning && dpiStartedAtValue != null) {
        (dpiNow - dpiStartedAtValue).coerceAtLeast(0L)
    } else {
        0L
    }
    val dpiTimerText = formatDuration(dpiElapsed)

    val startProxy: () -> Unit = {
        ContextCompat.startForegroundService(
            context,
            Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_START),
        )
    }
    val stopProxy: () -> Unit = {
        context.startService(
            Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_STOP),
        )
        Unit
    }
    val toggleProxy: () -> Unit = { if (running) stopProxy() else startProxy() }
    val copyLink: () -> Unit = {
        clipboard.setText(AnnotatedString(config.telegramLink()))
        Toast.makeText(context, "Ссылка скопирована", Toast.LENGTH_SHORT).show()
    }
    val openTelegram: () -> Unit = {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(config.telegramLink()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            clipboard.setText(AnnotatedString(config.telegramLink()))
            Toast.makeText(context, "Telegram не найден. Ссылка скопирована.", Toast.LENGTH_LONG).show()
        }
    }
    val regenerateSecret: () -> Unit = {
        ProxyController.regenerateSecret()
        config = ProxyController.currentConfig()
        Toast.makeText(context, "Новый секрет создан. Переподключите Telegram.", Toast.LENGTH_LONG).show()
    }

    val vpnPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            DpiController.startService(context)
        } else {
            Toast.makeText(
                context,
                "Без разрешения VPN режим DPI-VPN недоступен",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val toggleDpi: () -> Unit = {
        if (dpiRunning || dpiStarting) {
            DpiController.stopService(context)
        } else {
            val consent = VpnService.prepare(context)
            if (consent == null) DpiController.startService(context) else vpnPermission.launch(consent)
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        AppBackground(blurred = tab != 0)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            AppHeader(title = PageTitles[tab])
            AnimatedTabContent(
                selected = tab,
                modifier = Modifier.weight(1f),
            ) { target ->
                when (target) {
                    0 -> DashboardTab(
                        modifier = Modifier.fillMaxSize(),
                        config = config,
                        status = status,
                        stats = stats,
                        dpiStatus = dpiStatus,
                        dpiStats = dpiStats,
                        dpiLogs = dpiLogs,
                        running = running,
                        starting = status.state == EngineState.STARTING,
                        dpiRunning = dpiRunning,
                        dpiStarting = dpiStarting,
                        timerText = timerText,
                        dpiTimerText = dpiTimerText,
                        onToggle = toggleProxy,
                        onToggleDpi = toggleDpi,
                        onCopyLink = copyLink,
                        onOpenTelegram = openTelegram,
                        onRegenerateSecret = regenerateSecret,
                    )
                    1 -> SettingsTab(
                        modifier = Modifier.fillMaxSize(),
                        config = config,
                        onSaved = { config = it },
                    )
                    2 -> LogsTab(
                        modifier = Modifier.fillMaxSize(),
                        logs = (logs + dpiLogs).sortedBy { it.time },
                    )
                    else -> InfoTab(modifier = Modifier.fillMaxSize())
                }
            }
            BottomBar(tab) { tab = it }
        }
    }
}

/**
 * Soft tab change: fade + a short scale, plus a blur that resolves to sharp
 * (mirrors the desktop app's 500 ms wallpaper blur transition).
 * Blur is a no-op below Android 12, where the fade/scale still animates.
 */
@Composable
private fun AnimatedTabContent(
    selected: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    AnimatedContent(
        targetState = selected,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(300, easing = FastOutSlowInEasing)) +
                scaleIn(initialScale = 0.985f, animationSpec = tween(300, easing = FastOutSlowInEasing))) togetherWith
                (fadeOut(tween(160)) +
                    scaleOut(targetScale = 0.99f, animationSpec = tween(160)))
        },
        label = "page-transition",
    ) { target ->
        BlurIn(key = target) { content(target) }
    }
}

@Composable
private fun BlurIn(
    key: Any?,
    fillMaxSize: Boolean = true,
    content: @Composable () -> Unit,
) {
    var sharp by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) { sharp = true }
    val blur by animateFloatAsState(
        targetValue = if (sharp) 0f else 9f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "content-blur-in",
    )
    val sizeModifier = if (fillMaxSize) Modifier.fillMaxSize() else Modifier.fillMaxWidth()
    val blurModifier = if (blur > 0.05f && Build.VERSION.SDK_INT >= 31) Modifier.blur(blur.dp) else Modifier
    Box(sizeModifier.then(blurModifier)) {
        content()
    }
}

// ---- Desktop background artwork --------------------------------------------

@Composable
private fun AppBackground(blurred: Boolean) {
    // Same artwork as the desktop app (map_darktheme.svg), rotated 90° and
    // cover-cropped to a 1080x2340 portrait so the shapes keep desktop scale.
    // Desktop dims it to 65% and blurs it on every page except Home; mirror
    // that with a slow, soft transition instead of an instant snap.
    val targetBlur = if (blurred) 28f else 0f
    val blur by animateFloatAsState(
        targetValue = targetBlur,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "backdrop-blur",
    )
    val alpha by animateFloatAsState(
        targetValue = if (blurred) 0.48f else 0.65f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "backdrop-alpha",
    )
    val scale by animateFloatAsState(
        targetValue = if (blurred) 1.035f else 1f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "backdrop-scale",
    )
    val blurModifier = if (Build.VERSION.SDK_INT >= 31) Modifier.blur(blur.dp) else Modifier
    Image(
        painter = painterResource(R.drawable.bg_main),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alpha = alpha,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(blurModifier),
    )
}

// ---- Chrome: header + bottom rail ------------------------------------------

@Composable
private fun AppHeader(title: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.logo),
            contentDescription = null,
            colorFilter = ColorFilter.tint(TextSecondary),
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
        Spacer(Modifier.weight(1f))
        Text(
            VersionTag,
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(BgRail)) {
        HorizontalDivider(color = CardBorder)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            NavItem(Icons.Outlined.Home, "Главная", selected == 0, Modifier.weight(1f)) { onSelect(0) }
            NavItem(Icons.Outlined.Settings, "Настройки", selected == 1, Modifier.weight(1f)) { onSelect(1) }
            NavItem(Icons.AutoMirrored.Outlined.Article, "Логи", selected == 2, Modifier.weight(1f)) { onSelect(2) }
            NavItem(Icons.Outlined.Info, "Информация", selected == 3, Modifier.weight(1f)) { onSelect(3) }
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(width = 44.dp, height = 28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) Color(0x1AFFFFFF) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) TextPrimary else TextSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            style = if (active) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            color = if (active) TextPrimary else TextSecondary,
            maxLines = 1,
        )
    }
}

// ---- Dashboard -------------------------------------------------------------

@Composable
private fun DashboardTab(
    modifier: Modifier,
    config: ProxyConfig,
    status: EngineStatus,
    stats: StatsSnapshot,
    dpiStatus: EngineStatus,
    dpiStats: DpiStatsSnapshot,
    dpiLogs: List<LogEntry>,
    running: Boolean,
    starting: Boolean,
    dpiRunning: Boolean,
    dpiStarting: Boolean,
    timerText: String,
    dpiTimerText: String,
    onToggle: () -> Unit,
    onToggleDpi: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenTelegram: () -> Unit,
    onRegenerateSecret: () -> Unit,
) {
    var showSecret by remember { mutableStateOf(false) }
    var confirmRegen by remember { mutableStateOf(false) }
    var detailTab by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ModePowerCard(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                title = "Telegram",
                subtitle = "Мессенджер",
                running = running,
                starting = starting,
                error = status.state == EngineState.ERROR,
                statusText = modeStatusText(status, timerText),
                onToggle = onToggle,
            )
            ModePowerCard(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                title = "DPI-VPN",
                subtitle = "Все приложения",
                running = dpiRunning,
                starting = dpiStarting,
                error = dpiStatus.state == EngineState.ERROR,
                statusText = modeStatusText(dpiStatus, dpiTimerText),
                onToggle = onToggleDpi,
            )
        }
        Text(
            "Режимы работают независимо — можно включить оба.",
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        DetailsTabs(selected = detailTab, onSelect = { detailTab = it })
        AnimatedContent(
            targetState = detailTab,
            transitionSpec = {
                (fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.99f, animationSpec = tween(280, easing = FastOutSlowInEasing))) togetherWith
                    (fadeOut(tween(140)) +
                        scaleOut(targetScale = 0.995f, animationSpec = tween(140)))
            },
            label = "details-transition",
        ) { target ->
            BlurIn(key = target, fillMaxSize = false) {
                if (target == 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ConnectionCard(
                            config = config,
                            showSecret = showSecret,
                            onToggleSecret = { showSecret = !showSecret },
                            onCopyLink = onCopyLink,
                            onOpenTelegram = onOpenTelegram,
                            onRegenerate = { confirmRegen = true },
                        )
                        DashboardParamsCard(config, showSecret, onToggleSecret = { showSecret = !showSecret })
                        StatsCard(stats)
                    }
                } else {
                    DpiDetails(
                        status = dpiStatus,
                        stats = dpiStats,
                        logs = dpiLogs,
                        running = dpiRunning,
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    if (confirmRegen) {
        AlertDialog(
            onDismissRequest = { confirmRegen = false },
            containerColor = Color(0xFF111111),
            shape = RoundedCornerShape(16.dp),
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Новый секрет?", style = MaterialTheme.typography.titleMedium) },
            text = { Text("Ссылка изменится, и Telegram нужно будет добавить прокси заново.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRegen = false
                    onRegenerateSecret()
                }) { Text("Создать", color = TextPrimary, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRegen = false }) { Text("Отмена", color = TextSecondary) }
            },
        )
    }
}

@Composable
private fun ModePowerCard(
    modifier: Modifier,
    title: String,
    subtitle: String,
    running: Boolean,
    starting: Boolean,
    error: Boolean,
    statusText: String,
    onToggle: () -> Unit,
) {
    val cardColor by animateColorAsState(
        targetValue = when {
            running -> Color(0x2426B35C)
            error -> Color(0x1FF2635A)
            else -> Color(0x0DFFFFFF)
        },
        animationSpec = tween(320, easing = FastOutSlowInEasing),
        label = "mode-card-color",
    )
    val statusColor = when {
        error -> Red
        running -> GreenBright
        starting -> Amber
        else -> TextSecondary
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = cardColor,
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                title,
                color = TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                subtitle,
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            ModePowerButton(
                running = running,
                starting = starting,
                diameter = 118.dp,
                onToggle = onToggle,
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.height(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    statusText,
                    color = statusColor,
                    style = if (running) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DetailsTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x1AFFFFFF))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DetailsTab("Telegram", selected == 0, Modifier.weight(1f)) { onSelect(0) }
        DetailsTab("DPI-VPN", selected == 1, Modifier.weight(1f)) { onSelect(1) }
    }
}

@Composable
private fun DetailsTab(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val background by animateColorAsState(
        targetValue = if (active) Color(0x26FFFFFF) else Color.Transparent,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "tab-background",
    )
    val contentColor by animateColorAsState(
        targetValue = if (active) TextPrimary else TextSecondary,
        animationSpec = tween(220, easing = FastOutSlowInEasing),
        label = "tab-content-color",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(background)
            .pressable(onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = contentColor,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

private fun modeStatusText(status: EngineStatus, timer: String): String = when {
    status.state == EngineState.STARTING -> "Запуск…"
    status.state == EngineState.RUNNING -> if (timer.isBlank()) "Работает" else "Работает · $timer"
    status.state == EngineState.ERROR -> "Ошибка"
    else -> "Выключен"
}

@Composable
private fun ModePowerButton(
    running: Boolean,
    starting: Boolean,
    diameter: Dp,
    onToggle: () -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "power-glow")
    val glow by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (running) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "glowAlpha",
    )
    val scale by animateFloatAsState(if (running) 1f else 0.97f, label = "scale")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "power-press",
    )
    val accent = if (running) GreenBright else GradStartOff
    val borderColor = if (running) GreenBright else OffStroke

    Box(Modifier.size(diameter * 1.26f), contentAlignment = Alignment.Center) {
        // Soft radial halo, matching the desktop power-disc backdrop blur.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.12f + 0.10f * glow),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = size.minDimension * 0.5f,
                        ),
                    )
                },
        )
        Box(
            Modifier
                .size(diameter)
                .graphicsLayer { scaleX = scale * pressScale; scaleY = scale * pressScale }
                .clip(CircleShape)
                .drawBehind {
                    // Desktop uses a radial gradient anchored at 30% / 45%.
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = if (running) listOf(GradStartOn, GradEndOn) else listOf(GradStartOff, GradEndOff),
                            center = Offset(size.width * 0.30f, size.height * 0.45f),
                            radius = size.minDimension * 0.85f,
                        ),
                    )
                }
                .border(2.dp, borderColor, CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    onClick = onToggle,
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                starting -> CircularProgressIndicator(
                    color = White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(diameter * 0.30f),
                )
                running -> Icon(
                    Icons.Outlined.Pause,
                    contentDescription = "Остановить",
                    tint = White,
                    modifier = Modifier.size(diameter * 0.40f),
                )
                else -> Icon(
                    Icons.Outlined.PowerSettingsNew,
                    contentDescription = "Запустить",
                    tint = White,
                    modifier = Modifier.size(diameter * 0.40f),
                )
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    config: ProxyConfig,
    showSecret: Boolean,
    onToggleSecret: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenTelegram: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val displayLink = if (showSecret) {
        config.telegramLink()
    } else {
        "tg://proxy?server=${config.host}&port=${config.port}&secret=$SecretMask"
    }
    CardBox {
        CardTitle("Подключение")
        Spacer(Modifier.height(14.dp))
        MonoField(displayLink)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Spacer(Modifier.weight(1f))
            IconToolButton(
                icon = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                description = if (showSecret) "Скрыть секрет" else "Показать секрет",
                onClick = onToggleSecret,
            )
            IconToolButton(Icons.Outlined.ContentCopy, "Копировать ссылку", onCopyLink)
            IconToolButton(Icons.Outlined.Refresh, "Новый секрет", onRegenerate)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onOpenTelegram,
            modifier = Modifier.fillMaxWidth().height(44.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF111111),
            ),
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("Открыть в Telegram", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Вставьте ссылку в Telegram → Настройки → Продвинутые настройки → Тип соединения, или нажмите кнопку выше для автоматического подключения.",
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun IconToolButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x14FFFFFF))
            .pressable(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun DashboardParamsCard(config: ProxyConfig, showSecret: Boolean, onToggleSecret: () -> Unit) {
    CardBox {
        CardTitle("Параметры")
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("Хост")
                Spacer(Modifier.height(6.dp))
                MonoField(config.host)
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("Порт")
                Spacer(Modifier.height(6.dp))
                MonoField(config.port.toString())
            }
        }
        Spacer(Modifier.height(14.dp))
        FieldLabel("Секретный ключ (32-hex MTProto)")
        Spacer(Modifier.height(6.dp))
        SecretField(config.secretHex, showSecret, onToggleSecret)
    }
}

@Composable
private fun SecretField(secret: String, show: Boolean, onToggle: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FieldBg,
        border = BorderStroke(1.dp, FieldBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (show) secret else SecretMask,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggle)
                    .padding(9.dp),
            ) {
                Icon(
                    if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (show) "Скрыть секрет" else "Показать секрет",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun StatsCard(stats: StatsSnapshot) {
    CardBox {
        CardTitle("Статистика")
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatItem("Всего подключений", stats.totalConnections.toString(), Modifier.weight(1f))
            StatItem("Активных", stats.activeConnections.toString(), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatItem("WebSocket", stats.wsConnections.toString(), Modifier.weight(1f))
            StatItem("Cloudflare", stats.cfConnections.toString(), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatItem(
                "Пул WS (hit/total)",
                "${stats.poolHits}/${stats.poolHits + stats.poolMisses}",
                Modifier.weight(1f),
            )
            StatItem("Промахи пула", stats.poolMisses.toString(), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatItem("TCP fallback", stats.tcpFallbackConnections.toString(), Modifier.weight(1f))
            StatItem("Ошибок", stats.badHandshakes.toString(), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            StatItem("Принято", humanBytes(stats.bytesUp), Modifier.weight(1f))
            StatItem("Отдано", humanBytes(stats.bytesDown), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            color = TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---- Settings tab ----------------------------------------------------------

@Composable
private fun SettingsTab(modifier: Modifier, config: ProxyConfig, onSaved: (ProxyConfig) -> Unit) {
    val context = LocalContext.current
    var portText by remember(config) { mutableStateOf(config.port.toString()) }
    var cf by remember(config) { mutableStateOf(config.fallbackCf) }
    var tcp by remember(config) { mutableStateOf(config.fallbackTcp) }
    var pool by remember(config) { mutableStateOf(config.poolSize > 0) }
    var debug by remember(config) { mutableStateOf(config.debugLogs) }
    var cfDomains by remember(config) { mutableStateOf(ProxyController.cfDomainsText()) }
    var workerDomains by remember(config) { mutableStateOf(ProxyController.cfWorkerDomainsText()) }
    var domainStatus by remember { mutableStateOf(ProxyController.cfDomainsSummary()) }
    var domainsRefreshing by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        CardBox {
            CardTitle("Прокси")
            Spacer(Modifier.height(14.dp))
            FieldLabel("Хост")
            Spacer(Modifier.height(6.dp))
            MonoField("127.0.0.1")
            Spacer(Modifier.height(14.dp))
            DarkTextField(
                value = portText,
                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                label = "Порт",
                keyboardType = KeyboardType.Number,
                mono = true,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Порт должен совпадать с портом в ссылке Telegram.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            CardTitle("Маршруты")
            Spacer(Modifier.height(6.dp))
            SwitchRow(
                title = "Cloudflare fallback",
                subtitle = "Пробовать CF WebSocket, если прямой WS недоступен",
                checked = cf,
                onCheckedChange = { cf = it },
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = CardBorder)
            SwitchRow(
                title = "TCP fallback",
                subtitle = "Прямое TCP-подключение к DC Telegram",
                checked = tcp,
                onCheckedChange = { tcp = it },
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = CardBorder)
            SwitchRow(
                title = "Пул WebSocket",
                subtitle = "Держать до 4 готовых прямых WS на каждый DC и медиа",
                checked = pool,
                onCheckedChange = { pool = it },
            )
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = CardBorder)
            SwitchRow(
                title = "Отладочные логи",
                subtitle = "Подробные сообщения о соединениях",
                checked = debug,
                onCheckedChange = { debug = it },
            )
        }

        CardBox {
            CardTitle("CF-домены")
            Spacer(Modifier.height(14.dp))
            DarkTextField(
                value = cfDomains,
                onValueChange = { cfDomains = it },
                label = "Свои домены (по одному в строке)",
                singleLine = false,
                minLines = 3,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Пусто — используется встроенный список. Домены должны быть проксированы через Cloudflare.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(12.dp))
            Text(domainStatus, color = TextPrimary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(10.dp))
            SoftButton(
                onClick = {
                    if (domainsRefreshing) return@SoftButton
                    domainsRefreshing = true
                    ProxyController.refreshCfDomains { result ->
                        Handler(Looper.getMainLooper()).post {
                            domainsRefreshing = false
                            domainStatus = ProxyController.cfDomainsSummary()
                            val message = result.fold(
                                onSuccess = { count -> "Обновлено: $count доменов" },
                                onFailure = { "Не удалось обновить список" },
                            )
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            ) {
                if (domainsRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = TextSecondary,
                    )
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (domainsRefreshing) "Обновляю…" else "Обновить из GitHub")
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Список обновляется автоматически раз в сутки при запуске прокси.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            CardTitle("Cloudflare Worker")
            Spacer(Modifier.height(14.dp))
            DarkTextField(
                value = workerDomains,
                onValueChange = { workerDomains = it },
                label = "Домены Worker (по одному в строке)",
                singleLine = false,
                minLines = 2,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Необязательно. Свой Worker помогает, когда публичные CF-домены заблокированы: прокси подключается к Worker, а тот — к серверам Telegram. Код Worker-а есть в README.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            CardTitle("Секрет")
            Spacer(Modifier.height(14.dp))
            SecretField(config.secretHex, showSecret, onToggle = { showSecret = !showSecret })
            Spacer(Modifier.height(12.dp))
            SoftButton(
                onClick = {
                    ProxyController.regenerateSecret()
                    onSaved(ProxyController.currentConfig())
                    Toast.makeText(context, "Новый секрет создан", Toast.LENGTH_SHORT).show()
                },
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Сгенерировать новый")
            }
        }

        Button(
            onClick = {
                val port = portText.toIntOrNull()
                if (port == null) {
                    Toast.makeText(context, "Введите корректный порт", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                ProxyController.updateConfig(
                    port = port,
                    fallbackCf = cf,
                    fallbackTcp = tcp,
                    debugLogs = debug,
                    cfDomainsText = cfDomains,
                    cfWorkerText = workerDomains,
                    poolEnabled = pool,
                ).onSuccess {
                    onSaved(ProxyController.currentConfig())
                    Toast.makeText(context, "Сохранено", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, it.message ?: "Ошибка сохранения", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(44.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF111111),
            ),
        ) {
            Text("Сохранить настройки", style = MaterialTheme.typography.labelLarge)
        }

        Text(
            "Используется обычная dd-ссылка: Telegram подключается к 127.0.0.1, поэтому Fake TLS (ee-секрет) не нужен.",
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 24.dp),
        )
    }
}

// ---- Logs tab --------------------------------------------------------------

@Composable
private fun LogsTab(modifier: Modifier, logs: List<LogEntry>) {
    val listState = rememberLazyListState()
    var filter by remember { mutableStateOf("") }
    val filtered = remember(logs, filter) {
        if (filter.isBlank()) logs
        else logs.filter { it.message.contains(filter, ignoreCase = true) }
    }
    LaunchedEffect(filtered.size) {
        if (filtered.isEmpty()) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        if (lastVisible == -1 || lastVisible >= filtered.size - 2) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = "Поиск в журнале…",
                modifier = Modifier.weight(1f),
            )
            IconToolButton(Icons.Outlined.Delete, "Очистить журнал") {
                ProxyController.clearLogs()
                DpiController.clearLogs()
                filter = ""
            }
        }
        HorizontalDivider(color = CardBorder)
        if (filtered.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Article,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    if (logs.isEmpty()) "Журнал пуст" else "Ничего не найдено",
                    color = TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (logs.isEmpty()) "Включите Telegram или DPI-VPN — события появятся здесь."
                    else "Измените запрос или очистите фильтр.",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(filtered) { entry -> LogRow(entry) }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FieldBg,
        border = BorderStroke(1.dp, FieldBorder),
        modifier = modifier,
    ) {
        Box(Modifier.height(44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(placeholder, color = TextTertiary, style = MaterialTheme.typography.bodyMedium)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                cursorBrush = SolidColor(TextPrimary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LogRow(entry: LogEntry) {
    val color = levelColor(entry.level)
    val time = remember(entry.time) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(entry.time))
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            time,
            color = TextTertiary,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            levelLabel(entry.level),
            color = color,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            entry.message,
            color = TextPrimary.copy(alpha = 0.9f),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---- Info tab --------------------------------------------------------------

@Composable
private fun InfoTab(modifier: Modifier) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        CardBox {
            CardTitle("Что это за приложение?")
            Spacer(Modifier.height(14.dp))
            Text(
                "SkipNetMobile — это два независимых инструмента в одном приложении. " +
                    "Режим Telegram поднимает локальный MTProto-прокси и уводит трафик " +
                    "мессенджера через WebSocket. Режим DPI-VPN обходит блокировки DPI " +
                    "для всех приложений на телефоне.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            Bullet("Telegram — встроенный прокси для сообщений, звонков, видео и файлов.")
            Bullet("DPI-VPN — системный туннель для всех приложений через byedpi.")
            Bullet("Оба режима работают одновременно и управляются отдельными кнопками.")
            Spacer(Modifier.height(12.dp))
            Text(
                "Приложение работает в фоне через два независимых foreground-сервиса.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        CardBox {
            CardTitle("Как подключить")
            Spacer(Modifier.height(12.dp))
            Step("1", "Включите нужный режим: Telegram или DPI-VPN.")
            Step("2", "Для Telegram нажмите «Открыть в Telegram» и подтвердите добавление прокси.")
            Step("3", "Для DPI-VPN разрешите системный VPN и оставьте приложение в фоне.")
            Spacer(Modifier.height(10.dp))
            Text(
                "Режимы независимы: DPI-VPN не меняет и не останавливает Telegram-прокси.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            CardTitle("Ограничения")
            Spacer(Modifier.height(12.dp))
            Bullet("Fake TLS (ee‑секрет) не используется: он нужен для внешних прокси, а локальный listener доступен только с этого телефона.")
            Bullet("Пул прямых WebSocket‑соединений прогрет заранее; медиа и обычный трафик идут отдельными слотами.")
            Bullet("CF‑домены обновляются из GitHub раз в сутки; без сети используется встроенный список.")
        }

        CardBox {
            CardTitle("Важно")
            Spacer(Modifier.height(12.dp))
            Bullet("Это не VPN для анонимности и не инструмент обхода законных ограничений.")
            Bullet("Обход DPI может нарушать условия тарифного плана оператора. Используйте только там, где это разрешено законом.")
            Bullet("Приложение не расшифровывает и не собирает содержимое трафика.")
        }

        CardBox {
            CardTitle("Совместимость")
            Spacer(Modifier.height(10.dp))
            InfoRow("Протокол", "tg‑ws‑proxy v1.12.0", mono = true)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Версия", VersionTag, mono = true)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Автор", "slavniynazzik", mono = false)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Лицензия", "MIT", mono = false)
        }

        CardBox {
            CardTitle("Автор")
            Spacer(Modifier.height(12.dp))
            Text("slavniynazzik", color = TextPrimary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "SkipNetMobile — открытое приложение. В основе сетевых функций лежит открытый проект TgWsProxy.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(4.dp))
            Text("github.com/slavniynazzik/SkipNetMobile", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }

        Text(
            "© 2026 slavniynazzik",
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
internal fun Step(number: String, text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color(0x1AFFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, color = TextPrimary, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 8.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(TextTertiary)
        )
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---- Shared building blocks ------------------------------------------------

@Composable
internal fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = Color(0x0FFFFFFF),
        border = BorderStroke(1.dp, CardBorder),
    ) {
        Column(Modifier.padding(20.dp), content = content)
    }
}

@Composable
internal fun CardTitle(text: String) {
    Text(text, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, color = TextPrimary, style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun MonoField(value: String) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FieldBg,
        border = BorderStroke(1.dp, FieldBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.heightIn(min = 44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                value,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
) {
    Column(modifier) {
        FieldLabel(label)
        Spacer(Modifier.height(6.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = FieldBg,
            border = BorderStroke(1.dp, FieldBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp, vertical = if (singleLine) 0.dp else 10.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    minLines = minLines,
                    maxLines = if (singleLine) 1 else 5,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = TextPrimary,
                        fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                    ),
                    cursorBrush = SolidColor(TextPrimary),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun DarkSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = White,
            checkedTrackColor = Green,
            checkedBorderColor = GreenBright,
            uncheckedThumbColor = TextSecondary,
            uncheckedTrackColor = Color(0x1AFFFFFF),
            uncheckedBorderColor = StrokeColor,
        ),
    )
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        DarkSwitch(checked = checked, onChange = onCheckedChange)
    }
}

@Composable
internal fun SoftButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(10.dp),
        border = null,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0x14FFFFFF),
            contentColor = TextPrimary,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
    ) {
        content()
    }
}

@Composable
internal fun InfoRow(label: String, value: String, mono: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.4f))
        Text(
            value,
            color = TextPrimary,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.6f),
        )
    }
}

// ---- Helpers ---------------------------------------------------------------

/** Subtle desktop-style `active:scale-95` feedback for custom tappable rows. */
private fun Modifier.pressable(onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press-scale",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(
        interactionSource = interaction,
        indication = LocalIndication.current,
        onClick = onClick,
    )
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

internal fun statusLabel(state: EngineState): String = when (state) {
    EngineState.RUNNING -> "Включено"
    EngineState.STARTING -> "Запуск…"
    EngineState.ERROR -> "Ошибка"
    EngineState.STOPPED -> "Выключено"
}

internal fun statusColor(state: EngineState): Color = when (state) {
    EngineState.RUNNING -> GreenBright
    EngineState.STARTING -> Amber
    EngineState.ERROR -> Red
    EngineState.STOPPED -> TextSecondary
}

private fun levelLabel(level: LogLevel): String = when (level) {
    LogLevel.DEBUG -> "DBG"
    LogLevel.INFO -> "INF"
    LogLevel.WARN -> "WRN"
    LogLevel.ERROR -> "ERR"
}

private fun levelColor(level: LogLevel): Color = when (level) {
    LogLevel.DEBUG -> TextSecondary
    LogLevel.INFO -> GreenBright
    LogLevel.WARN -> Amber
    LogLevel.ERROR -> Red
}

internal fun humanBytes(n: Long): String {
    if (n < 1024) return "$n B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = n.toDouble()
    var index = -1
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}

