package com.skipnet.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skipnet.mobile.LogEntry
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.EngineStatus
import com.skipnet.mobile.core.dpi.DpiPreset
import com.skipnet.mobile.core.dpi.DpiStatsSnapshot
import com.skipnet.mobile.dpi.DpiController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Details shown under the [DPI-VPN] details tab on the dashboard.
 *
 * Switching this tab never changes the running mode: it only selects which
 * information is displayed.
 */
@Composable
internal fun DpiDetails(
    status: EngineStatus,
    stats: DpiStatsSnapshot,
    logs: List<LogEntry>,
    running: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DpiOverviewCard(status, running)
        DpiProfileCard(running)
        DpiStatsCard(stats)
        DpiEventsCard(logs)
    }
}

@Composable
private fun DpiOverviewCard(status: EngineStatus, running: Boolean) {
    CardBox {
        CardTitle("Режим DPI-VPN")
        Spacer(Modifier.height(12.dp))
        Text(
            "Обход DPI для всех приложений на телефоне. Трафик проходит через локальный " +
                "туннель и обрабатывается движком byedpi (MIT). Telegram-прокси при этом " +
                "работает независимо и не отключается.",
            color = TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Bullet("TUN → hev-socks5-tunnel → 127.0.0.1 → ciadpi → Интернет.")
        Bullet("Приложение исключено из туннеля, чтобы не было петли.")
        Bullet("Остановка DPI-VPN не влияет на Telegram и наоборот.")
        if (status.state == EngineState.ERROR) {
            Spacer(Modifier.height(10.dp))
            Text(
                status.detail,
                color = Red,
                style = MaterialTheme.typography.bodySmall,
            )
        } else if (running) {
            Spacer(Modifier.height(10.dp))
            Text(
                status.detail,
                color = GreenBright,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun DpiProfileCard(running: Boolean) {
    var preset by remember { mutableStateOf(DpiController.preset()) }
    var customText by remember { mutableStateOf(DpiController.customArgsText()) }
    var useCustom by remember { mutableStateOf(DpiController.useCustomArgs()) }
    var debug by remember { mutableStateOf(DpiController.debugLogs()) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    CardBox {
        CardTitle("Профиль обхода")
        Spacer(Modifier.height(4.dp))
        Text(
            "Профиль задаёт, как движок фрагментирует TLS ClientHello. Если сайты " +
                "не открываются, попробуйте другой профиль.",
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(14.dp))

        DpiPreset.entries.forEach { item ->
            PresetRow(
                preset = item,
                selected = !useCustom && preset == item,
                onClick = {
                    preset = item
                    useCustom = false
                    message = null
                },
            )
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(6.dp))
        SwitchRow(
            title = "Свои аргументы",
            subtitle = "Заменить профиль ручным списком флагов ciadpi",
            checked = useCustom,
            onCheckedChange = {
                useCustom = it
                message = null
            },
        )
        if (useCustom) {
            Spacer(Modifier.height(10.dp))
            DarkTextField(
                value = customText,
                onValueChange = {
                    customText = it
                    message = null
                },
                label = "Аргументы (через пробел или с новой строки)",
                singleLine = false,
                minLines = 2,
                mono = true,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Пример: --split 1 --disorder 1 --fake 1 --ttl 8. " +
                    "Флаги -i, -p, -D, -E, -P, -C и файловые пути запрещены.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Spacer(Modifier.height(12.dp))
        SwitchRow(
            title = "Подробный журнал",
            subtitle = "Добавлять отладочный вывод ciadpi в журнал",
            checked = debug,
            onCheckedChange = {
                debug = it
                message = null
            },
        )

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val result = DpiController.saveProfile(
                    preset = preset,
                    customArgsText = customText,
                    useCustomArgs = useCustom,
                    debugLogs = debug,
                )
                messageIsError = result.isFailure
                message = result.fold(
                    onSuccess = {
                        if (running) "Сохранено. Перезапустите DPI-VPN, чтобы применить."
                        else "Сохранено"
                    },
                    onFailure = { it.message ?: "Некорректные аргументы" },
                )
            },
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = TextPrimary,
                contentColor = Color(0xFF0A0A0A),
            ),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) {
            Text("Сохранить профиль", style = MaterialTheme.typography.labelLarge)
        }
        message?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                it,
                color = if (messageIsError) Red else GreenBright,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun PresetRow(preset: DpiPreset, selected: Boolean, onClick: () -> Unit) {
    val background by animateColorAsState(
        targetValue = if (selected) Color(0x1F4CD47D) else Color(0x0FFFFFFF),
        animationSpec = tween(220),
        label = "preset-background",
    )
    val dotColor by animateColorAsState(
        targetValue = if (selected) GreenBright else StrokeColor,
        animationSpec = tween(220),
        label = "preset-dot",
    )
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = background,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    preset.title,
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    preset.description,
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Outlined.Check,
                    contentDescription = null,
                    tint = GreenBright,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun DpiStatsCard(stats: DpiStatsSnapshot) {
    CardBox {
        CardTitle("Статистика DPI-VPN")
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DpiStatItem("Отправлено", humanBytes(stats.txBytes), Modifier.weight(1f))
            DpiStatItem("Получено", humanBytes(stats.rxBytes), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DpiStatItem("Пакеты TX", stats.txPackets.toString(), Modifier.weight(1f))
            DpiStatItem("Пакеты RX", stats.rxPackets.toString(), Modifier.weight(1f))
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = CardBorder)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            DpiStatItem("Всего", humanBytes(stats.totalBytes), Modifier.weight(1f))
            DpiStatItem("Туннель", if (stats.totalBytes > 0) "активен" else "нет данных", Modifier.weight(1f))
        }
    }
}

@Composable
private fun DpiStatItem(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            label,
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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

@Composable
private fun DpiEventsCard(logs: List<LogEntry>) {
    CardBox {
        CardTitle("События DPI-VPN")
        Spacer(Modifier.height(10.dp))
        if (logs.isEmpty()) {
            Text(
                "Пока пусто. Включите DPI-VPN, чтобы увидеть события.",
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            val recent = logs.takeLast(8)
            recent.forEachIndexed { index, entry ->
                DpiEventRow(entry)
                if (index != recent.lastIndex) {
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = CardBorder)
                }
            }
        }
    }
}

@Composable
private fun DpiEventRow(entry: LogEntry) {
    val time = remember(entry.time) {
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(entry.time))
    }
    Row(verticalAlignment = Alignment.Top) {
        Text(
            time,
            color = TextTertiary,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            entry.message,
            color = TextPrimary.copy(alpha = 0.9f),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

