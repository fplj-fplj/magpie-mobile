package cc.fplj.magpiemobile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import cc.fplj.magpiemobile.core.ProviderSummary
import cc.fplj.magpiemobile.theme.UiSpacing

internal const val PROVIDER_PAGE_SIZE = 12

internal enum class ProviderFilter(val title: String) {
    ALL("全部"), AVAILABLE("可用"), INCOMPLETE("待配置"), DISABLED("停用"),
}

/** Reflect only what the last provider listing exposed. Searching never performs discovery. */
internal class ProviderListing(val provider: ProviderSummary) {
    val enabledIds = savedEnabledProviderModelIds(provider).toSet()
    val category = when {
        provider.off || provider.noModels -> ProviderFilter.DISABLED
        enabledIds.isEmpty() -> ProviderFilter.INCOMPLETE
        else -> ProviderFilter.AVAILABLE
    }

    fun match(term: String): ProviderMatch? {
        if (term.isBlank() || provider.name.contains(term, true) || provider.id.contains(term, true) ||
            provider.api?.label?.contains(term, true) == true) {
            return ProviderMatch(this)
        }
        val model = provider.models.firstOrNull { it.id.contains(term, true) || it.name.contains(term, true) }
            ?: return null
        val label = if (model.name.contains(term, true)) model.name else model.id
        return ProviderMatch(this, label, model.id in enabledIds)
    }
}

internal data class ProviderMatch(
    val listing: ProviderListing,
    val matchedModel: String? = null,
    val modelEnabled: Boolean = false,
)

internal fun List<ProviderMatch>.forFilter(filter: ProviderFilter): List<ProviderMatch> =
    if (filter == ProviderFilter.ALL) this else this.filter { it.listing.category == filter }

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ProviderDirectory(
    providers: List<ProviderSummary>,
    listReady: Boolean,
    loading: Boolean,
    allowRefresh: Boolean,
    allowEdit: Boolean,
    browserAvailable: Boolean,
    recoveryRequired: Boolean,
    message: String,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (ProviderSummary) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ProviderFilter.ALL) }
    val index = remember(providers) { providers.map(::ProviderListing) }
    val term = search.trim()
    val matches = remember(index, term) { index.mapNotNull { it.match(term) } }
    val results = remember(matches, filter) { matches.forFilter(filter) }
    var page by remember(index, term, filter) { mutableIntStateOf(0) }
    val start = page.coerceIn(0, (results.size - 1).coerceAtLeast(0) / PROVIDER_PAGE_SIZE) * PROVIDER_PAGE_SIZE
    val last = minOf(start + PROVIDER_PAGE_SIZE, results.size)
    val focus = LocalFocusManager.current
    val firstResult = remember { BringIntoViewRequester() }
    var scrollToPage by remember { mutableStateOf(false) }
    LaunchedEffect(page, scrollToPage) {
        if (scrollToPage) {
            firstResult.bringIntoView()
            scrollToPage = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UiSpacing.inset)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onRefresh, enabled = allowRefresh, modifier = Modifier.heightIn(min = UiSpacing.touch)) {
                AppIcon(AppSymbol.REFRESH)
                Spacer(Modifier.width(UiSpacing.small))
                Text(if (recoveryRequired) "核对结果" else "刷新")
            }
            Button(
                onClick = onAdd, enabled = allowEdit, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = UiSpacing.touch),
            ) {
                AppIcon(AppSymbol.ADD)
                Spacer(Modifier.width(UiSpacing.small))
                Text("添加")
            }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(
            message, style = MaterialTheme.typography.bodySmall,
            color = if (!listReady && !loading) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (listReady && providers.isEmpty()) {
            ProviderFormGroup(
                title = "还没有提供商",
                supporting = "选择官方模板或自定义连接，添加后即可选择聊天模型。",
            ) {
                Button(
                    enabled = allowEdit, onClick = onAdd,
                    modifier = Modifier.fillMaxWidth().heightIn(min = UiSpacing.touch),
                ) {
                    AppIcon(AppSymbol.ADD)
                    Spacer(Modifier.width(UiSpacing.small))
                    Text("添加第一个提供商")
                }
            }
        }
        if (providers.isEmpty()) return@Column
        if (!listReady) Text("上次读取的列表 · 等待重新确认", style = MaterialTheme.typography.bodySmall)
        ListSearchField(search, { search = it }, "搜索提供商或模型", Modifier.testTag("provider-search"))
        DirectoryFilters(matches, filter, Modifier.bringIntoViewRequester(firstResult)) {
            focus.clearFocus()
            filter = it
        }
        if (results.isEmpty()) {
            ProviderFormGroup(title = "没有匹配项") {
                Text("试试其他名称、模型 ID 或状态。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = {
                    focus.clearFocus()
                    search = ""
                    filter = ProviderFilter.ALL
                }) { Text("重置筛选") }
            }
        }
        results.subList(start, last).forEach { match ->
            val provider = match.listing.provider
            key(provider.id) {
                ProviderRow(
                    match = match,
                    enabled = allowEdit && (provider.editable || browserAvailable),
                    onClick = {
                        focus.clearFocus()
                        onOpen(provider)
                    },
                )
            }
        }
        if (results.size > PROVIDER_PAGE_SIZE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                AppIconButton(enabled = page > 0, onClick = { page = start / PROVIDER_PAGE_SIZE - 1; scrollToPage = true }) {
                    AppIcon(AppSymbol.BACK, description = "上一页")
                }
                Text("${start + 1}–$last / ${results.size}", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                AppIconButton(enabled = last < results.size, onClick = { page = start / PROVIDER_PAGE_SIZE + 1; scrollToPage = true }) {
                    AppIcon(AppSymbol.NEXT, description = "下一页")
                }
            }
        }
    }
}

@Composable
private fun DirectoryFilters(
    matches: List<ProviderMatch>,
    selected: ProviderFilter,
    modifier: Modifier,
    onSelect: (ProviderFilter) -> Unit,
) {
    val counts = remember(matches) { matches.groupingBy { it.listing.category }.eachCount() }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columns = if (maxWidth < UiSpacing.metricRowWidth * LocalDensity.current.fontScale) 2 else 4
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
            ProviderFilter.entries.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UiSpacing.tiny)) {
                    row.forEach { item ->
                        val count = if (item == ProviderFilter.ALL) matches.size else counts[item] ?: 0
                        val active = selected == item
                        Surface(
                            selected = active, onClick = { onSelect(item) },
                            modifier = Modifier.weight(1f).testTag("provider-filter-${item.name}")
                                .semantics { role = Role.RadioButton },
                            color = if (active) colors.primaryContainer else colors.surfaceContainerLow,
                            contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Column(
                                Modifier.heightIn(min = UiSpacing.touch).padding(vertical = UiSpacing.tiny),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(count.toString(), style = MaterialTheme.typography.titleMedium)
                                Text(item.title, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}
