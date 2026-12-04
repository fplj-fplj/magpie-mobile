package cc.fplj.magpiemobile

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import cc.fplj.magpiemobile.theme.MagpieTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatTimelineInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun longStreamFollowsTheEndAndPreservesReadingPositionUntilExplicitReturn() {
        val scroll = LazyListState()
        val state = mutableStateOf(ChatUiState(ready = true, sending = true, partial = paragraphs(100)))
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                    ChatMessageTimeline(state.value, compact = false, scrollState = scroll)
                }
            }
        }
        compose.waitUntil(10_000) {
            !scroll.canScrollForward && scroll.firstVisibleItemScrollOffset > 0
        }
        val initialEnd = scroll.firstVisibleItemScrollOffset

        compose.runOnIdle { state.value = state.value.copy(partial = paragraphs(120)) }
        compose.waitUntil(10_000) {
            !scroll.canScrollForward && scroll.firstVisibleItemScrollOffset > initialEnd
        }
        val appendedEnd = scroll.firstVisibleItemScrollOffset

        compose.onNodeWithTag("chat-message-list").performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithTag("chat-jump-latest").assertIsDisplayed()
        screenshot("chat-stream-reading-position.png", scroll)
        val readingIndex = scroll.firstVisibleItemIndex
        val readingOffset = scroll.firstVisibleItemScrollOffset
        compose.runOnIdle { state.value = state.value.copy(partial = paragraphs(140)) }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(readingIndex, scroll.firstVisibleItemIndex)
            assertEquals(readingOffset, scroll.firstVisibleItemScrollOffset)
        }
        compose.onNodeWithTag("chat-jump-latest").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) {
            !scroll.canScrollForward && !scroll.isScrollInProgress &&
                scroll.firstVisibleItemScrollOffset > appendedEnd
        }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(scroll.canScrollForward) }
        compose.onNodeWithTag("chat-jump-latest").assertDoesNotExist()
        screenshot("chat-stream-latest.png", scroll)
        compose.runOnIdle {
            assertFalse(scroll.canScrollForward)
            assertTrue(scroll.firstVisibleItemScrollOffset > appendedEnd)
        }
        compose.onNodeWithTag("chat-jump-latest").assertDoesNotExist()
    }

    private fun paragraphs(count: Int) = (1..count).joinToString("\n") { index ->
        "第 $index 段：这是一段用于检查长回复阅读位置的内容。"
    }

    private fun screenshot(name: String, scroll: LazyListState) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "plugin-runtime")
            .apply { mkdirs() }
        compose.waitForIdle()
        instrumentation.waitForIdleSync()
        device.waitForIdle(1_000)
        val layout = scroll.layoutInfo
        val position = File(directory, "$name.txt")
        position.writeText(
            "firstIndex=${scroll.firstVisibleItemIndex}\n" +
                "firstOffset=${scroll.firstVisibleItemScrollOffset}\n" +
                "canScrollForward=${scroll.canScrollForward}\n" +
                "viewportEnd=${layout.viewportEndOffset}\n" +
                "items=${layout.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) }}\n",
        )
        val image = File(directory, name)
        assertTrue(device.takeScreenshot(image))
        device.executeShellCommand("mkdir -p /data/local/tmp/magpie-plugin-runtime")
        device.executeShellCommand("cp ${image.absolutePath} /data/local/tmp/magpie-plugin-runtime/$name")
        device.executeShellCommand("cp ${position.absolutePath} /data/local/tmp/magpie-plugin-runtime/$name.txt")
    }
}
