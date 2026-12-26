package cc.fplj.magpiemobile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cc.fplj.magpiemobile.core.CatalogModel
import cc.fplj.magpiemobile.core.ModelSpeed
import cc.fplj.magpiemobile.core.UsageInsightEndpoint
import cc.fplj.magpiemobile.core.UsageRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UsageUiState(
    val loading: Boolean = false,
    val requests: List<UsageRecord> = emptyList(),
    val requestLimit: Int = 5,
    val error: String = "",
    val insightsLoading: Boolean = false,
    /** 原始洞察 JSON；上游 schema 未钉死，UI 侧弹性解析展示。 */
    val heatmapJson: String = "",
    val quotasJson: String = "",
    val historyJson: String = "",
    val summaryJson: String = "",
    val insightsError: String = "",
    /** 本周模型速度（/api/model-speeds）：provider/model → ttft/tps/n；解析失败为空表。 */
    val speeds: Map<String, ModelSpeed> = emptyMap(),
    /** models.dev 已同步目录（/api/catalog/models）；只读元数据。 */
    val catalog: List<CatalogModel> = emptyList(),
    val catalogLoading: Boolean = false,
    val catalogLoaded: Boolean = false,
    val catalogError: Boolean = false,
) {
    val busy: Boolean get() = loading || insightsLoading || catalogLoading
}

/**
 * Manages request audit trail and usage statistics for the Gateway Dashboard.
 * Bounded & safe: never requests or retains request/response payloads or tokens.
 */
class UsageViewModel(
    private val requestsReader: suspend (Int) -> List<UsageRecord> = { limit ->
        withContext(Dispatchers.IO) { NativeCoreSession.managementClient().recentRequests(limit) }
    },
    private val insightsReader: suspend (UsageInsightEndpoint) -> String = { endpoint ->
        withContext(Dispatchers.IO) { NativeCoreSession.managementClient().usageInsight(endpoint) }
    },
    private val summaryReader: suspend (String) -> String = { period ->
        withContext(Dispatchers.IO) { NativeCoreSession.managementClient().usageSummary(period) }
    },
    private val speedsReader: suspend () -> Map<String, ModelSpeed> = {
        withContext(Dispatchers.IO) { NativeCoreSession.managementClient().modelSpeeds() }
    },
    private val catalogReader: suspend () -> List<CatalogModel> = {
        withContext(Dispatchers.IO) { NativeCoreSession.managementClient().catalogModels() }
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val mutable = MutableStateFlow(UsageUiState())
    val state = mutable.asStateFlow()
    private var requestGeneration = 0L
    private var insightsGeneration = 0L
    private var requestsJob: Job? = null
    private var insightsJob: Job? = null
    private var catalogJob: Job? = null
    private var catalogGeneration = 0L
    private var owner: Long? = null

    /** Keep data across Activity recreation, but invalidate reads when the core session changes. */
    fun attach(session: Long?) {
        if (owner == session) return
        owner = session
        clear()
    }

    fun refresh(limit: Int = 5) {
        val boundedLimit = limit.coerceIn(1, 50)
        val generation = ++requestGeneration
        requestsJob?.cancel()
        mutable.update { it.copy(loading = true, error = "") }
        requestsJob = viewModelScope.launch {
            try {
                val list = requestsReader(boundedLimit).take(boundedLimit)
                if (generation == requestGeneration) {
                    mutable.update { it.copy(loading = false, requests = list, requestLimit = boundedLimit) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == requestGeneration) {
                    mutable.update { it.copy(loading = false, error = e.message ?: "读取近期请求失败") }
                }
            }
        }
    }

    fun clear() {
        ++requestGeneration
        ++insightsGeneration
        ++catalogGeneration
        requestsJob?.cancel()
        insightsJob?.cancel()
        catalogJob?.cancel()
        mutable.update { UsageUiState() }
    }

    /** Read only the core's existing reference catalog. It is not a provider discovery. */
    fun loadCatalog() {
        if (owner == null || mutable.value.catalogLoading) return
        val generation = ++catalogGeneration
        mutable.update { it.copy(catalogLoading = true, catalogError = false) }
        catalogJob = viewModelScope.launch {
            try {
                val entries = catalogReader()
                if (generation == catalogGeneration) {
                    mutable.update { it.copy(catalog = entries, catalogLoading = false, catalogLoaded = true) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (generation == catalogGeneration) {
                    mutable.update { it.copy(catalogLoading = false, catalogError = true) }
                }
            }
        }
    }

    /** 拉取用量洞察（热力图 + 额度配额 + 额度历史）；只读端点，失败不阻塞主状态。 */
    fun loadInsights() {
        if (mutable.value.insightsLoading) return
        val generation = ++insightsGeneration
        mutable.update { it.copy(insightsLoading = true, insightsError = "") }
        insightsJob = viewModelScope.launch {
            try {
                val heatmap = withContext(ioDispatcher) { insightsReader(UsageInsightEndpoint.HEATMAP) }
                val quotas = withContext(ioDispatcher) { insightsReader(UsageInsightEndpoint.QUOTAS) }
                val history = withContext(ioDispatcher) { insightsReader(UsageInsightEndpoint.QUOTAS_HISTORY) }
                val summary = withContext(ioDispatcher) { summaryReader("today") }
                // 速度数据单点失败只清空自身，不影响主洞察。
                val speeds = try { speedsReader() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyMap() }
                if (generation == insightsGeneration) {
                    mutable.update { it.copy(insightsLoading = false, heatmapJson = heatmap, quotasJson = quotas, historyJson = history, summaryJson = summary, speeds = speeds) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (generation == insightsGeneration) {
                    mutable.update { it.copy(insightsLoading = false, insightsError = e.message ?: "读取用量洞察失败") }
                }
            }
        }
    }
}
