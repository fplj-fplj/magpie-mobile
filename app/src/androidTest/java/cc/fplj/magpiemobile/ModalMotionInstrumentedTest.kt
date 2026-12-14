package cc.fplj.magpiemobile

import android.app.Dialog
import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import cc.fplj.magpiemobile.theme.MagpieTheme
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModalMotionInstrumentedTest {
    @get:Rule
    @OptIn(ExperimentalTestApi::class)
    val compose = createAndroidComposeRule<ComponentActivity>(ModalTestMotionDurationScale())

    @Test
    fun fullScreenWindowOwnsItsGestureAndRetainsDraftOnCancellation() {
        val fixture = showModal(fullScreen = true)
        assertIndependentWindow(fixture)
        compose.onNodeWithTag("modal-draft").performTextReplacement("full-screen unsaved draft")
        val originalY = fixture.position.get().y

        startBack(fixture, progress = 0.6f)
        assertTrue("The dialog content follows its own back gesture", fixture.position.get().y > originalY)
        compose.runOnUiThread { dispatcher(fixture).dispatchOnBackCancelled() }
        compose.waitForIdle()

        assertEquals(0, fixture.dismissAttempts.get())
        assertEquals(0, fixture.outerBacks.get())
        assertEquals(originalY, fixture.position.get().y, 1f)
        compose.onNodeWithTag("modal-draft").assertTextEquals("full-screen unsaved draft")
        compose.onNodeWithTag("modal-action").performClick()
        assertEquals(1, fixture.actions.get())

        commitAndAwaitWindowExit(fixture)
    }

    @Test
    fun floatingWindowUsesItsOwnDispatcherAndAnimatesBeforeRemoval() {
        val fixture = showModal(fullScreen = false)
        assertIndependentWindow(fixture)
        compose.onNodeWithTag("modal-draft").performTextReplacement("floating unsaved draft")
        val originalY = fixture.position.get().y

        startBack(fixture, progress = 0.6f)
        assertTrue("The floating content follows its own back gesture", fixture.position.get().y > originalY)
        compose.runOnUiThread { dispatcher(fixture).dispatchOnBackCancelled() }
        compose.waitForIdle()

        assertEquals(0, fixture.dismissAttempts.get())
        assertEquals(0, fixture.outerBacks.get())
        assertEquals(originalY, fixture.position.get().y, 1f)
        compose.onNodeWithTag("modal-draft").assertTextEquals("floating unsaved draft")
        compose.onNodeWithTag("modal-action").performClick()
        assertEquals(1, fixture.actions.get())

        commitAndAwaitWindowExit(fixture)
    }

    @Test
    fun busyAndRejectedFullScreenDismissalsNeitherCloseNorReachTheActivity() {
        val fixture = ModalFixtureState().apply { dismissEnabled.value = false }
        showModal(fullScreen = true, fixture = fixture)
        assertIndependentWindow(fixture)
        compose.onNodeWithTag("modal-draft").performTextReplacement("protected unsaved draft")

        startBack(fixture, progress = 0.6f)
        compose.runOnUiThread { dispatcher(fixture).onBackPressed() }
        compose.waitForIdle()
        compose.runOnUiThread { dispatcher(fixture).dispatchOnBackCancelled() }
        compose.waitForIdle()

        assertEquals(0, fixture.dismissAttempts.get())
        assertEquals(0, fixture.dismissals.get())
        assertTrue(checkNotNull(fixture.window.get()).isShowing)

        compose.runOnUiThread {
            fixture.dismissEnabled.value = true
            fixture.acceptDismiss.set(false)
        }
        compose.waitForIdle()
        startBack(fixture, progress = 0.6f)
        compose.runOnUiThread { dispatcher(fixture).onBackPressed() }
        compose.waitForIdle()

        assertEquals(1, fixture.dismissAttempts.get())
        assertEquals(0, fixture.dismissals.get())
        assertEquals(0, fixture.outerBacks.get())
        assertTrue(checkNotNull(fixture.window.get()).isShowing)
        compose.onNodeWithTag("modal-draft").assertTextEquals("protected unsaved draft")
        compose.onNodeWithTag("modal-action").performClick()
        assertEquals(1, fixture.actions.get())

        fixture.acceptDismiss.set(true)
        commitAndAwaitWindowExit(fixture)
        assertEquals(2, fixture.dismissAttempts.get())
    }

    private fun showModal(
        fullScreen: Boolean,
        fixture: ModalFixtureState = ModalFixtureState(),
    ): ModalFixtureState {
        compose.runOnUiThread {
            compose.activity.onBackPressedDispatcher.addCallback(
                compose.activity,
                object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() {
                        fixture.outerBacks.incrementAndGet()
                    }
                },
            )
        }
        compose.setContent {
            MagpieTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize().testTag("modal-activity")) { Text("Activity content") }
                if (fullScreen) FullScreenDialog(
                    visible = fixture.visible.value,
                    dismissEnabled = fixture.dismissEnabled.value,
                    onDismissRequest = { fixture.requestDismiss() },
                ) {
                    ModalTestContent(fixture, fullScreen = true)
                } else MotionDialog(
                    visible = fixture.visible.value,
                    dismissEnabled = fixture.dismissEnabled.value,
                    onDismissRequest = { fixture.requestDismiss() },
                ) {
                    ModalTestContent(fixture, fullScreen = false)
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("modal-draft").assertIsDisplayed()
        return fixture
    }

    private fun assertIndependentWindow(fixture: ModalFixtureState) {
        compose.runOnIdle {
            val owner = checkNotNull(fixture.dispatcherOwner.get())
            val dialogDispatcher = checkNotNull(fixture.dispatcher.get())
            val lifecycleOwner = checkNotNull(fixture.lifecycleOwner.get())
            assertNotSame(compose.activity, owner)
            assertNotSame(compose.activity.onBackPressedDispatcher, dialogDispatcher)
            assertSame(owner.onBackPressedDispatcher, dialogDispatcher)
            assertNotSame(compose.activity, lifecycleOwner)
            assertSame(owner, lifecycleOwner)
            assertTrue(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            assertTrue(checkNotNull(fixture.window.get()).isShowing)
            assertTrue(dialogDispatcher.hasEnabledCallbacks())
        }
    }

    private fun startBack(fixture: ModalFixtureState, progress: Float) {
        hideIme(fixture)
        compose.runOnUiThread { dispatcher(fixture).dispatchOnBackStarted(backEvent(0f)) }
        compose.waitForIdle()
        compose.runOnUiThread { dispatcher(fixture).dispatchOnBackProgressed(backEvent(progress)) }
        compose.waitForIdle()
    }

    private fun hideIme(fixture: ModalFixtureState) {
        compose.runOnUiThread {
            val window = fixture.window.get()
            fixture.focusManager.get()?.clearFocus(force = true)
            val focusedView = window?.currentFocus
            focusedView?.clearFocus()
            val token = focusedView?.windowToken
                ?: window?.window?.decorView?.windowToken
                ?: compose.activity.window.decorView.windowToken
            (compose.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(token, 0)
        }
        compose.waitForIdle()
    }

    private fun commitAndAwaitWindowExit(fixture: ModalFixtureState) {
        startBack(fixture, progress = 0.45f)
        val window = checkNotNull(fixture.window.get())
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { dispatcher(fixture).onBackPressed() }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.runOnIdle {
            assertEquals(1, fixture.dismissals.get())
            assertFalse(fixture.visible.value)
            assertTrue("The window remains attached while its content animates out", window.isShowing)
            assertEquals(0, fixture.outerBacks.get())
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse("The window is removed after the exit animation settles", window.isShowing)
            assertEquals(1, fixture.dismissals.get())
            assertEquals(0, fixture.outerBacks.get())
        }
        compose.onNodeWithTag("modal-draft").assertDoesNotExist()
        compose.onNodeWithTag("modal-activity").assertIsDisplayed()
    }

    private fun dispatcher(fixture: ModalFixtureState): OnBackPressedDispatcher =
        checkNotNull(fixture.dispatcher.get())

    private fun backEvent(progress: Float) = BackEventCompat(
        touchX = 0f,
        touchY = 120f,
        progress = progress,
        swipeEdge = BackEventCompat.EDGE_LEFT,
    )
}

@Composable
private fun ModalTestContent(fixture: ModalFixtureState, fullScreen: Boolean) {
    val owner = checkNotNull(LocalOnBackPressedDispatcherOwner.current)
    val lifecycleOwner = LocalLifecycleOwner.current
    val focusManager = LocalFocusManager.current
    SideEffect {
        fixture.dispatcherOwner.set(owner)
        fixture.dispatcher.set(owner.onBackPressedDispatcher)
        fixture.lifecycleOwner.set(lifecycleOwner)
        fixture.window.set(owner as? Dialog)
        fixture.focusManager.set(focusManager)
    }
    Surface(
        modifier = (if (fullScreen) Modifier.fillMaxSize() else Modifier.size(300.dp, 260.dp))
            .testTag("modal-surface")
            .onGloballyPositioned { fixture.position.set(it.positionInWindow()) },
    ) {
        Column(Modifier.padding(24.dp)) {
            var draft by remember { mutableStateOf("initial draft") }
            Text("Modal content")
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.testTag("modal-draft"),
            )
            Button(
                onClick = { fixture.actions.incrementAndGet() },
                modifier = Modifier.testTag("modal-action"),
            ) { Text("Modal action") }
        }
    }
}

private class ModalFixtureState {
    val visible = mutableStateOf(true)
    val dismissEnabled = mutableStateOf(true)
    val acceptDismiss = AtomicBoolean(true)
    val dismissAttempts = AtomicInteger()
    val dismissals = AtomicInteger()
    val outerBacks = AtomicInteger()
    val actions = AtomicInteger()
    val dispatcherOwner = AtomicReference<OnBackPressedDispatcherOwner?>(null)
    val dispatcher = AtomicReference<OnBackPressedDispatcher?>(null)
    val lifecycleOwner = AtomicReference<LifecycleOwner?>(null)
    val window = AtomicReference<Dialog?>(null)
    val position = AtomicReference(Offset.Zero)
    val focusManager = AtomicReference<FocusManager?>(null)

    fun requestDismiss(): Boolean {
        dismissAttempts.incrementAndGet()
        if (!dismissEnabled.value || !acceptDismiss.get()) return false
        dismissals.incrementAndGet()
        visible.value = false
        return true
    }
}

private class ModalTestMotionDurationScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
