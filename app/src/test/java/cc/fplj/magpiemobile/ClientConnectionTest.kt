package cc.fplj.magpiemobile

import cc.fplj.magpiemobile.core.RegisteredGatewayKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientConnectionTest {
    @Test fun noConfirmedModelUsesReadOnlyRequest() {
        val example = gatewayExample("  ", "dummy")
        assertEquals("curl $GATEWAY_BASE_URL/models -H 'Authorization: Bearer dummy'", example)
        assertFalse(example.contains("/chat/completions"))
    }

    @Test fun quotedModelNameRemainsOneJsonStringAndOneShellArgument() {
        val example = gatewayExample("model's \"test\"\nversion", "simple")
        assertTrue(example.contains("model'\\''s \\\"test\\\"\\nversion"))
        assertTrue(example.contains("/chat/completions"))
        assertTrue(example.contains("'Authorization: Bearer simple'"))
    }

    @Test fun searchUsesOnlyVisibleMetadata() {
        val keys = listOf(
            RegisteredGatewayKey("client", "Notes", secret = "private", models = listOf("Local/Swift")),
            RegisteredGatewayKey("reader", "Desk", aliases = mapOf("fast" to "Local/Swift")),
            RegisteredGatewayKey("proxy", "Router", aliases = mapOf("vision" to "Cloud/Target")),
        )
        assertEquals(keys, matchingClientKeys(keys, "  "))
        assertEquals(keys.take(1), matchingClientKeys(keys, "swIFT"))
        assertEquals(keys.takeLast(1), matchingClientKeys(keys, " fast "))
        assertEquals(keys.take(2), matchingClientKeys(keys, "Swift"))
        assertEquals(listOf(keys.last()), matchingClientKeys(keys, "target"))
        assertTrue(matchingClientKeys(keys, "private").isEmpty())
        assertEquals(listOf(keys[1]), matchingClientKeys(keys, "read"))
    }

    @Test fun incompleteAliasesOrDuplicateNamesBlockTheEntireChange() {
        assertNull(parseClientAliases("a=local/swift\ninvalid"))
        assertNull(parseClientAliases("a=local/swift\n a =local/other"))
        assertNull(parseClientAliases("a=   "))
        assertNull(parseClientAliases("  =target"))
        assertEquals(emptyMap<String, String>(), parseClientAliases("\n  "))
        assertEquals(mapOf("a" to "local/swift", "b" to "x"), parseClientAliases(" a =local/swift\n\n b=x\n"))
    }
}
