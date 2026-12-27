package cc.fplj.magpiemobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cc.fplj.magpiemobile.core.UsageRecord
import cc.fplj.magpiemobile.theme.UiSpacing
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

internal enum class RequestOutcome(val label: String) {
    SUCCESS("成功"), ERROR("异常"), CANCELED("已取消"), UNKNOWN("状态未知"),
}

internal val UsageRecord.outcome: RequestOutcome get() = when {
    canceled -> RequestOutcome.CANCELED
    hasError || statusCode in 400..599 -> RequestOutcome.ERROR
    statusCode in 200..299 -> RequestOutcome.SUCCESS
    else -> RequestOutcome.UNKNOWN
}

internal data class RequestSummary(
    val counts: Map<RequestOutcome, Int>,
    val durationSamples: Int,
    val meanMs: Long?,
    val tokenSamples: Int,
    val tokens: Long?,
)

internal fun summarizeRequests(records: List<UsageRecord>): RequestSummary {
    val timed = records.filter { it.durationKnown && it.durationMs >= 0 }
    val measured = records.filter { it.tokensKnown && it.totalTokens >= 0 }
    return RequestSummary(
        counts = records.groupingBy { it.outcome }.eachCount(),
        durationSamples = timed.size,
        meanMs = if (timed.isEmpty()) null else timed.map { it.durationMs }.average().roundToLong(),
        tokenSamples = measured.size,
        tokens = measured.takeIf { it.isNotEmpty() }?.sumOf { it.totalTokens.toLong() },
    )
}

private val requestClock = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
internal fun requestTime(timestamp: String, zone: ZoneId = ZoneId.systemDefault()): String = try {
    OffsetDateTime.parse(timestamp).atZoneSameInstant(zone).format(requestClock)
} catch (_: java.time.DateTimeException) {
    "时间未知"
}

@Composable
internal fun RecentRequestsCard(
    clientReady: Boolean,
    viewModel: UsageViewModel,
    usageState: UsageUiState,
) {
    RequestActivity(clientReady, usageState, onRefresh = viewModel::refresh)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RequestActivity(
    clientReady: Boolean,
    state: UsageUiState,
    onRefresh: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ContentCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("近期请求", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (clientReady) AppIconButton(
                enabled = !state.loading, onClick = { onRefresh(state.requestLimit) },
            ) { AppIcon(AppSymbol.REFRESH, description = "刷新近期请求") }
        }
        if (!clientReady) {
            Text("连接网关后可查看本机请求记录。", style = MaterialTheme.typography.bodyMedium)
            return@ContentCard
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(UiSpacing.small)) {
            for (limit in listOf(5, 20, 50)) {
                FilterChip(
                    selected = state.requestLimit == limit,
                    enabled = !state.loading,
                    onClick = { if (limit != state.requestLimit) onRefresh(limit) },
                    label = { Text("$limit 条") },
                    modifier = Modifier.heightIn(min = UiSpacing.touch),
                )
            }
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.error.isNotBlank()) {
            Text(
                if (state.requests.isEmpty()) "读取失败，请重试。" else "刷新失败，仍显示上次的记录。",
                color = colors.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        val records = state.requests
        if (records.isEmpty()) {
            if (!state.loading && state.error.isBlank()) {
                Text("暂无请求。使用模型后，点右上角刷新。", style = MaterialTheme.typography.bodyMedium)
            }
            return@ContentCard
        }
        val summary = remember(records) { summarizeRequests(records) }
        var filter by remember(records) { mutableStateOf<RequestOutcome?>(null) }
        val filtered = remember(records, filter) {
            if (filter == null) records else records.filter { it.outcome == filter }
        }
        var visible by remember(filtered) { mutableIntStateOf(5) }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.card),
            verticalArrangement = Arrangement.spacedBy(UiSpacing.small),
        ) {
            RequestMetric(summary.meanMs?.let { "$it ms" } ?: "—", "平均耗时", summary.durationSamples, records.size)
            RequestMetric(summary.tokens?.toString() ?: "—", "总 Token", summary.tokenSamples, records.size)
        }
        if (summary.durationSamples > 0) RequestDurations(records, filter)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
        ) {
            FilterChip(
                selected = filter == null, onClick = { filter = null },
                label = { Text("全部 ${records.size}") }, modifier = Modifier.heightIn(min = UiSpacing.touch),
            )
            RequestOutcome.entries.forEach { type ->
                val count = summary.counts[type] ?: return@forEach
                FilterChip(
                    selected = filter == type, onClick = { filter = if (filter == type) null else type },
                    label = { Text("${type.label} $count") },
                    modifier = Modifier.heightIn(min = UiSpacing.touch).testTag("request-filter-${type.name}"),
                )
            }
        }
        filtered.take(visible).forEach { record ->
            HorizontalDivider(color = colors.outlineVariant)
            RequestRow(record)
        }
        if (filtered.size > visible) {
            TextButton(
                onClick = { visible += 10 },
                modifier = Modifier.fillMaxWidth().heightIn(min = UiSpacing.touch),
            ) { Text("显示更多 · 还剩 ${filtered.size - visible} 条") }
        }
    }
}

