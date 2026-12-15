package cc.fplj.magpiemobile

import androidx.activity.BackEventCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.fplj.magpiemobile.theme.MagpieTheme
import cc.fplj.magpiemobile.theme.UiMotion
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageMotionInstrumentedTest {
    @get:Rule
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>(TestMotionDurationScale())

    @Test
    fun predictiveBackCommitsExactlyOnceToThePreviousPage() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        dispatchPredictiveBack(progress = 0.72f, commit = true)
        compose.waitUntil(5_000) { route.value == MotionTestRoute.HOME && commits.get() == 1 }
        compose.waitForIdle()

        assertEquals(1, commits.get())
        compose.onNodeWithTag("motion-page-HOME").assertIsDisplayed()
    }

    @Test
    fun nearCompletePredictiveBackKeepsItsCommitSettleDuration() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val commits = AtomicInteger()
        val disposedPages = AtomicInteger()
        val settledPages = CopyOnWriteArrayList<MotionTestRoute>()
        setContent(
            route = route,
            canNavigateBack = mutableStateOf(true),
            commits = commits,
            initial = MotionTestRoute.DETAIL,
            onSettled = { page -> settledPages.add(page) },
            onPageDisposed = { page -> if (page == MotionTestRoute.DETAIL) disposedPages.incrementAndGet() },
        )
        compose.waitForIdle()
        settledPages.clear()

        startPredictiveBack(progress = 0.94f)
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.mainClock.advanceTimeBy(96)
            compose.waitForIdle()
            compose.waitUntil(5_000) { route.value == MotionTestRoute.HOME }

            assertEquals(1, commits.get())
            assertEquals("The outgoing page remains until the fixed settle finishes", 0, disposedPages.get())
            assertFalse("The route is not reported settled during the release animation",
                settledPages.contains(MotionTestRoute.HOME))

            compose.mainClock.advanceTimeBy(UiMotion.predictiveBackSettle.toLong())
            compose.mainClock.advanceTimeByFrame()
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.waitForIdle()

        assertTrue(settledPages.contains(MotionTestRoute.HOME))
        assertEquals(1, disposedPages.get())
    }

    @Test
    fun predictiveBackTravelScalesWithPageSizeAndGestureEdge() {
        assertEquals(367, predictiveBackTravel(fullSize = 360, edgeSign = 1))
        assertEquals(734, predictiveBackTravel(fullSize = 720, edgeSign = 1))
        assertEquals(-367, predictiveBackTravel(fullSize = 360, edgeSign = -1))
        assertEquals(734, predictiveBackDialogTravel(contentHeight = 180, screenHeight = 720))
    }

    @Test
    fun cancelledPredictiveBackRestoresTheCurrentPageWithoutCommitting() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()
        compose.onNodeWithTag("detail-draft").performTextReplacement("unsaved draft")
        compose.onNodeWithTag("detail-ephemeral").performTextReplacement("ephemeral draft")

        dispatchPredictiveBack(progress = 0.68f, commit = false)
        compose.waitForIdle()

        assertEquals(MotionTestRoute.DETAIL, route.value)
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-DETAIL").assertIsDisplayed()
        compose.onNodeWithTag("detail-draft").assertTextEquals("unsaved draft")
        compose.onNodeWithTag("detail-ephemeral").assertTextEquals("ephemeral draft")

        dispatchPredictiveBack(progress = 0.8f, commit = true, edge = BackEventCompat.EDGE_RIGHT)
        assertEquals(MotionTestRoute.HOME, route.value)
        assertEquals(1, commits.get())
    }

    @Test
    fun backGuardRejectsAnInFlightGestureWhenThePageBecomesBusy() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        startPredictiveBack(0.55f)
        compose.runOnUiThread { canNavigateBack.value = false }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(MotionTestRoute.DETAIL, route.value)
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-DETAIL").assertIsDisplayed()
    }

    @Test
    fun busyPageCannotAcquireACommitByUnlockingDuringTheSameGesture() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(false)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        startPredictiveBack(0.5f)
        compose.runOnUiThread { canNavigateBack.value = true }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(MotionTestRoute.DETAIL, route.value)
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-DETAIL").assertIsDisplayed()
    }

    @Test
    fun anotherNavigationDuringTheGestureDoesNotCommitTheStaleBackTarget() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        startPredictiveBack(0.6f)
        compose.runOnUiThread { route.value = MotionTestRoute.SETTINGS }
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(MotionTestRoute.SETTINGS, route.value)
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-SETTINGS").assertIsDisplayed()
    }

    @Test
    fun threeButtonOrHardwareBackUsesTheSameSingleCommitPath() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(MotionTestRoute.HOME, route.value)
        assertEquals(1, commits.get())
        compose.onNodeWithTag("motion-page-HOME").assertIsDisplayed()
    }

    @Test
    fun rejectedBackCommitRestoresTheDraftAndAllowsTheNextGesture() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val commits = AtomicInteger()
        val attempts = AtomicInteger()
        val detailActions = AtomicInteger()
        val accepted = AtomicBoolean(false)
        setContent(
            route = route,
            canNavigateBack = mutableStateOf(true),
            commits = commits,
            initial = MotionTestRoute.DETAIL,
            detailActions = detailActions,
            acceptBack = {
                attempts.incrementAndGet()
                accepted.get()
            },
        )
        compose.waitForIdle()
        compose.onNodeWithTag("detail-ephemeral").performTextReplacement("guarded unsaved draft")

        dispatchPredictiveBack(progress = 0.75f, commit = true)

        assertEquals(1, attempts.get())
        assertEquals(0, commits.get())
        assertEquals(MotionTestRoute.DETAIL, route.value)
        compose.onNodeWithTag("detail-ephemeral").assertTextEquals("guarded unsaved draft")
        compose.onNodeWithTag("detail-action").performClick()
        assertEquals(1, detailActions.get())

        accepted.set(true)
        dispatchPredictiveBack(progress = 0.8f, commit = true)

        assertEquals(2, attempts.get())
        assertEquals(1, commits.get())
        assertEquals(MotionTestRoute.HOME, route.value)
        compose.onNodeWithTag("motion-page-HOME").assertIsDisplayed()
    }

    @Test
    fun lockedBusyPageConsumesBackWithoutInvokingNavigation() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(false)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL)
        compose.waitForIdle()

        dispatchPredictiveBack(progress = 0.7f, commit = true)
        compose.waitForIdle()

        assertEquals(MotionTestRoute.DETAIL, route.value)
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-DETAIL").assertIsDisplayed()
    }

    @Test
    fun rootWithoutBackTargetLeavesSystemBackAvailable() {
        val route = mutableStateOf(MotionTestRoute.HOME)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        val fallbackCalls = AtomicInteger()
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.addCallback(
                compose.activity,
                object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        fallbackCalls.incrementAndGet()
                    }
                },
            )
        }
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.HOME)
        compose.waitForIdle()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(1, fallbackCalls.get())
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-HOME").assertIsDisplayed()
    }

    @Test
    fun disabledBackHandlingLeavesTheKeyboardOrOuterOwnerInControl() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        val fallbackCalls = AtomicInteger()
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.addCallback(
                compose.activity,
                object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        fallbackCalls.incrementAndGet()
                    }
                },
            )
        }
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.DETAIL, backEnabled = false)
        compose.waitForIdle()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()

        assertEquals(1, fallbackCalls.get())
        assertEquals(0, commits.get())
        compose.onNodeWithTag("motion-page-DETAIL").assertIsDisplayed()
    }

    @Test
    fun rapidPageRoundTripsKeepSaveableStateAndHideDepartedPageSemantics() {
        val route = mutableStateOf(MotionTestRoute.HOME)
        val canNavigateBack = mutableStateOf(true)
        val commits = AtomicInteger()
        setContent(route, canNavigateBack, commits, initial = MotionTestRoute.HOME)
        compose.waitForIdle()

        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("open-detail").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32)

        val incomingBounds = compose.onNodeWithTag("motion-page-DETAIL").fetchSemanticsNode().boundsInRoot
        assertTrue("Forward transition should offset the incoming page", incomingBounds.left > 0f)
        compose.onNodeWithTag("motion-page-HOME").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.onNodeWithTag("detail-draft").performTextReplacement("kept draft")
        compose.mainClock.autoAdvance = false
        listOf(
            MotionTestRoute.HOME,
            MotionTestRoute.DETAIL,
            MotionTestRoute.HOME,
            MotionTestRoute.DETAIL,
        ).forEach { nextRoute ->
            compose.runOnUiThread { route.value = nextRoute }
            compose.mainClock.advanceTimeByFrame()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.onNodeWithTag("detail-draft").assertIsDisplayed()
        compose.onNodeWithTag("detail-draft").assertTextEquals("kept draft")
        assertEquals(MotionTestRoute.DETAIL, route.value)
        assertTrue("Settled transition returns content to its original position",
            abs(compose.onNodeWithTag("motion-page-DETAIL").fetchSemanticsNode().boundsInRoot.left) < 1f)
    }

    @Test
    fun exitingPageCannotReceiveTouchesOrExposeItsActionsToAccessibility() {
        val route = mutableStateOf(MotionTestRoute.DETAIL)
        val commits = AtomicInteger()
        val detailActions = AtomicInteger()
        setContent(
            route = route,
            canNavigateBack = mutableStateOf(true),
            commits = commits,
            initial = MotionTestRoute.DETAIL,
            detailActions = detailActions,
        )
        compose.waitForIdle()
        val actionCenter = compose.onNodeWithTag("detail-action").fetchSemanticsNode().boundsInRoot.center

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { route.value = MotionTestRoute.HOME }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(32)
        compose.onNodeWithTag("detail-action").assertDoesNotExist()
        compose.onRoot().performTouchInput { click(actionCenter) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(0, detailActions.get())
        compose.onNodeWithTag("motion-page-HOME").assertIsDisplayed()
    }

    private fun setContent(
        route: MutableState<MotionTestRoute>,
        canNavigateBack: State<Boolean>,
        commits: AtomicInteger,
        initial: MotionTestRoute,
        backEnabled: Boolean = true,
        detailActions: AtomicInteger = AtomicInteger(),
        acceptBack: () -> Boolean = { true },
        onSettled: (MotionTestRoute) -> Unit = {},
        onPageDisposed: (MotionTestRoute) -> Unit = {},
    ) {
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) {
                    MotionTestContent(
                        route = route,
                        canNavigateBack = canNavigateBack,
                        commits = commits,
                        initial = initial,
                        backEnabled = backEnabled,
                        detailActions = detailActions,
                        acceptBack = acceptBack,
                        onSettled = onSettled,
                        onPageDisposed = onPageDisposed,
                    )
                }
            }
        }
    }

    private fun dispatchPredictiveBack(
        progress: Float,
        commit: Boolean,
        edge: Int = BackEventCompat.EDGE_LEFT,
    ) {
        startPredictiveBack(progress, edge)
        compose.runOnUiThread {
            val dispatcher = compose.activity.onBackPressedDispatcher
            if (commit) dispatcher.onBackPressed() else dispatcher.dispatchOnBackCancelled()
        }
        compose.waitForIdle()
    }

    private fun startPredictiveBack(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) {
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.dispatchOnBackStarted(backEvent(0f, edge))
        }
        compose.waitForIdle()
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.dispatchOnBackProgressed(backEvent(progress, edge))
        }
        compose.waitForIdle()
    }

    private fun backEvent(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) = BackEventCompat(
        touchX = 0f,
        touchY = 120f,
        progress = progress,
        swipeEdge = edge,
    )
}

