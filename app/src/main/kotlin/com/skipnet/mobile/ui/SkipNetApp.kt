package com.skipnet.mobile.ui

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.skipnet.mobile.BuildConfig
import com.skipnet.mobile.LogEntry
import com.skipnet.mobile.ProxyController
import com.skipnet.mobile.ProxyService
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.EngineStatus
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.ProxyConfig
import com.skipnet.mobile.core.StatsSnapshot
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---- SkipNet desktop palette (near-black + graphite + green) -----------------
private val Bg = Color(0xFF0A0A0B)
private val Bg2 = Color(0xFF0D0D0F)
private val Card = Color(0xFF141416)
private val CardBorder = Color(0xFF26262B)
private val Field = Color(0xFF0E0E10)
private val FieldBorder = Color(0xFF2B2B31)
private val TextPrimary = Color(0xFFEDEDEF)
private val TextSecondary = Color(0xFF8C8C93)
private val TextTertiary = Color(0xFF5C5C64)
private val Green = Color(0xFF25A85A)
private val GreenBright = Color(0xFF33C46E)
private val GreenDeep = Color(0xFF1B8C49)
private val Amber = Color(0xFFE0A93A)
private val Red = Color(0xFFE5534B)
private val White = Color.White

private val VersionTag = "v${BuildConfig.VERSION_NAME}"
private const val SecretMask = "••••••••••••••••"

private val SkipTypography = Typography(
    headlineSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
)

@Composable
fun SkipNetTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = GreenBright,
            onPrimary = Color(0xFF04150C),
            secondary = Green,
            background = Bg,
            onBackground = TextPrimary,
            surface = Card,
            onSurface = TextPrimary,
            surfaceVariant = Field,
            onSurfaceVariant = TextSecondary,
            outline = CardBorder,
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
    var config by remember { mutableStateOf(ProxyController.currentConfig()) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            ProxyController.refreshStats()
            delay(1000)
        }
    }

    // Live session timer, driven by the controller so it survives rotations.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.state, startedAt) {
        while (status.state == EngineState.RUNNING) {
            now = System.currentTimeMillis()
            delay(1000)
        }
        now = System.currentTimeMillis()
    }
    val running = status.state == EngineState.RUNNING
    val elapsed = if (running && startedAt != null) (now - startedAt!!).coerceAtLeast(0L) else 0L
    val timerText = formatDuration(elapsed)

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

    Box(Modifier.fillMaxSize().background(Bg)) {
        PatternBackground()
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Header(status)
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> DashboardTab(
                        modifier = Modifier.fillMaxSize(),
                        config = config,
                        status = status,
                        stats = stats,
                        running = running,
                        starting = status.state == EngineState.STARTING,
                        timerText = timerText,
                        onToggle = toggleProxy,
                        onCopyLink = copyLink,
                        onOpenTelegram = openTelegram,
                        onRegenerateSecret = regenerateSecret,
                    )
                    1 -> ParamsTab(
                        modifier = Modifier.fillMaxSize(),
                        config = config,
                        onSaved = { config = it },
                    )
                    2 -> LogsTab(modifier = Modifier.fillMaxSize(), logs = logs)
                    else -> InfoTab(modifier = Modifier.fillMaxSize())
                }
            }
            BottomBar(tab) { tab = it }
        }
    }
}

// ---- Background pattern (subtle triangles / circles / pluses) ---------------

@Composable
private fun PatternBackground() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val line = Color(0xFF1E1E22)
        val fillSoft = Color(0xFF141417)
        val stroke = Stroke(width = 2.5f)

        drawPath(tri(Offset(0.01f * w, 0.30f * h), Offset(0.34f * w, 0.52f * h), Offset(0.11f * w, 0.60f * h)), fillSoft)
        drawPath(tri(Offset(0.40f * w, 0.10f * h), Offset(0.57f * w, 0.02f * h), Offset(0.59f * w, 0.16f * h)), line, style = stroke)
        drawCircle(fillSoft, radius = 0.16f * w, center = Offset(0.94f * w, 0.05f * h))
        drawCircle(line, radius = 0.10f * w, center = Offset(0.09f * w, 0.45f * h), style = stroke)
        drawPath(tri(Offset(0.82f * w, 0.35f * h), Offset(1.02f * w, 0.45f * h), Offset(0.87f * w, 0.51f * h)), fillSoft)
        drawCircle(fillSoft, radius = 0.15f * w, center = Offset(0.88f * w, 0.82f * h))
        drawCircle(line, radius = 0.085f * w, center = Offset(0.17f * w, 0.88f * h), style = stroke)

        plus(Offset(0.10f * w, 0.15f * h), 0.018f * w, line)
        plus(Offset(0.66f * w, 0.29f * h), 0.016f * w, line)
        plus(Offset(0.92f * w, 0.61f * h), 0.018f * w, line)
        plus(Offset(0.30f * w, 0.74f * h), 0.015f * w, line)
    }
}

