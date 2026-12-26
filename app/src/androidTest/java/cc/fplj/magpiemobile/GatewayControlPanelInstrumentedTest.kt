package cc.fplj.magpiemobile

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import cc.fplj.magpiemobile.core.GatewayEngineController.Phase
import cc.fplj.magpiemobile.core.CatalogModel
import cc.fplj.magpiemobile.core.ModelEntry
import cc.fplj.magpiemobile.core.UsageRecord
import cc.fplj.magpiemobile.theme.MagpieTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GatewayControlPanelInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val session = ProviderSessionKey(5, 9)
    private val ready = NativeCoreSession.Snapshot(NativeCoreSession.Phase.READY, "", providerSession = session)
    private val catalog = AppShellState(
        catalogValid = true, catalogSession = session, selectedModel = "a",
        models = listOf(ModelEntry("a", "云雀 · 快速", "Local", 8192), ModelEntry("b", "山雀 · 推理", "Local", 8192)),
    )

    @Test fun referenceLookupIsIndependentOfTheActiveModelAndCanFindRowsBeyondTheFirstPage() {
        val entries = List(26) { CatalogModel("swift/$it", name = "Swift $it", maker = "Local") } +
            CatalogModel("cloud/vision", "云雀视觉", "Cloud", context = 128000, output = 8192, images = true)
        var reads = 0
        var selected: Pair<String, ProviderSessionKey>? = null
        val state = mutableStateOf(UsageUiState())
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        ModelCatalogCard(catalog, true, true, {}) { id, expected -> selected = id to expected }
                        ReferenceCatalogCard(true, state.value) {
                            reads++
                            state.value = UsageUiState(catalogLoaded = true, catalog = entries)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("浏览参考目录").performScrollTo().performClick()
        compose.onNodeWithText("支持图片").performClick()
        compose.onNodeWithText("云雀视觉").assertIsDisplayed()
        compose.onNodeWithText("Swift 1").assertDoesNotExist()
        captureWorkspace("reference-models.png")
        compose.onNodeWithTag("reference-search").performTextInput("swift")
        compose.onNodeWithText("未找到匹配项", substring = true).assertExists()
        compose.onNodeWithContentDescription("清除搜索").performClick()
        compose.onNodeWithTag("reference-search").performTextInput("CLOUD")
        compose.onNodeWithText("云雀视觉").assertExists()
        compose.onNodeWithContentDescription("关闭参考目录").performClick()
        compose.onNodeWithTag("reference-search").assertDoesNotExist()
        assertEquals(1, reads)
        assertEquals(null, selected)
        compose.onNodeWithTag("catalog-model-selector").performScrollTo().performClick()
        compose.onNodeWithTag("model-option:b").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("b" to session, selected) }
    }

    @Test fun usageFiltersAreLocalAndReadingMoreRequiresATap() {
        val records = listOf(
            UsageRecord(model = "swift-chat", statusCode = 200, durationMs = 320, totalTokens = 170),
            UsageRecord(model = "daily-summary", statusCode = 429, durationMs = 65, hasError = true),
            UsageRecord(model = "reason-2", statusCode = 200, durationMs = 840, totalTokens = 720),
            UsageRecord(model = "local-cancel", statusCode = 499, durationMs = 460, canceled = true),
            UsageRecord(model = "swift-vision", statusCode = 200, durationMs = 210, totalTokens = 80),
        ).map { it.copy(provider = "Local", timestamp = "2026-11-08T15:00:00Z") }
        val refreshes = mutableListOf<Int>()
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        RequestActivity(true, UsageUiState(requests = records)) { refreshes.add(it) }
                    }
                }
            }
        }
        compose.onNodeWithText("swift-vision").assertExists()
        captureWorkspace("recent-requests.png")
        compose.onNodeWithTag("request-filter-ERROR").performScrollTo().performClick()
        compose.onNodeWithText("daily-summary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("local-cancel").assertDoesNotExist()
        compose.onNodeWithText("swift-vision").assertDoesNotExist()
        compose.onNodeWithTag("request-filter-CANCELED").performScrollTo().performClick()
        compose.onNodeWithText("local-cancel").assertExists()
        compose.onNodeWithText("daily-summary").assertDoesNotExist()
        assertTrue(refreshes.isEmpty())
        compose.onNodeWithText("20 条").performScrollTo().performClick()
        assertEquals(listOf(20), refreshes)
    }

    @Test fun modelChoiceRetainsSessionAndAStalePickerClosesImmediately() {
        val connection = mutableStateOf(ready)
        val shell = mutableStateOf(catalog)
        var selected: Pair<String, ProviderSessionKey>? = null
        var refreshes = 0
        var launches = 0
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
                        GatewayControlPanel(
                            Phase.RUNNING, false, connection.value, shell.value, chatSending = false,
                            onRetryConnection = {}, onRefreshModels = { refreshes++ },
                            onSelectModel = { id, expected ->
                                selected = id to expected
                                shell.value = shell.value.copy(selectedModel = id)
                            },
                            onStart = {}, onStop = {}, onProviders = {}, onChat = { launches++ }, onOpen = {},
                        )
                    }
                }
            }
        }
        compose.onNodeWithTag("gateway-primary").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, launches)
        captureWorkspace("gateway-selected-model.png")
        compose.onNodeWithTag("gateway-model-selector").performScrollTo().performClick()
        compose.onNodeWithTag("model-option:b").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("b" to session, selected) }
        compose.onNodeWithTag("gateway-model-selector").assertTextContains("山雀 · 推理").performClick()
        compose.onNodeWithTag("model-selection-sheet").assertExists()
        compose.runOnIdle { connection.value = ready.copy(providerSession = session.copy(epoch = 10)) }
        compose.onNodeWithTag("model-selection-sheet").assertDoesNotExist()
        compose.onNodeWithTag("gateway-model-selector").assertDoesNotExist()
        compose.onNodeWithText("刷新目录").performScrollTo().performClick()
        assertEquals(1, refreshes)
        assertEquals(1, launches)
    }

    @Test fun largeTypeOnNarrowDarkPanelCanConfigureAndCopyJustTheLocalUrl() {
        var setups = 0
        val stopping = mutableStateOf(false)
        compose.setContent {
            MagpieTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.45f)) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(Modifier.safeDrawingPadding()) {
                            Column(Modifier.widthIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
                                GatewayControlPanel(
                                    Phase.RUNNING, stopping.value, ready, catalog.copy(models = emptyList()), chatSending = false,
                                    onRetryConnection = {}, onRefreshModels = {}, onSelectModel = { _, _ -> },
                                    onStart = {}, onStop = {}, onProviders = { setups++ }, onChat = {}, onOpen = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("配置提供商").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, setups)
        compose.onNodeWithTag("gateway-power-switch").performScrollTo().assertIsOn()
        captureWorkspace("gateway-dark-large-type.png")
        compose.onNodeWithTag("gateway-copy-url").performScrollTo().performClick()
        compose.runOnIdle {
            val clipboard = checkNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
            assertEquals("http://127.0.0.1:3425/v1", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
            stopping.value = true
        }
        compose.onNodeWithTag("gateway-power-switch").assertIsNotEnabled()
        compose.onNodeWithText("配置提供商").assertDoesNotExist()
    }
}

/** Keep the evidence alongside the report collected by the Actions emulator job. */
internal fun captureWorkspace(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val device = UiDevice.getInstance(instrumentation)
    val file = File(instrumentation.targetContext.getExternalFilesDir(null), name)
    device.waitForIdle()
    assertTrue(device.takeScreenshot(file))
    val destination = "/data/local/tmp/magpie-plugin-runtime"
    device.executeShellCommand("mkdir -p $destination")
    device.executeShellCommand("cp ${file.absolutePath} $destination/$name")
    assertEquals("$destination/$name", device.executeShellCommand("ls $destination/$name").trim())
}
