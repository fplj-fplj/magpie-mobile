package cc.fplj.magpiemobile

import cc.fplj.magpiemobile.core.GatewayEngineController.Phase
import cc.fplj.magpiemobile.core.ModelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayPanelStateTest {
    private val live = ProviderSessionKey(44, 3)
    private val connected = NativeCoreSession.Snapshot(NativeCoreSession.Phase.READY, "", providerSession = live)
    private val confirmed = AppShellState(
        models = listOf(ModelEntry("first", "First", null, null), ModelEntry("second", null, null, null)),
        catalogValid = true, catalogSession = live, selectedModel = "second",
    )

    @Test fun onlyAConfirmedSelectionCanInviteAnOnlineChat() {
        val ready = gatewayPanelState(Phase.RUNNING, false, connected, confirmed)
        assertEquals(GatewayShortcut.CHAT, ready.primary)
        assertEquals(2, ready.modelCount)
        assertEquals(live, ready.session)
        assertEquals("second", ready.model?.id)
        val unselected = gatewayPanelState(Phase.RUNNING, false, connected, confirmed.copy(selectedModel = "missing"))
        assertEquals(GatewayShortcut.CHOOSE, unselected.primary)
        assertNull(unselected.model)
        val empty = gatewayPanelState(Phase.RUNNING, false, connected, confirmed.copy(models = emptyList()))
        assertEquals(GatewayShortcut.SETUP, empty.primary)
        assertEquals(0, empty.modelCount)
        assertNull(empty.session)
        assertNull(empty.model)
    }

    @Test fun cacheNeverBecomesSelectableAfterAnOwnerOrEpochChangeOrDuringRefresh() {
        for (cache in listOf(
            confirmed.copy(catalogSession = live.copy(owner = 45)),
            confirmed.copy(catalogSession = live.copy(epoch = 2)),
            confirmed.copy(catalogSession = null),
            confirmed.copy(catalogValid = false),
            confirmed.copy(loadingModels = true),
        )) {
            val state = gatewayPanelState(Phase.RUNNING, false, connected, cache)
            assertEquals(if (cache.loadingModels) GatewayShortcut.OFFLINE_CHAT else GatewayShortcut.RELOAD, state.primary)
            assertNull(state.modelCount)
            assertNull(state.session)
            assertNull(state.model)
        }
    }

    @Test fun startingConnectingStoppingAndErrorsOfferLocalHistoryOrRecovery() {
        for (phase in Phase.entries.filter { it != Phase.RUNNING }) {
            val state = gatewayPanelState(phase, false, connected, confirmed)
            assertEquals(if (phase == Phase.BACKOFF || phase == Phase.FAILED)
                GatewayShortcut.DIAGNOSE else GatewayShortcut.OFFLINE_CHAT, state.primary)
            assertNull(state.session)
        }
        for (step in NativeCoreSession.Phase.entries) {
            val state = gatewayPanelState(Phase.RUNNING, false, NativeCoreSession.Snapshot(step, ""), confirmed)
            assertEquals(if (step == NativeCoreSession.Phase.CONNECTING)
                GatewayShortcut.OFFLINE_CHAT else GatewayShortcut.RECONNECT, state.primary)
            assertNull(state.session)
        }
        val stopping = gatewayPanelState(Phase.RUNNING, true, connected, confirmed)
        assertEquals(GatewayShortcut.OFFLINE_CHAT, stopping.primary)
        assertNull(stopping.session)
    }
}