private fun tri(a: Offset, b: Offset, c: Offset): Path = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    close()
}

private fun DrawScope.plus(center: Offset, arm: Float, color: Color) {
    drawLine(color, Offset(center.x - arm, center.y), Offset(center.x + arm, center.y), strokeWidth = 2.5f)
    drawLine(color, Offset(center.x, center.y - arm), Offset(center.x, center.y + arm), strokeWidth = 2.5f)
}

// ---- Chrome: header + bottom rail ------------------------------------------

@Composable
private fun Header(status: EngineStatus) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF242428), Color(0xFF141416))))
                .border(1.dp, CardBorder, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("SN", color = TextPrimary, fontWeight = FontWeight.Black, fontSize = 17.sp, letterSpacing = 0.5.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("SkipNetMobile", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            Text("локальный MTProto · WebSocket", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        StatusDot(status.state)
    }
}

@Composable
private fun StatusDot(state: EngineState) {
    val color = statusColor(state)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(statusLabel(state), color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    Column {
        HorizontalDivider(color = CardBorder)
        Row(
            Modifier
                .fillMaxWidth()
                .background(Bg2)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            NavItem(Icons.Outlined.Home, "Прокси", selected == 0, Modifier.weight(1f)) { onSelect(0) }
            NavItem(Icons.Outlined.Tune, "Параметры", selected == 1, Modifier.weight(1f)) { onSelect(1) }
            NavItem(Icons.AutoMirrored.Outlined.Article, "Логи", selected == 2, Modifier.weight(1f)) { onSelect(2) }
            NavItem(Icons.Outlined.Info, "Инфо", selected == 3, Modifier.weight(1f)) { onSelect(3) }
        }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(width = 46.dp, height = 28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (active) Green.copy(alpha = 0.16f) else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (active) GreenBright else TextSecondary,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            fontSize = 10.sp,
            color = if (active) GreenBright else TextSecondary,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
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
    running: Boolean,
    starting: Boolean,
    timerText: String,
    onToggle: () -> Unit,
    onCopyLink: () -> Unit,
    onOpenTelegram: () -> Unit,
    onRegenerateSecret: () -> Unit,
) {
    var showSecret by remember { mutableStateOf(false) }
    var confirmRegen by remember { mutableStateOf(false) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ConnectHero(running, starting, timerText, onToggle)
        TelegramBanner(running, starting, config.endpoint(), onToggle)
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
        Spacer(Modifier.height(10.dp))
    }

    if (confirmRegen) {
        AlertDialog(
            onDismissRequest = { confirmRegen = false },
            containerColor = Card,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Новый секрет?") },
            text = { Text("Ссылка изменится, и Telegram нужно будет добавить прокси заново.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRegen = false
                    onRegenerateSecret()
                }) { Text("Создать", color = GreenBright, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRegen = false }) { Text("Отмена", color = TextSecondary) }
            },
        )
    }
}

@Composable
private fun ConnectHero(running: Boolean, starting: Boolean, timerText: String, onToggle: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "TELEGRAM",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.5.sp,
            color = TextSecondary,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            when {
                running -> "ПОДКЛЮЧЕНО"
                starting -> "ЗАПУСК…"
                else -> "НЕ ПОДКЛЮЧЕНО"
            },
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = if (running) GreenBright else TextPrimary,
        )
        Spacer(Modifier.height(18.dp))
        BigPowerButton(running, starting, onToggle)
        Spacer(Modifier.height(16.dp))
        Text(
            timerText,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.sp,
            color = if (running) TextPrimary else TextTertiary,
        )
        Spacer(Modifier.height(4.dp))
        Text(VersionTag, fontSize = 11.sp, color = TextTertiary)
    }
}

@Composable
private fun BigPowerButton(running: Boolean, starting: Boolean, onToggle: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "glow")
    val glow by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (running) 1f else 0f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "glowAlpha",
    )
    val scale by animateFloatAsState(if (running) 1f else 0.97f, label = "scale")
    val ringColor = if (running) GreenBright.copy(alpha = 0.25f + 0.25f * glow) else CardBorder

    Box(Modifier.size(216.dp), contentAlignment = Alignment.Center) {
        if (running) {
            Box(
                Modifier
                    .size(216.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(GreenBright.copy(alpha = 0.18f + 0.10f * glow), Color.Transparent),
                        ),
                    ),
            )
        }
        Box(
            Modifier
                .size(196.dp)
                .clip(CircleShape)
                .border(1.dp, ringColor, CircleShape),
        )
        Box(
            Modifier
                .size(174.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(CircleShape)
                .background(
                    if (running) {
                        Brush.linearGradient(listOf(GreenBright, GreenDeep))
                    } else {
                        Brush.linearGradient(listOf(Color(0xFF202024), Color(0xFF141416)))
                    },
                )
                .border(1.dp, if (running) White.copy(alpha = 0.16f) else FieldBorder, CircleShape)
                .clickable(onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            when {
                starting -> CircularProgressIndicator(
                    color = White,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(46.dp),
                )
                running -> Icon(
                    Icons.Outlined.Pause,
                    contentDescription = "Остановить прокси",
                    tint = White,
                    modifier = Modifier.size(70.dp),
                )
                else -> Icon(
                    Icons.Outlined.PlayArrow,
                    contentDescription = "Запустить прокси",
                    tint = TextPrimary,
                    modifier = Modifier.size(70.dp),
                )
            }
        }
    }
}

@Composable
private fun TelegramBanner(running: Boolean, starting: Boolean, endpoint: String, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val bg = if (running) {
        Brush.linearGradient(listOf(Color(0xFF1E9E4A), Color(0xFF25B85E)))
    } else {
        Brush.linearGradient(listOf(Card, Card))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, if (running) White.copy(alpha = 0.12f) else CardBorder, shape)
            .padding(16.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(White.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Telegram", color = White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(
                        endpoint,
                        color = White.copy(alpha = 0.82f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    DarkSwitch(checked = running, onChange = { onToggle() }, onBanner = true)
                    Spacer(Modifier.height(4.dp))
                    Text(VersionTag, color = White.copy(alpha = 0.7f), fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    running -> "Включено"
                    starting -> "Запуск…"
                    else -> "Выключено"
                },
                color = White.copy(alpha = 0.95f),
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
            )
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
        SectionTitle("Подключение")
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Field,
            border = BorderStroke(1.dp, FieldBorder),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                displayLink,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolButton(
                icon = if (showSecret) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                description = "Показать секрет",
                onClick = onToggleSecret,
                modifier = Modifier.weight(1f),
            )
            ToolButton(Icons.Outlined.ContentCopy, "Копировать", onCopyLink, Modifier.weight(1f))
            ToolButton(Icons.AutoMirrored.Outlined.OpenInNew, "Открыть в Telegram", onOpenTelegram, Modifier.weight(1f))
            ToolButton(Icons.Outlined.Refresh, "Новый секрет", onRegenerate, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Вставьте ссылку в Telegram → Настройки → Продвинутые настройки → Тип соединения, или нажмите ↗ для автоматического подключения.",
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun ToolButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = Field,
        border = BorderStroke(1.dp, FieldBorder),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, tint = TextPrimary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun DashboardParamsCard(config: ProxyConfig, showSecret: Boolean, onToggleSecret: () -> Unit) {
    CardBox {
        SectionTitle("Параметры")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("Хост")
                Spacer(Modifier.height(6.dp))
                ReadonlyField(config.host)
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("Порт")
                Spacer(Modifier.height(6.dp))
                ReadonlyField(config.port.toString())
            }
        }
        Spacer(Modifier.height(12.dp))
        FieldLabel("Секретный ключ (32-hex MTProto)")
        Spacer(Modifier.height(6.dp))
        SecretField(config.secretHex, showSecret, onToggleSecret)
    }
}

@Composable
private fun SecretField(secret: String, show: Boolean, onToggle: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Field,
        border = BorderStroke(1.dp, FieldBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (show) secret else SecretMask,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .clickable(onClick = onToggle)
                    .padding(8.dp),
            ) {
                Icon(
                    if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Показать секрет",
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun StatsCard(stats: StatsSnapshot) {
    CardBox {
        SectionTitle("Статистика")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Активных", stats.activeConnections.toString(), Modifier.weight(1f))
            StatTile("WS", stats.wsConnections.toString(), Modifier.weight(1f))
            StatTile("CF", stats.cfConnections.toString(), Modifier.weight(1f))
            StatTile("TCP", stats.tcpFallbackConnections.toString(), Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Принято", humanBytes(stats.bytesUp), Modifier.weight(1f))
            StatTile("Отдано", humanBytes(stats.bytesDown), Modifier.weight(1f))
            StatTile("Ошибок", stats.badHandshakes.toString(), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Field,
        border = BorderStroke(1.dp, FieldBorder),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(value, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
            Text(label, color = TextTertiary, fontSize = 10.sp, maxLines = 1)
        }
    }
}

// ---- Parameters tab --------------------------------------------------------

@Composable
private fun ParamsTab(modifier: Modifier, config: ProxyConfig, onSaved: (ProxyConfig) -> Unit) {
    val context = LocalContext.current
    var portText by remember(config) { mutableStateOf(config.port.toString()) }
    var cf by remember(config) { mutableStateOf(config.fallbackCf) }
    var tcp by remember(config) { mutableStateOf(config.fallbackTcp) }
    var debug by remember(config) { mutableStateOf(config.debugLogs) }
    var cfDomains by remember(config) { mutableStateOf(ProxyController.cfDomainsText()) }
    var domainStatus by remember { mutableStateOf(ProxyController.cfDomainsSummary()) }
    var domainsRefreshing by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CardBox {
            SectionTitle("Прокси")
            Spacer(Modifier.height(12.dp))
            FieldLabel("Хост")
            Spacer(Modifier.height(6.dp))
            ReadonlyField("127.0.0.1")
            Spacer(Modifier.height(12.dp))
            DarkTextField(
                value = portText,
                onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                label = "Порт",
                keyboardType = KeyboardType.Number,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Порт должен совпадать с портом в ссылке Telegram.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            SectionTitle("Маршруты")
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                title = "Cloudflare fallback",
                subtitle = "Пробовать CF WebSocket, если прямой WS недоступен",
                checked = cf,
                onCheckedChange = { cf = it },
            )
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            SwitchRow(
                title = "TCP fallback",
                subtitle = "Прямое TCP-подключение к DC Telegram",
                checked = tcp,
                onCheckedChange = { tcp = it },
            )
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            SwitchRow(
                title = "Отладочные логи",
                subtitle = "Подробные сообщения о соединениях",
                checked = debug,
                onCheckedChange = { debug = it },
            )
        }

        CardBox {
            SectionTitle("CF-домены")
            Spacer(Modifier.height(8.dp))
            DarkTextField(
                value = cfDomains,
                onValueChange = { cfDomains = it },
                label = "Свои домены (по одному в строке)",
                singleLine = false,
                minLines = 3,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Пусто — используется встроенный список. Домены должны быть проксированы через Cloudflare.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                domainStatus,
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    if (domainsRefreshing) return@OutlinedButton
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
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FieldBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
            ) {
                if (domainsRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = TextSecondary,
                    )
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (domainsRefreshing) "Обновляю…" else "Обновить из GitHub")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Список обновляется автоматически раз в сутки при запуске прокси.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            SectionTitle("Секрет")
            Spacer(Modifier.height(10.dp))
            SecretField(config.secretHex, showSecret, onToggle = { showSecret = !showSecret })
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    ProxyController.regenerateSecret()
                    onSaved(ProxyController.currentConfig())
                    Toast.makeText(context, "Новый секрет создан", Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FieldBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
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
                ).onSuccess {
                    onSaved(ProxyController.currentConfig())
                    Toast.makeText(context, "Сохранено", Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(context, it.message ?: "Ошибка сохранения", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = White),
        ) {
            Text("Сохранить настройки", fontWeight = FontWeight.Bold)
        }

        Text(
            "Используется обычная dd-ссылка: Telegram подключается к 127.0.0.1, поэтому Fake TLS (ee-секрет) не нужен.",
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 24.dp),
        )
    }
}

// ---- Logs tab --------------------------------------------------------------

@Composable
private fun LogsTab(modifier: Modifier, logs: List<LogEntry>) {
    val listState = rememberLazyListState()
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.lastIndex)
        }
    }
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Журнал", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.width(8.dp))
            Text("${logs.size}/400", color = TextTertiary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { ProxyController.clearLogs() }) {
                Text("Очистить", color = GreenBright)
            }
        }
        Surface(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF0B0B0D),
            border = BorderStroke(1.dp, CardBorder),
        ) {
            if (logs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Пока пусто. Запустите прокси.", color = TextTertiary)
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(logs) { entry -> LogRow(entry) }
                }
            }
        }
    }
}

@Composable
private fun LogRow(entry: LogEntry) {
    val color = levelColor(entry.level)
    val time = remember(entry.time) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(entry.time))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(time, color = TextTertiary, fontFamily = FontFamily.Monospace, fontSize = 10.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            levelLabel(entry.level),
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            entry.message,
            color = TextPrimary.copy(alpha = 0.9f),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 16.sp,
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
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CardBox {
            SectionTitle("О приложении")
            Spacer(Modifier.height(10.dp))
            Text(
                "SkipNetMobile — локальный MTProto‑прокси для Android. Повторяет поведение " +
                    "tg‑ws‑proxy v1.12.0: принимает obfuscated MTProto handshake от Telegram и " +
                    "уводит трафик в DC через WebSocket, с fallback на Cloudflare и TCP.",
                color = TextPrimary.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        CardBox {
            SectionTitle("Как подключить")
            Spacer(Modifier.height(10.dp))
            Step("1", "Запустите прокси и разрешите уведомление.")
            Step("2", "Нажмите «В Telegram» и подтвердите добавление прокси.")
            Step("3", "Оставьте приложение в фоне — прокси работает через foreground‑сервис.")
            Spacer(Modifier.height(8.dp))
            Text(
                "Приложение не является VPN и не расшифровывает переписку: MTProto‑трафик остаётся зашифрованным.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        CardBox {
            SectionTitle("Ограничения")
            Spacer(Modifier.height(10.dp))
            Bullet("Fake TLS (ee‑секрет) не используется: он нужен для внешних прокси, а локальный listener доступен только с этого телефона.")
            Bullet("Нет пула WebSocket‑соединений и HTTP/2 media‑транспорта.")
            Bullet("CF‑домены обновляются из GitHub раз в сутки; без сети используется встроенный список.")
        }

        CardBox {
            SectionTitle("Совместимость")
            Spacer(Modifier.height(10.dp))
            InfoRow("Протокол", "tg‑ws‑proxy v1.12.0", mono = true)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Версия", VersionTag, mono = true)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Автор", "Nazar Osadchiy", mono = false)
            HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
            InfoRow("Лицензия", "MIT", mono = false)
        }
        Text(
            "© 2026 Nazar Osadchiy",
            color = TextTertiary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun Step(number: String, text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Green.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, color = GreenBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextPrimary.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(TextTertiary)
        )
        Spacer(Modifier.width(10.dp))
        Text(text, color = TextPrimary.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
    }
}

// ---- Shared building blocks ------------------------------------------------

@Composable
private fun CardBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Card,
        border = BorderStroke(1.dp, CardBorder),
    ) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = TextPrimary, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun ReadonlyField(value: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Field,
        border = BorderStroke(1.dp, FieldBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            value,
            color = TextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
        )
    }
}

@Composable
private fun DarkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = minLines,
        maxLines = if (singleLine) 1 else 5,
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        trailingIcon = trailingIcon,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedContainerColor = Field,
            unfocusedContainerColor = Field,
            focusedBorderColor = GreenBright,
            unfocusedBorderColor = FieldBorder,
            cursorColor = GreenBright,
            focusedLabelColor = TextSecondary,
            unfocusedLabelColor = TextTertiary,
        ),
    )
}

@Composable
private fun DarkSwitch(checked: Boolean, onChange: (Boolean) -> Unit, onBanner: Boolean = false) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = White,
            checkedTrackColor = if (onBanner) White.copy(alpha = 0.35f) else Green,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = White.copy(alpha = 0.9f),
            uncheckedTrackColor = Color(0xFF2A2A30),
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextTertiary, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        DarkSwitch(checked = checked, onChange = onCheckedChange)
    }
}

@Composable
private fun InfoRow(label: String, value: String, mono: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextSecondary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.4f))
        Text(
            value,
            color = TextPrimary,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.6f),
        )
    }
}

// ---- Helpers ---------------------------------------------------------------

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun statusLabel(state: EngineState): String = when (state) {
    EngineState.RUNNING -> "Работает"
    EngineState.STARTING -> "Запуск"
    EngineState.ERROR -> "Ошибка"
    EngineState.STOPPED -> "Остановлен"
}

private fun statusColor(state: EngineState): Color = when (state) {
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

private fun humanBytes(n: Long): String {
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
