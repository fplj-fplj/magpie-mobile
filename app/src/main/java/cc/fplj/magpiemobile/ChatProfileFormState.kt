package cc.fplj.magpiemobile

import cc.fplj.magpiemobile.core.ChatProfile

/** In-memory only: prompts are retained on failure without adding another persisted copy. */
internal data class ChatProfileFormState(
    val editing: Boolean = false,
    val id: String = "",
    val name: String = "",
    val prompt: String = "",
    val temperature: String = "0.7",
    val topP: String = "1.0",
    val maxTokens: String = "",
    val original: ChatProfile? = null,
    val error: String = "",
) {
    val canSubmit: Boolean get() = id.isNotBlank() && name.isNotBlank()

    fun submit(save: (String, String, String, Double, Double, Int?) -> Boolean): ChatProfileFormState {
        val parsed = temperature.trim().toDoubleOrNull()
        if (parsed == null || !parsed.isFinite() || parsed !in 0.0..2.0) {
            return copy(error = TEMPERATURE_ERROR)
        }
        val probability = topP.trim().toDoubleOrNull()
        if (probability == null || !probability.isFinite() || probability !in 0.0..1.0) {
            return copy(error = TOP_P_ERROR)
        }
        val output = maxTokens.trim().toIntOrNull()
        if (maxTokens.isNotBlank() && (output == null || output !in 1..131072)) {
            return copy(error = TOKENS_ERROR)
        }
        return if (save(id, name, prompt, parsed, probability, output)) ChatProfileFormState() else copy(error = "")
    }

    companion object {
        const val TEMPERATURE_ERROR = "采样温度必须是 0.0 .. 2.0 之间的有限数字。"
        const val TOP_P_ERROR = "Top-P 需在 0 到 1 之间。"
        const val TOKENS_ERROR = "请输入 1 到 131072 的整数，或留空。"

        fun edit(profile: ChatProfile) = ChatProfileFormState(
            editing = true, id = profile.id, name = profile.name,
            prompt = chatProfilePromptPreview(profile).orEmpty(),
            temperature = profile.temperature.toString(), topP = profile.topP.toString(),
            maxTokens = profile.maxTokens?.toString().orEmpty(), original = profile,
        )
    }
}

/** Match request option semantics by value; a customized profile named default still applies. */
internal fun chatProfileParameterSummary(profile: ChatProfile): String =
    if (profile == ChatProfile.DEFAULT) "使用模型默认参数"
    else "温度: ${profile.temperature} · Top-P: ${profile.topP}" +
        (profile.maxTokens?.let { " · 最大输出: $it" } ?: "")

internal fun chatProfilePromptPreview(profile: ChatProfile): String? =
    profile.systemPrompt.takeIf { profile != ChatProfile.DEFAULT && it.isNotBlank() }
