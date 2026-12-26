package cc.fplj.magpiemobile.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class UsageRecord(
    val id: String = "",
    val timestamp: String = "",
    val model: String = "default",
    val provider: String = "",
    val statusCode: Int = 0,
    val durationMs: Long = 0,
    val totalTokens: Int = 0,
    val canceled: Boolean = false,
    val hasError: Boolean = false,
    val tokensKnown: Boolean = totalTokens > 0,
    val durationKnown: Boolean = durationMs > 0,
)

/**
 * 管理面用量客户端：GET /api/usage/requests（仪表盘"近期请求"数据源）。
 *
 * 契约（internal/gui/usage.go，plan.md §3 Usage 行）：
 * 返回形状上游未钉死为稳定 schema——本客户端返回原始 JSON 文本，
 * 并提供弹性安全的指标解析函数；此类仅服务 legacy mobile webGuard 路径。
 *
 * AndroidHost 所有用量请求由 CoreManagementClient 通过 manager header 发送。
 * Legacy mobile 模式仍使用 adminCookie；两套凭据绝不混用：
 * 网关走 gatewayKey——此约束由参数类型强制（见 request 方法签名）。
 */
class UsageClient(private val config: GatewayConfig) {

    private val json = Json { ignoreUnknownKeys = true }

    /** 近期请求原始 JSON，最多读取 50 条。 */
    fun recentRequests(limit: Int = 5): String {
        require(limit in 1..50) { "limit 必须在 1..50" }
        val cookie = config.adminCookie
            ?: throw UsageException("管理 cookie 缺失：管理面请求必须带 webGuard 签发的 cookie", 0)
        val conn = URL(config.adminBaseUrl + "/api/usage/requests?limit=" + limit)
            .openConnection() as HttpURLConnection
        conn.connectTimeout = config.connectTimeout.toMillis().toInt()
        conn.readTimeout = config.readTimeout.toMillis().toInt()
        conn.setRequestProperty("Cookie", "magpie_web_3430=" + cookie)
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) throw UsageException("usage -> HTTP " + code, code)
            return text
        } finally {
            conn.disconnect()
        }
    }

    /** 结构化解析近期请求记录 */
    fun recentRecords(limit: Int = 5): List<UsageRecord> {
        val raw = recentRequests(limit)
        return parseUsageRecords(raw)
    }

    /**
     * 只读用量洞察端点（P5-4）：/api/usage/heatmap、/api/usage/quotas、/api/usage/quotas/history。
     * 上游形状未钉死为稳定 schema，返回原始 JSON 文本，UI 侧做弹性解析；
     * 响应硬上限 2MB；legacy mobile webGuard 鉴权与 recentRequests 相同。
     */
    fun usageInsight(endpoint: UsageInsightEndpoint): String {
        val cookie = config.adminCookie
            ?: throw UsageException("管理 cookie 缺失：管理面请求必须带 webGuard 签发的 cookie", 0)
        val conn = URL(config.adminBaseUrl + endpoint.path)
            .openConnection() as HttpURLConnection
        conn.connectTimeout = config.connectTimeout.toMillis().toInt()
        conn.readTimeout = config.readTimeout.toMillis().toInt()
        conn.setRequestProperty("Cookie", "magpie_web_3430=" + cookie)
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { reader -> reader.readText().take(MAX_INSIGHT_CHARS) }.orEmpty()
            if (code !in 200..299) throw UsageException("usage insight -> HTTP " + code, code)
            return text
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun parseUsageRecords(jsonText: String): List<UsageRecord> {
            if (jsonText.isBlank()) return emptyList()
            val element = try {
                Json.parseToJsonElement(jsonText)
            } catch (_: Exception) {
                return emptyList()
            }
            val array = when (element) {
                is JsonArray -> element
                is JsonObject -> {
                    val reqs = element["rows"] ?: element["requests"] ?: element["data"] ?: element["items"]
                    reqs as? JsonArray ?: JsonArray(emptyList())
                }
                else -> JsonArray(emptyList())
            }
            return array.mapNotNull { item ->
                val obj = item as? JsonObject ?: return@mapNotNull null
                // The pinned usageapi.Ledger embeds usage.Record. Copy only the fields
                // used by the panel, never upstream diagnostics, identities or bodies.
                fun field(name: String) = obj[name] as? JsonPrimitive
                fun text(vararg keys: String): String = keys.firstNotNullOfOrNull {
                    field(it)?.contentOrNull?.takeIf(String::isNotBlank)
                }.orEmpty()
                val status = field("status")?.intOrNull ?: field("statusCode")?.intOrNull ?: field("code")?.intOrNull
                val duration = (field("ms")?.longOrNull ?: field("duration")?.longOrNull
                    ?: field("durationMs")?.longOrNull ?: field("latency")?.longOrNull)?.takeIf { it >= 0L }
                val nested = obj["tokens"] as? JsonObject
                val total = field("total_tokens")?.intOrNull ?: field("tokens")?.intOrNull
                    ?: (nested?.get("total") as? JsonPrimitive)?.intOrNull
                    ?: (nested?.get("total_tokens") as? JsonPrimitive)?.intOrNull
                // Keep the same input + output convention as usage.Totals.Tokens().
                val incoming = field("in")?.intOrNull?.takeIf { it >= 0 }
                val outgoing = field("out")?.intOrNull?.takeIf { it >= 0 }
                val tokens = total?.takeIf { it >= 0 } ?: if (incoming != null && outgoing != null) {
                    (incoming.toLong() + outgoing).takeIf { it <= Int.MAX_VALUE }?.toInt()
                } else null
                UsageRecord(
                    id = text("id"),
                    timestamp = text("t", "timestamp", "time", "created_at"),
                    model = text("model", "model_id", "req").ifBlank { "unknown" },
                    provider = text("provider", "provider_id"),
                    statusCode = status?.takeIf { it in 100..599 } ?: 0,
                    durationMs = duration ?: 0L,
                    totalTokens = tokens ?: 0,
                    canceled = field("canceled")?.booleanOrNull == true,
                    hasError = text("err", "err_type").isNotEmpty(),
                    tokensKnown = tokens != null,
                    durationKnown = duration != null,
                )
            }
        }
    }
}

class UsageException(message: String, val httpCode: Int) : RuntimeException(message)

/** 白名单化只读洞察端点：精确路径，非前缀。 */
enum class UsageInsightEndpoint(internal val path: String) {
    HEATMAP("/api/usage/heatmap"),
    QUOTAS("/api/usage/quotas"),
    QUOTAS_HISTORY("/api/usage/quotas/history"),
}

/** 单次洞察响应的安全上限（2M 字符）。 */
const val MAX_INSIGHT_CHARS: Int = 2_000_000