@Composable
private fun MotionTestContent(
    route: MutableState<MotionTestRoute>,
    canNavigateBack: State<Boolean>,
    commits: AtomicInteger,
    initial: MotionTestRoute,
    backEnabled: Boolean,
    detailActions: AtomicInteger,
    acceptBack: () -> Boolean,
    onSettled: (MotionTestRoute) -> Unit,
    onPageDisposed: (MotionTestRoute) -> Unit,
) {
    val pageStates = rememberSaveableStateHolder()
    val target = route.value
    PageMotionHost(
        targetState = target,
        backTarget = target.backTarget(),
        backEnabled = backEnabled,
        canNavigateBack = canNavigateBack.value,
        initialState = initial,
        motion = { from, to ->
            if (from.ordinal < to.ordinal) PageMotionDirection.Forward else PageMotionDirection.Backward
        },
        onBack = {
            if (acceptBack()) {
                commits.incrementAndGet()
                route.value = route.value.backTarget() ?: route.value
                true
            } else false
        },
        onSettled = onSettled,
    ) { page ->
        DisposableEffect(page) {
            onDispose { onPageDisposed(page) }
        }
        pageStates.SaveableStateProvider(page.name) {
            Box(Modifier.fillMaxSize().testTag("motion-page-${page.name}")) {
                Column {
                    Text(page.name)
                    when (page) {
                        MotionTestRoute.HOME -> Button(
                            modifier = Modifier.testTag("open-detail"),
                            onClick = { route.value = MotionTestRoute.DETAIL },
                        ) { Text("Open detail") }
                        MotionTestRoute.DETAIL -> {
                            var draft by rememberSaveable { mutableStateOf("initial draft") }
                            var ephemeral by remember { mutableStateOf("initial ephemeral") }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.testTag("detail-draft"),
                            )
                            OutlinedTextField(
                                value = ephemeral,
                                onValueChange = { ephemeral = it },
                                modifier = Modifier.testTag("detail-ephemeral"),
                            )
                            Button(
                                onClick = { detailActions.incrementAndGet() },
                                modifier = Modifier.testTag("detail-action"),
                            ) { Text("Detail action") }
                        }
                        MotionTestRoute.SETTINGS -> Text("Settings")
                    }
                }
            }
        }
    }
}

private enum class MotionTestRoute {
    HOME,
    DETAIL,
    SETTINGS,
}

private fun MotionTestRoute.backTarget(): MotionTestRoute? = when (this) {
    MotionTestRoute.HOME -> null
    MotionTestRoute.DETAIL -> MotionTestRoute.HOME
    MotionTestRoute.SETTINGS -> MotionTestRoute.DETAIL
}

private class TestMotionDurationScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
