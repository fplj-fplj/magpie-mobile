package cc.fplj.magpiemobile

import androidx.lifecycle.ViewModel
import cc.fplj.magpiemobile.core.ProviderKeyPool
import cc.fplj.magpiemobile.core.ProviderPooledKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class KeyPoolEntry(
    val id: String,
    val maskedSecret: String,
    val enabled: Boolean = true,
)

data class KeyPoolUiState(
    val providerId: String = "",
    val keys: List<KeyPoolEntry> = emptyList(),
    val notice: String = "",
    val error: String = "",
    val providers: List<String> = emptyList(),
    val lastAccount: String? = null,
)

/** In-memory demo only. The round-robin selector never receives an actual credential. */
class KeyPoolViewModel : ViewModel() {
    private val mutable = MutableStateFlow(KeyPoolUiState())
    val state = mutable.asStateFlow()

    private val entries = linkedMapOf<String, List<KeyPoolEntry>>()
    private val pools = mutableMapOf<String, ProviderKeyPool>()

    fun selectProvider(providerId: String) {
        val id = providerId.trim()
        if (id.isEmpty() || id == mutable.value.providerId) return
        mutable.value = KeyPoolUiState(providerId = id, keys = entries[id].orEmpty(), providers = entries.keys.toList())
    }

    fun addExample(providerId: String, account: String) {
        setEntry(providerId, account, "")
    }

    fun addKey(providerId: String, keyId: String, secret: String) {
        if (secret.isBlank()) {
            mutable.update { it.copy(error = "密钥标识和密钥内容不能为空", notice = "") }
            return
        }
        setEntry(providerId, keyId, "sk-••••" + secret.trim().takeLast(4))
    }

    private fun setEntry(providerId: String, keyId: String, maskedSecret: String) {
        val id = keyId.trim()
        if (providerId.isBlank() || id.isEmpty()) {
            mutable.update { it.copy(error = "提供商和账号别名不能为空", notice = "") }
            return
        }
        selectProvider(providerId)
        val keys = mutable.value.keys.filterNot { it.id == id } + KeyPoolEntry(id, maskedSecret)
        replaceKeys(keys, "已加入示例账号 $id")
    }

    fun toggleKey(keyId: String) {
        val keys = mutable.value.keys.map { if (it.id == keyId) it.copy(enabled = !it.enabled) else it }
        replaceKeys(keys, "已切换账号 $keyId 的状态")
    }

    fun removeKey(keyId: String) {
        replaceKeys(mutable.value.keys.filterNot { it.id == keyId }, "已移除账号 $keyId")
    }

    private fun replaceKeys(keys: List<KeyPoolEntry>, notice: String) {
        val current = mutable.value
        val provider = current.providerId
        if (provider.isEmpty()) return
        if (keys.isEmpty()) {
            entries.remove(provider)
            pools.remove(provider)
        } else {
            entries[provider] = keys
            pools[provider] = ProviderKeyPool(provider, keys.map {
                ProviderPooledKey(it.id, secret = "demo", enabled = it.enabled)
            })
        }
        mutable.value = current.copy(
            keys = keys, providers = entries.keys.toList(), lastAccount = null, notice = notice, error = "",
        )
    }

    fun previewNext() {
        val next = pools[mutable.value.providerId]?.nextKey()
        mutable.update { it.copy(lastAccount = next?.id, notice = "", error = if (next == null) "没有已启用的账号" else "") }
    }

    fun clearNotice() {
        mutable.update { it.copy(notice = "", error = "") }
    }
}
