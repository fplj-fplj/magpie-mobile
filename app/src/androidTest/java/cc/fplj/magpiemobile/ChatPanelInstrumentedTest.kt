package cc.fplj.magpiemobile

import android.app.Application
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import cc.fplj.magpiemobile.core.GatewayConfig
import cc.fplj.magpiemobile.core.SessionRecord
import cc.fplj.magpiemobile.data.ChatDatabase
import cc.fplj.magpiemobile.data.ChatRepository
import cc.fplj.magpiemobile.data.ConversationEntity
import cc.fplj.magpiemobile.theme.MagpieTheme
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real ChatPanel + ViewModel + Room; local history must work without a gateway or model. */
@RunWith(AndroidJUnit4::class)
class ChatPanelInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun offlineEmptyChatExplainsSetupAndOpensRelevantPages() {
        val gatewayOpens = AtomicInteger()
        val providerOpens = AtomicInteger()
        withPanel(
            onOpenGateway = { gatewayOpens.incrementAndGet() },
            onOpenProviders = { providerOpens.incrementAndGet() },
        ) { _, _ ->
            compose.onNodeWithText("先连接你的模型服务").assertIsDisplayed()
            compose.onNodeWithText("网关管理").assertIsDisplayed().performClick()
            compose.onNodeWithText("模型提供商").assertIsDisplayed().performClick()
            assertEquals(1, gatewayOpens.get())
            assertEquals(1, providerOpens.get())
            screenshot("chat-first-run-setup.png")
        }
    }

    @Test fun suggestedConversationPromptFillsDraftWithoutSending() {
        val selectedPrompt = mutableStateOf("")
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    ChatSetupState(
                        canConnect = true,
                        hasSelectedModel = true,
                        showSuggestions = true,
                        onSuggestionSelected = { selectedPrompt.value = it },
                        onOpenGateway = {},
                        onOpenProviders = {},
                    )
                }
            }
        }

        compose.onNodeWithTag("chat-suggestion-0").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals("把这段文字总结成要点", selectedPrompt.value)
    }

    @Test fun landscapeCompactMenuCanCreateAndSwitchHistoryWithoutAGateway() {
        withPanel { model, _ ->
            compose.onNodeWithTag("chat-model-selector").assertIsNotEnabled()
            openMenu()
            compose.onNodeWithTag("chat-new-conversation").assertIsDisplayed().assertIsEnabled()
            compose.onNodeWithTag("chat-history").assertIsDisplayed().assertIsEnabled()
            screenshot("chat-conversation-menu-landscape.png")
            compose.onNodeWithTag("chat-new-conversation").performClick()
            awaitIdle(model)
            val fresh = checkNotNull(model.state.value.selected).id
            assertNotEquals(PRIMARY_ID, fresh)
            assertTrue(model.state.value.messages.isEmpty())

            openMenu()
            compose.onNodeWithTag("chat-history").performClick()
            compose.onNodeWithText("历史会话（本机）").assertIsDisplayed()
            compose.onNodeWithText(PRIMARY_TITLE).assertIsDisplayed().performClick()
            awaitIdle(model)
            assertEquals(PRIMARY_ID, model.state.value.selected?.id)
        }
    }

    @Test fun localSearchOpensAnOlderMatchWithoutLosingTheDraftOrSending() {
        withPanel(turns = 32, landscape = false) { model, _ ->
            compose.runOnUiThread { model.editDraft("保留当前草稿") }
            compose.onNodeWithTag("chat-history").performClick()
            compose.onNodeWithTag("history-search").performTextReplacement("not-in-history")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("没有匹配的会话", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("history-search").performTextReplacement("QUESTION-0")
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("history-row:$PRIMARY_ID").fetchSemanticsNodes().isNotEmpty()
            }
            screenshot("history-local-match.png")
            compose.onNodeWithTag("history-row:$PRIMARY_ID").assertIsDisplayed().performClick()
            awaitIdle(model)
            compose.onNodeWithTag("history-located").assertIsDisplayed()
            compose.onNodeWithText("question-0").assertIsDisplayed()
            val id = checkNotNull(model.state.value.location).messageId
            compose.onNode(hasContentDescription("追加到草稿") and hasAnyAncestor(hasTestTag("chat-message:$id")))
                .performClick()
            assertEquals("保留当前草稿\nquestion-0", model.state.value.draft)
            screenshot("history-located-message.png")
            compose.onNodeWithText("回最新消息").performClick()
            awaitIdle(model)
            assertFalse(model.state.value.viewingOlderMessages)
            assertEquals("answer-31", model.state.value.messages.last().text)
        }
    }

    @Test fun historyRenamesAndRequiresExplicitConfirmationBeforeDeletion() {
        withPanel(otherConversation = true, landscape = false) { model, repository ->
            compose.onNodeWithTag("chat-history").performClick()
            compose.onNodeWithTag("history-options:$DELETE_ID").performClick()
            compose.onNodeWithText("重命名").performClick()
            compose.onNodeWithTag("history-title").performTextReplacement("   ")
            compose.onNodeWithText("保存").assertIsNotEnabled()
            compose.onNodeWithTag("history-title").performTextReplacement("周末计划")
            compose.onNodeWithText("保存").performClick()
            awaitIdle(model)
            compose.onNodeWithText("周末计划").assertIsDisplayed()
            screenshot("history-list.png")
            compose.onNodeWithTag("history-options:$DELETE_ID").performClick()
            compose.onNodeWithText("删除").performClick()
            compose.onNodeWithTag("history-confirm-delete").assertIsDisplayed()
            compose.onNodeWithText("取消").performClick()
            assertEquals("周末计划", runBlocking(Dispatchers.IO) { repository.conversation(DELETE_ID)?.title })
            compose.onNodeWithTag("history-options:$DELETE_ID").performClick()
            compose.onNodeWithText("删除").performClick()
            compose.onNodeWithTag("history-confirm-delete").performClick()
            awaitIdle(model)
            assertNull(runBlocking(Dispatchers.IO) { repository.conversation(DELETE_ID) })
            assertEquals(PRIMARY_ID, model.state.value.selected?.id)
        }
    }

    @Test fun landscapeCompactMenuCanReadOlderMessagesAndReturnToLatest() {
        withPanel(turns = 26) { model, _ ->
            val latestIds = model.state.value.messages.map { it.id }
            assertEquals(50, latestIds.size)
            assertTrue(model.state.value.olderMessages)
            openMenu()
            compose.onNodeWithTag("chat-older").assertIsDisplayed().assertIsEnabled().performClick()
            awaitIdle(model)
            assertTrue(model.state.value.viewingOlderMessages)
            assertEquals(listOf("question-0", "answer-0"), model.state.value.messages.map { it.text })

            openMenu()
            compose.onNodeWithTag("chat-latest").assertIsDisplayed().assertIsEnabled()
            screenshot("chat-conversation-menu-older.png")
            compose.onNodeWithTag("chat-latest").performClick()
            awaitIdle(model)
            assertFalse(model.state.value.viewingOlderMessages)
            assertEquals(PRIMARY_ID, model.state.value.selected?.id)
            assertEquals(latestIds, model.state.value.messages.map { it.id })
        }
    }

    @Test fun deletingOtherConversationKeepsTheOlderPageScrollAnchorVisible() {
        withPanel(turns = 26, failedTurns = 26, otherConversation = true) { model, repository ->
            assertEquals(104, runBlocking(Dispatchers.IO) {
                repository.messages(PRIMARY_ID, limit = 200).size
            })
            assertEquals(50, model.state.value.messages.size)
            assertTrue(model.state.value.olderMessages)
            openMenu()
            compose.onNodeWithTag("chat-older").assertIsDisplayed().performClick()
            awaitIdle(model)
            assertTrue(model.state.value.viewingOlderMessages)
            assertTrue(model.state.value.olderMessages)
            val pageIds = model.state.value.messages.map { it.id }

            compose.onNodeWithTag("chat-message-list").performScrollToNode(hasText("answer-10"))
            val anchor = compose.onNodeWithText("answer-10").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            openMenu()
            compose.onNodeWithTag("chat-history").performClick()
            compose.onNodeWithText(DELETE_TITLE).assertIsDisplayed()
            compose.runOnUiThread { model.deleteConversation(DELETE_ID) }
            awaitIdle(model)
            assertFalse(compose.onAllNodesWithText(DELETE_TITLE).fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("关闭").performClick()
            compose.waitForIdle()

            compose.onNodeWithText("answer-10").assertIsDisplayed()
            val retainedAnchor = compose.onNodeWithText("answer-10")
                .fetchSemanticsNode().boundsInRoot
            assertEquals(anchor.top, retainedAnchor.top, 1f)
            assertEquals(anchor.left, retainedAnchor.left, 1f)
            assertEquals(pageIds, model.state.value.messages.map { it.id })
            assertTrue(model.state.value.viewingOlderMessages)
            assertTrue(model.state.value.olderMessages)
            assertNull(runBlocking(Dispatchers.IO) { repository.conversation(DELETE_ID) })
        }
    }

    @Test fun contextLimitStillOffersANewConversationInLandscape() {
        withPanel(turns = 40) { model, repository ->
            assertTrue(model.state.value.contextBlocked)
            compose.onNodeWithText("上下文已达到安全上限；记录仍保留，请新建会话。")
                .assertIsDisplayed()
            compose.onNodeWithTag("chat-send").assertIsNotEnabled()
            openMenu()
            compose.onNodeWithTag("chat-new-conversation").assertIsDisplayed().assertIsEnabled()
            screenshot("chat-conversation-menu-context-limit.png")
            compose.onNodeWithTag("chat-new-conversation").performClick()
            awaitIdle(model)
            assertNotEquals(PRIMARY_ID, model.state.value.selected?.id)
            assertFalse(model.state.value.contextBlocked)
            assertTrue(model.state.value.messages.isEmpty())
            runBlocking(Dispatchers.IO) {
                assertNotNull(repository.conversation(PRIMARY_ID))
                assertEquals(80, repository.messages(PRIMARY_ID, limit = 100).size)
            }
        }
    }

    @Test fun keyboardCompactMenuKeepsRefreshReachableAndPreservesTheDraft() {
        val previous = device.executeShellCommand("settings get secure show_ime_with_hard_keyboard").trim()
        try {
            device.executeShellCommand("settings put secure show_ime_with_hard_keyboard 1")
            withPanel(landscape = false) { model, _ ->
                compose.onNodeWithTag("chat-conversation-menu").assertDoesNotExist()
                dismissEmulatorLauncherAnr()
                awaitFixtureWindowFocus()
                compose.onNodeWithTag("chat-draft").assertIsDisplayed()
                checkNotNull(device.findObject(By.res("chat-draft"))) {
                    "The real draft field must be accessible before requesting the system IME"
                }.click()
                awaitNativeIme()
                compose.onNodeWithTag("chat-draft")
                    .performTextReplacement("键盘打开时保留的草稿")
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("chat-conversation-menu").fetchSemanticsNodes().isNotEmpty()
                }
                openMenu()
                compose.onNodeWithTag("chat-refresh").assertIsDisplayed().assertIsEnabled()
                screenshot("chat-conversation-menu-keyboard.png")
                compose.onNodeWithTag("chat-refresh").performClick()
                awaitIdle(model)
                assertEquals(PRIMARY_ID, model.state.value.selected?.id)
                assertEquals("键盘打开时保留的草稿", model.state.value.draft)
            }
        } finally {
            if (previous == "0" || previous == "1") {
                device.executeShellCommand("settings put secure show_ime_with_hard_keyboard $previous")
            } else {
                device.executeShellCommand("settings delete secure show_ime_with_hard_keyboard")
            }
        }
    }

    @Test fun stopButtonCancelsARealStreamAndRestoresTheDraftInLandscape() {
        ReplyPeer().use { peer ->
            withPanel(gateway = peer.config) { model, repository ->
                val draft = "保留这段可编辑的草稿"
                compose.runOnUiThread { model.editDraft(draft) }
                compose.onNodeWithTag("chat-send").assertIsDisplayed().assertIsEnabled().performClick()
                compose.waitUntil(10_000) { model.state.value.partial == "已收到的片段" }
                val stop = compose.onNodeWithTag("chat-stop-reply").assertIsDisplayed().assertIsEnabled()
                compose.onNodeWithTag("chat-send").assertDoesNotExist()
                compose.onNodeWithTag("chat-draft").assertIsNotEnabled()
                compose.onNodeWithTag("chat-read-reply").assertDoesNotExist()
                screenshot("chat-stop-while-receiving-landscape.png")
                stop.performClick()
                awaitIdle(model)
                compose.waitUntil(5_000) { peer.clientClosed.get() }
                compose.onNodeWithTag("chat-stop-reply").assertDoesNotExist()
                compose.onNodeWithTag("chat-draft").assertIsDisplayed().assertIsEnabled()
                compose.onNodeWithTag("chat-send").assertIsDisplayed().assertIsEnabled()
                assertEquals(draft, model.state.value.draft)
                assertEquals("已收到的片段", model.state.value.partial)
                assertTrue(model.state.value.notice.startsWith("已停止接收"))
                assertEquals("Stopped by user", model.state.value.messages.last().text)
                screenshot("chat-stopped-preview-landscape.png")
                compose.onNodeWithTag("chat-read-reply").assertIsDisplayed().performClick()
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithTag("reader-text").fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("reader-text").assertIsDisplayed().assertTextEquals("已收到的片段")
                compose.onNodeWithTag("reader-mode").assertDoesNotExist()
                compose.onNodeWithTag("reader-outline").assertDoesNotExist()
                compose.onNodeWithTag("reader-close").performClick()
                compose.onNodeWithTag("reply-reader").assertDoesNotExist()
                assertTrue(runBlocking(Dispatchers.IO) { repository.context(PRIMARY_ID).isEmpty() })
                assertEquals(1, peer.requests.get())
            }
        }
    }

    @Test fun replyReaderShowsTableAndCodeCopiesExactContentAndCanReturnToSource() {
        awaitFixtureWindowFocus()
        val command = "find \"\$HOME/Downloads\" -maxdepth 1 -type f -name '*.apk' -print"
        val source = """
            ## 核对下载目录

            在终端列出下载目录中的 **APK 文件**。

            ~~~ sh
            $command
            ~~~

            | 环境 | 操作 | 预期输出 | 备注 |
            | --- | --- | --- | --- |
            | 本机 | 检查 | 文件列表 | 只读 |
            | 空目录 | 检查 | 无输出 | 正常 |

            > 这条命令只列出文件，不会安装应用。
        """.trimIndent()
        val dark = mutableStateOf(false)
        val render = mutableStateOf(false)
        val window = compose.activity.window
        compose.setContent {
            MagpieTheme(darkTheme = dark.value) {
                val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !darkSurface
                        isAppearanceLightNavigationBars = !darkSurface
                    }
                }
                Surface(Modifier.fillMaxSize().testTag(if (darkSurface) "reader-dark" else "reader-light")) {
                    Box(Modifier.safeDrawingPadding().padding(16.dp)) {
                        AssistantReplyReader("Magpie", source, format = render.value, streaming = !render.value)
                    }
                }
            }
        }
        compose.onNodeWithText(source).assertIsDisplayed()
        compose.onNodeWithTag("chat-reply-view").assertDoesNotExist()
        compose.runOnUiThread { render.value = true }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("chat-reply-view").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("核对下载目录").assertIsDisplayed()
        compose.onNodeWithTag("chat-reply-code").assertIsDisplayed()
        compose.onNodeWithTag("chat-reply-table").assertIsDisplayed()
        compose.onNodeWithText("自动换行").assertIsDisplayed().performClick()
        compose.onNodeWithText("横向滚动").assertIsDisplayed()
        compose.onNodeWithText("横向滑动 · 共 4 列").assertIsDisplayed()
        readerScreenshot(dark = false)
        compose.onNodeWithText("横向滚动").performClick()
        compose.onNodeWithText("自动换行").assertIsDisplayed()
        val horizontal = compose.onNodeWithTag("chat-reply-table-scroll", useUnmergedTree = true)
        val scroll = horizontal.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertTrue(scroll.maxValue() > 0f)
        horizontal.performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue(scroll.value() > 0f)
        compose.onNodeWithText("备注").assertIsDisplayed()
        compose.runOnUiThread { dark.value = true }
        readerScreenshot(dark = true)
        val clipboard = checkNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
        compose.onNodeWithTag("chat-copy-code").assertIsDisplayed().performClick()
        compose.runOnUiThread {
            val clip = checkNotNull(clipboard.primaryClip)
            assertEquals(command, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
            clipboard.clearPrimaryClip()
        }
        compose.onNodeWithTag("chat-reply-view").performClick()
        compose.onNodeWithText(source).assertIsDisplayed()
        compose.onNodeWithTag("chat-copy-code").assertDoesNotExist()
        compose.onNodeWithTag("chat-reply-view").performClick()
        compose.onNodeWithText("核对下载目录").assertIsDisplayed()
    }

    @Test fun fullScreenReadingKeepsTheDraftAndNavigatesSectionsWithoutAnyGateway() {
        val answer = buildString {
            appendLine("# 给周末留一点空白\n")
            appendLine("从一条熟悉的小路开始，试着慢一点。\n")
            appendLine("## 出发前\n")
            appendLine("带上 **水、纸笔** 和一双舒服的鞋。选一条能随时折返的路，不必把时间排满。\n")
            appendLine("> 把手机调成静音，给自己留一点观察的时间。\n")
            appendLine("## 沿途观察\n")
            repeat(12) { appendLine("走到第 ${it + 1} 个路口，听一听近处和远处的声音，看看阳光在树叶上留下的形状。\n") }
            appendLine("## 回家以后\n")
            appendLine("把今天记住的三个细节写下来。\n")
            appendLine("### 留下记录\n")
            repeat(14) { appendLine("第 ${it + 1} 页，记下一个颜色、一种气味，或者一段偶然听到的旋律。\n") }
        }
        withPanel(turns = 1, landscape = false, answer = answer) { model, repository ->
            compose.runOnUiThread { model.editDraft("下一条还没写完") }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("chat-read-reply").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("chat-read-reply").assertIsDisplayed().performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("reader-outline").fetchSemanticsNodes().isNotEmpty()
            }
            fun chapter(title: String) = compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("reader-scroll")))
            chapter("给周末留一点空白").assertIsDisplayed()
            compose.onNodeWithTag("reader-top").assertIsNotEnabled()
            compose.onNodeWithTag("reader-larger").performClick()
            compose.onNodeWithTag("reader-reset").assertTextEquals("110%")
            screenshot("chat-focus-reader.png")
            compose.onNodeWithTag("reader-outline").performClick()
            compose.onNodeWithTag("reader-section-0").assertIsSelected()
            screenshot("chat-focus-outline.png")
            compose.onNodeWithTag("reader-section-3").performClick()
            chapter("回家以后").assertIsDisplayed()
            compose.onNodeWithTag("reader-top").assertIsEnabled()
            compose.onNodeWithTag("reader-reset").performClick()
            compose.onNodeWithTag("reader-reset").assertTextEquals("100%").assertIsNotEnabled()
            chapter("回家以后").assertIsDisplayed()
            compose.onNodeWithTag("reader-mode").performClick()
            compose.onNodeWithTag("reader-text").assertTextEquals(answer)
            compose.onNodeWithTag("reader-outline").assertDoesNotExist()
            compose.onNodeWithTag("reader-mode").performClick()
            chapter("回家以后").assertIsDisplayed()
            compose.onNodeWithTag("reader-top").performClick()
            chapter("给周末留一点空白").assertIsDisplayed()
            compose.onNodeWithTag("reader-close").performClick()
            compose.onNodeWithTag("reply-reader").assertDoesNotExist()
            compose.onNodeWithTag("chat-read-reply").assertIsDisplayed()
            assertEquals("下一条还没写完", model.state.value.draft)
            assertEquals(answer, runBlocking(Dispatchers.IO) { repository.messages(PRIMARY_ID).last().text })
        }
    }

    private fun withPanel(
        turns: Int = 0,
        failedTurns: Int = 0,
        otherConversation: Boolean = false,
        landscape: Boolean = true,
        onOpenGateway: () -> Unit = {},
        onOpenProviders: () -> Unit = {},
        gateway: GatewayConfig? = null,
        answer: String? = null,
        block: (ChatViewModel, ChatRepository) -> Unit,
    ) {
        dismissEmulatorLauncherAnr()
        if (landscape) device.setOrientationLeft() else device.setOrientationNatural()
        compose.waitUntil(10_000) {
            dismissEmulatorLauncherAnr()
            compose.activity.resources.configuration.orientation == if (landscape)
                Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        }
        awaitFixtureWindowFocus()
        val configuration = compose.activity.resources.configuration
        assertTrue("Fixture must exercise the real compact height", if (landscape)
            configuration.screenHeightDp < 520 else configuration.screenHeightDp >= 520)
        val application = compose.activity.application as Application
        val database = Room.inMemoryDatabaseBuilder(application, ChatDatabase::class.java).build()
        val repository = ChatRepository(database)
        runBlocking(Dispatchers.IO) {
            // Do not import or alter any history left by the full installed-core test.
            repository.initialize(File(application.cacheDir, "absent-chat-panel-${UUID.randomUUID()}"))
            if (otherConversation) {
                database.chatDao().insertConversation(ConversationEntity(DELETE_ID, DELETE_TITLE, 0))
            }
            database.chatDao().insertConversation(ConversationEntity(PRIMARY_ID, PRIMARY_TITLE, 1))
            val store = repository.turnStore(PRIMARY_ID)
            repeat(turns) { index ->
                val timestamp = index.toLong() * 2 + 2
                val turn = store.begin(SessionRecord(timestamp, "user", "chat:test/model", "question-$index"))
                store.complete(turn, SessionRecord(timestamp + 1, "assistant", "chat:test/model", answer ?: "answer-$index"))
            }
            repeat(failedTurns) { index ->
                val timestamp = (turns + index).toLong() * 2 + 2
                val turn = store.begin(SessionRecord(timestamp, "user", "chat:test/model",
                    "failed-question-$index"))
                store.fail(turn, SessionRecord(timestamp + 1, "error", "chat:test/model", "HTTP 429"))
            }
        }
        val viewModelStore = ViewModelStore()
        val captures = AtomicInteger()
        val leases = GatewayRequestLeases()
        val session = gateway?.let { ProviderSessionKey(1, 1) }
        val modelId = "test/model"
        val groups = if (gateway == null) emptyList() else listOf(
            ModelPickerGroup("test", "测试网关", listOf(ModelPickerEntry(modelId, "模型连接测试"))),
        )
        lateinit var model: ChatViewModel
        compose.runOnUiThread {
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = ChatViewModel(
                    application, { repository }, acquire = {
                        captures.incrementAndGet()
                        if (gateway == null || session != it) throw CancellationException("No fixture gateway is connected")
                        leases.acquire(gateway) { true }
                    },
                ) as T
            }
            model = ViewModelProvider(viewModelStore, factory)[ChatViewModel::class.java]
        }
        val visible = mutableStateOf(true)
        try {
            compose.setContent {
                MagpieTheme(darkTheme = false) {
                    // Dashboard owns the single IME inset in the installed application.
                    Surface(Modifier.fillMaxSize().imePadding()) {
                        if (visible.value) ChatPanel(
                            viewModel = model,
                            modelGroups = groups,
                            selectedModel = if (gateway == null) "" else modelId,
                            onSelectModel = { error("No model in offline history fixture") },
                            onSend = { selected, expected ->
                                checkNotNull(gateway) { "Local history must not send a model request" }
                                model.send(selected, expected)
                            },
                            canConnect = gateway != null,
                            catalogSession = session,
                            providerBusy = false,
                            onOpenGateway = onOpenGateway,
                            onOpenProviders = onOpenProviders,
                        )
                    }
                }
            }
            awaitIdle(model)
            assertTrue(model.state.value.ready)
            assertEquals(PRIMARY_ID, model.state.value.selected?.id)
            block(model, repository)
            if (gateway == null) assertEquals("Conversation actions must stay local", 0, captures.get())
        } finally {
            compose.runOnUiThread { visible.value = false; viewModelStore.clear() }
            awaitIdle(model)
            compose.waitForIdle()
            database.close()
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    private class ReplyPeer : AutoCloseable {
        private val listener = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        @Volatile private var socket: Socket? = null
        val requests = AtomicInteger()
        val clientClosed = AtomicBoolean()
        val config = GatewayConfig(
            gatewayBaseUrl = "http://127.0.0.1:" + listener.localPort,
            gatewayKey = "chat-fixture-key",
            readTimeout = Duration.ofSeconds(45),
        )
        private val worker = thread(isDaemon = true) {
            try {
                listener.accept().use { peer ->
                    socket = peer
                    peer.soTimeout = 30_000
                    val input = peer.getInputStream().buffered()
                    fun readLine(): String = buildString {
                        while (length < 16_384) {
                            val byte = input.read()
                            if (byte == -1) throw IOException("Unexpected end of fixture request")
                            if (byte == 10) break
                            if (byte != 13) append(byte.toChar())
                        }
                    }
                    check(readLine().startsWith("POST /v1/chat/completions "))
                    val headers = generateSequence(::readLine).takeWhile { it.isNotEmpty() }.toList()
                    val length = headers.first { it.startsWith("Content-Length:", ignoreCase = true) }
                        .substringAfter(':').trim().toInt()
                    repeat(length) { check(input.read() >= 0) }
                    requests.incrementAndGet()
                    val event = "data: {\"choices\":[{\"delta\":{\"content\":\"已收到的片段\"}}]}\n\n".toByteArray()
                    peer.getOutputStream().apply {
                        write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n" +
                            "Content-Length: " + (event.size + 64) + "\r\nConnection: close\r\n\r\n").toByteArray())
                        write(event)
                        flush()
                    }
                    try {
                        if (input.read() < 0) clientClosed.set(true)
                    } catch (_: SocketException) { clientClosed.set(true) }
                }
            } catch (_: IOException) { /* Listener or response closes during fixture teardown. */ }
        }

        override fun close() {
            socket?.close()
            listener.close()
            worker.join(5_000)
        }
    }

    private fun awaitIdle(model: ChatViewModel) {
        compose.waitUntil(10_000) { !model.state.value.busy && !model.state.value.sending }
        compose.waitForIdle()
    }

    private fun openMenu() {
        compose.onNodeWithTag("chat-conversation-menu").assertIsDisplayed().performClick()
        compose.onNodeWithTag("chat-new-conversation").assertIsDisplayed()
    }

    private fun dismissEmulatorLauncherAnr() {
        // API35's Pixel Launcher can ANR during first boot; leave any app ANR as a failure.
        val launcherAnr = By.text("Pixel Launcher isn't responding")
        if (device.hasObject(launcherAnr)) {
            checkNotNull(device.findObject(By.text("Close app"))) {
                "The identified Pixel Launcher ANR must offer its Close app action"
            }.click()
            // Input/accessibility idleness can precede removal of the system ANR window.
            assertTrue("The identified Pixel Launcher ANR did not close after its Close app action",
                device.wait(Until.gone(launcherAnr), 5_000))
        }
    }

    private fun awaitFixtureWindowFocus() {
        compose.waitUntil(10_000) {
            dismissEmulatorLauncherAnr()
            var focused = false
            compose.activityRule.scenario.onActivity { activity ->
                focused = activity.hasWindowFocus()
            }
            focused
        }
    }

    private fun awaitNativeIme() {
        var visible = false
        var bottom = 0
        try {
            compose.waitUntil(10_000) {
                dismissEmulatorLauncherAnr()
                compose.activityRule.scenario.onActivity { activity ->
                    val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
                    visible = insets?.isVisible(WindowInsetsCompat.Type.ime()) == true
                    bottom = insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
                }
                visible && bottom > 0
            }
        } finally {
            val evidence = File(artifactDirectory(), "chat-conversation-menu-keyboard-ime.txt")
            evidence.writeText("imeVisible=$visible\nimeBottom=$bottom\n")
            exportArtifact(evidence)
        }
        assertTrue("The real system IME must be visible with a positive bottom inset",
            visible && bottom > 0)
    }

    private fun readerScreenshot(dark: Boolean) {
        val mode = if (dark) "dark" else "light"
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("reader-$mode").fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithTag("chat-reply-table").assertIsDisplayed()
        compose.onNodeWithTag("chat-reply-code").assertIsDisplayed()
        val file = File(artifactDirectory(), "chat-markdown-reader-$mode.png")
        // A completed recomposition can precede the emulator's displayed frame.
        // Verify the empty surface margin in the actual PNG before exporting it.
        compose.waitUntil(10_000) {
            assertTrue(device.takeScreenshot(file))
            val frame = checkNotNull(BitmapFactory.decodeFile(file.absolutePath))
            try {
                val brightness = Color.luminance(frame.getPixel(frame.width / 50, frame.height / 2))
                if (dark) brightness < 0.1f else brightness > 0.6f
            } finally {
                frame.recycle()
            }
        }
        exportArtifact(file)
    }

    private fun screenshot(name: String) {
        dismissEmulatorLauncherAnr()
        compose.waitForIdle()
        if (name.startsWith("chat-focus-")) {
            instrumentation.waitForIdleSync()
            device.waitForIdle(1_000)
        }
        val image = File(artifactDirectory(), name)
        assertTrue(device.takeScreenshot(image))
        exportArtifact(image)
    }

    private fun artifactDirectory() =
        File(instrumentation.targetContext.getExternalFilesDir(null), "plugin-runtime")
            .apply { mkdirs() }

    private fun exportArtifact(file: File) {
        // Export each artifact independently of the order of the installed-core test class.
        val exported = "/data/local/tmp/magpie-plugin-runtime/${file.name}"
        device.executeShellCommand("mkdir -p /data/local/tmp/magpie-plugin-runtime")
        device.executeShellCommand("cp ${file.absolutePath} $exported")
        assertEquals(exported, device.executeShellCommand("ls $exported").trim())
    }

    private companion object {
        const val PRIMARY_ID = "chat-panel-history-fixture"
        const val PRIMARY_TITLE = "保留的本机会话"
        const val DELETE_ID = "chat-panel-delete-other-fixture"
        const val DELETE_TITLE = "删除时保留分页的其他会话"
    }
}
