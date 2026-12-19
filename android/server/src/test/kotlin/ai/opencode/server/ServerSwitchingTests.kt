package ai.opencode.server

import ai.opencode.core.testing.TestIsolationRule
import kotlinx.serialization.json.Json
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ServerSwitchingTests {
    @get:Rule val isolation = TestIsolationRule()

    // MARK: Names

    @Test
    fun friendlyNamesNeverShowAnAddress() {
        fun unnamed(url: String, others: List<String> = emptyList()) =
            OpenCodeServer(url = url, username = "opencode", password = "", alternateURLs = others)
        // An unnamed server gets a CamelCase name, never its URL, host, or IP.
        val addresses = listOf(
            "http://100.101.102.103:4096",
            "http://192.168.1.20:4096",
            "https://devbox.example.com",
            "http://10.0.0.4",
            "http://[fd7a:115c:a1e0::1]:4096",
            "http://[::1]",
            "http://basebook.local:4096",
        )
        for (address in addresses) {
            val server = unnamed(address, listOf("http://kits-mac.tail1234.ts.net:4096"))
            val name = server.friendlyName
            assertTrue("Expected CamelCase, got $name", name.first().isUpperCase() && name.drop(1).any { it.isUpperCase() })
            assertTrue("Expected letters only, got $name", name.all { it.isLetter() })
            assertFalse("Never the host: $name", name.contains("192") || name.contains("devbox", ignoreCase = true) || name.contains("basebook", ignoreCase = true))
            // The fallback is stable for the same server and saved list.
            assertEquals(name, server.friendlyName(among = listOf(server)))
        }
        // The address-only helper stays available for callers that explicitly want it.
        assertEquals("Server 1c2d", friendlyServerName("fe80::1c2d%en0"))
        assertEquals("Server 5", friendlyServerName("[fd7a:115c::5]:4096"))
        assertEquals("Studio", friendlyServerName("studio:4096"))
        // The user's own name always wins.
        val named = unnamed("http://192.168.1.20:4096").copy(name = "Kit’s Studio")
        assertEquals("Kit’s Studio", named.friendlyName)
    }

    @Test
    fun unnamedServersGetRandomCamelCaseNamesAndNamedServersKeepTheirs() {
        fun server(url: String, name: String? = null) = OpenCodeServer(url = url, username = "opencode", password = "", name = name)
        val first = server("http://10.0.2.2:4196")
        val second = server("http://10.0.2.2:4197")
        val saved = listOf(first, second, server("http://192.168.1.20:4096"))
        val name = first.friendlyName(among = saved)
        assertTrue(name.isNotBlank())
        assertTrue("Expected CamelCase, got $name", name.first().isUpperCase() && name.drop(1).any { it.isUpperCase() })
        assertFalse(name.contains("10.0.2.2"))
        assertEquals(name, first.friendlyName(among = saved))
        // A chosen name stays as given, even when it looks like an old generated one.
        val named = server("http://10.0.2.2:4197", name = "Server 2")
        assertEquals("Server 2", named.friendlyName(among = listOf(first, named)))
        // The same unnamed server keeps the same fallback when another named server joins.
        assertEquals(name, first.friendlyName(among = saved + named))
    }

    @Test
    fun defaultNameIsRandomCamelCaseNeverTheAddress() {
        val paired = OpenCodeServer(
            url = "https://k7q2m9x4.opentunnel.xyz", username = "opencode", password = "",
            alternateURLs = listOf("http://192.168.1.20:4096", "http://basebook.tail1234.ts.net:4096"),
        )
        assertEquals(paired.defaultName, paired.displayName)
        assertTrue(paired.displayName.first().isUpperCase() && paired.displayName.drop(1).any { it.isUpperCase() })
        assertTrue(paired.displayName.all { it.isLetter() })
        assertFalse(paired.displayName.contains("basebook"))
        assertFalse(paired.displayName.contains("192.168"))

        val bonjour = OpenCodeServer(
            url = "http://10.0.0.4:4096", username = "opencode", password = "",
            alternateURLs = listOf("http://studio.local:4096"),
        )
        assertTrue(bonjour.displayName.all { it.isLetter() })
        assertFalse(bonjour.displayName.contains("studio"))
        assertEquals(bonjour.displayName, bonjour.defaultName)
    }

    @Test
    fun aChosenNameWinsAndABlankOneFallsBackToRandom() {
        var server = OpenCodeServer(url = "http://basebook.local:4096", username = "opencode", password = "", name = "  Work Mac ")
        assertEquals("Work Mac", server.displayName)
        server = server.copy(name = "   ")
        assertTrue(server.displayName.all { it.isLetter() })
        assertFalse(server.displayName.contains("basebook"))
        assertEquals(server.defaultName, server.displayName)
    }

    @Test
    fun savedServersFromBeforeNamesAndHeadersStillDecode() {
        val old = """{"url":"http://10.0.0.4:4096","username":"opencode","password":"pw"}"""
        val server = Json.decodeFromString(OpenCodeServer.serializer(), old)
        assertNull(server.name)
        assertTrue(server.headers.isEmpty())
        assertTrue(server.alternateURLs.isEmpty())

        val named = server.copy(name = "Studio", headers = listOf(OpenCodeServer.Header("CF-Access-Client-Id", "id")))
        val roundTrip = Json.decodeFromString(OpenCodeServer.serializer(), Json.encodeToString(OpenCodeServer.serializer(), named))
        assertEquals(named, roundTrip)
        // Neither changes which saved entry this is.
        assertEquals(server.persistenceID, named.persistenceID)
    }

    @Test
    fun everyAddressTriedKeepsTheNameAndHeaders() {
        val server = OpenCodeServer(
            url = "http://a.example", username = "opencode", password = "", alternateURLs = listOf("http://b.example"),
            name = "Studio", headers = listOf(OpenCodeServer.Header("X-Proxy", "1")),
        )
        val moved = server.at("http://b.example")
        assertEquals("Studio", moved.name)
        assertEquals(server.headers, moved.headers)
    }

    // MARK: Headers

    @Test
    fun headersGoOutWithEveryRequestAndThePasswordSuppliesAuthorization() {
        val server = OpenCodeServer(
            url = "https://studio.example", username = "opencode", password = "pw",
            headers = listOf(
                OpenCodeServer.Header("CF-Access-Client-Id", "id"),
                OpenCodeServer.Header("Authorization", "Bearer proxy"),
                OpenCodeServer.Header("Bad Name", "skipped"),
            ),
        )
        val request = server.authorize(Request.Builder().url("https://studio.example/api/info")).build()
        assertEquals("id", request.header("CF-Access-Client-Id"))
        assertEquals(server.basicAuthorization, request.header("Authorization"))
        assertNull(request.header("Bad Name"))

        // File reads (transcript images, the file viewer) carry them too.
        val read = server.fileReadRequest(location = "/work", relativePath = "a.png")
        assertNotNull(read)
        assertEquals("id", read!!.header("CF-Access-Client-Id"))

        // Without a password, an Authorization header for a proxy goes through.
        val open = server.copy(password = "")
        val proxied = open.authorize(Request.Builder().url("https://studio.example/api/info")).build()
        assertEquals("Bearer proxy", proxied.header("Authorization"))
    }
}
