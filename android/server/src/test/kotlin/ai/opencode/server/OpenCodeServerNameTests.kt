package ai.opencode.server

import kotlin.random.Random
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeServerNameTests {
    @Test fun generatedNameIsFriendlyCamelCase() {
        val name = randomServerName(random = Random(1))
        assertTrue(name.isNotBlank())
        assertTrue("Expected CamelCase, got $name", name.first().isUpperCase() && name.drop(1).any { it.isUpperCase() })
        assertTrue("Expected letters only, got $name", name.all { it.isLetter() })
    }

    @Test fun generatedNameAvoidsSavedNamesAndDisplayNames() {
        val taken = listOf(
            OpenCodeServer(url = "http://10.0.0.1:4096", username = "opencode", password = "a", name = "AmberFox"),
            OpenCodeServer(url = "http://10.0.0.2:4096", username = "opencode", password = "b", name = "BreezyOwl"),
        )
        repeat(40) { seed ->
            val name = randomServerName(among = taken, random = Random(seed))
            assertNotEquals("AmberFox", name)
            assertNotEquals("BreezyOwl", name)
        }
        val repeated = randomServerName(among = taken, random = Random(7))
        assertFalse(repeated.isBlank())
    }
}