@Composable
private fun RequestMetric(value: String, label: String, samples: Int, count: Int) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(
            if (samples in 1 until count) "$label · $samples 条" else label,
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RequestDurations(records: List<UsageRecord>, filter: RequestOutcome?) {
    val colors = MaterialTheme.colorScheme
    val peak = records.filter { it.durationKnown }.maxOf { it.durationMs }.coerceAtLeast(0)
    if (peak == 0L) return
    val caption = "耗时 · 峰值 $peak ms"
    Text(caption, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
    Canvas(Modifier.fillMaxWidth().height(52.dp)) {
        val width = size.width / records.size
        val bar = (width * 0.72f).coerceAtMost(24.dp.toPx())
        records.asReversed().forEachIndexed { index, record ->
            val height = if (record.durationKnown) size.height * (record.durationMs.toFloat() / peak) else 0f
            val color = when {
                !record.durationKnown || (filter != null && filter != record.outcome) -> colors.outlineVariant
                record.outcome == RequestOutcome.ERROR -> colors.error
                record.outcome == RequestOutcome.SUCCESS -> colors.primary
                else -> colors.onSurfaceVariant
            }
            val visible = height.coerceIn(UiSpacing.hairline.toPx(), size.height)
            drawRoundRect(
                color = color,
                topLeft = Offset(width * index + (width - bar) / 2f, size.height - visible),
                size = Size(bar, visible), cornerRadius = CornerRadius(2.dp.toPx()),
            )
        }
    }
}

@Composable
private fun RequestRow(record: UsageRecord) {
    val colors = MaterialTheme.colorScheme
    val description = record.outcome.label + if (record.statusCode in 100..599) " · ${record.statusCode}" else ""
    val elapsed = if (record.durationKnown) "${record.durationMs} ms" else "耗时未知"
    val tokens = if (record.tokensKnown) "${record.totalTokens} Token" else "用量未知"
    Column(Modifier.fillMaxWidth().padding(vertical = UiSpacing.tiny), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.small),
            verticalAlignment = Alignment.CenterVertically) {
            Text(record.model.takeUnless { it.isBlank() || it == "unknown" } ?: "未知模型",
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(description, style = MaterialTheme.typography.labelMedium, color = when (record.outcome) {
                RequestOutcome.SUCCESS -> colors.primary
                RequestOutcome.ERROR -> colors.error
                else -> colors.onSurfaceVariant
            })
        }
        Text(
            listOf(record.provider, requestTime(record.timestamp)).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text("$elapsed · $tokens", style = MaterialTheme.typography.labelMedium)
    }
}
