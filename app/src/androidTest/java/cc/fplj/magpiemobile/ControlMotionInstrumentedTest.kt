package cc.fplj.magpiemobile

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import cc.fplj.magpiemobile.preferences.AppPage
import cc.fplj.magpiemobile.theme.MagpieTheme
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControlMotionInstrumentedTest {
    @get:Rule
    @OptIn(ExperimentalTestApi::class)
    val compose = createAndroidComposeRule<ComponentActivity>(object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    @Test fun pressOnlyScalesTheGlyphAndCancellationDoesNotClick() {
        val clicks = AtomicInteger()
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppIconButton(onClick = { clicks.incrementAndGet() }, modifier = Modifier.testTag("control")) {
                        AppIcon(AppSymbol.REFRESH, Modifier.testTag("glyph"), description = "刷新")
                    }
                }
            }
        }
        val button = compose.onNodeWithTag("control")
        val glyph = compose.onNodeWithTag("glyph", useUnmergedTree = true)
        val target = button.fetchSemanticsNode().boundsInRoot
        val width = glyph.fetchSemanticsNode().boundsInRoot.width
        button.performTouchInput { down(center) }
        compose.waitUntil(5_000) { glyph.fetchSemanticsNode().boundsInRoot.width < width * 0.96f }
        assertEquals(target, button.fetchSemanticsNode().boundsInRoot)
        button.performTouchInput { cancel() }
        compose.waitUntil(5_000) { glyph.fetchSemanticsNode().boundsInRoot.width >= width * 0.99f }
        assertEquals(0, clicks.get())
        button.performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(1, clicks.get())
        assertEquals(target, button.fetchSemanticsNode().boundsInRoot)
    }

    @Test fun navigationRemainsSingleSelectionAndBusyTabsCannotFire() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launcher = context.packageManager.getApplicationIcon(context.packageName)
            .toBitmap(288, 288).asImageBitmap()
        val selected = mutableStateOf(AppPage.GATEWAY)
        val enabled = mutableStateOf(true)
        val clicks = AtomicInteger()
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().safeDrawingPadding(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
                        ) {
                            Image(launcher, "桌面图标", Modifier.size(84.dp))
                            Text("Magpie Mobile", style = MaterialTheme.typography.headlineSmall)
                            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                Column(Modifier.padding(12.dp)) {
                                    listOf(
                                        listOf(AppSymbol.GATEWAY, AppSymbol.PROVIDERS, AppSymbol.CHAT, AppSymbol.MORE),
                                        listOf(AppSymbol.BOOK, AppSymbol.OUTLINE, AppSymbol.COPY, AppSymbol.TOP),
                                        listOf(AppSymbol.TUNE, AppSymbol.SEARCH, AppSymbol.HISTORY, AppSymbol.REFRESH),
                                    ).forEach { row ->
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            row.forEach { icon ->
                                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { AppIcon(icon) }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                                ChatComposerAction(null, true, {}, {})
                                ChatComposerAction(ChatReplyStatus(1, ChatReplyPhase.RECEIVING), false, {}, {})
                            }
                        }
                        AppNavigationBar(selected.value, enabled.value) {
                            clicks.incrementAndGet()
                            selected.value = it
                        }
                    }
                }
            }
        }
        val chat = compose.onNodeWithTag("nav-CHAT")
        val gateway = compose.onNodeWithTag("nav-GATEWAY")
        gateway.assertIsSelected()
        chat.performTouchInput { click() }
        chat.assertIsSelected()
        gateway.assertIsNotSelected()
        assertEquals(1, clicks.get())
        val device = UiDevice.getInstance(instrumentation)
        compose.waitForIdle()
        device.waitForIdle(1_000)
        val directory = File(context.getExternalFilesDir(null), "plugin-runtime").apply { mkdirs() }
        val image = File(directory, "control-icons.png")
        assertTrue(device.takeScreenshot(image))
        device.executeShellCommand("mkdir -p /data/local/tmp/magpie-plugin-runtime")
        device.executeShellCommand("cp ${image.absolutePath} /data/local/tmp/magpie-plugin-runtime/${image.name}")
        compose.runOnIdle { enabled.value = false }
        gateway.assertIsNotEnabled().performTouchInput { click() }
        compose.waitForIdle()
        chat.assertIsSelected()
        assertEquals(1, clicks.get())
    }
}
