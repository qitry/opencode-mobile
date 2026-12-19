package ai.opencode.feature.drawer.usage

import ai.opencode.core.dependencies.DateClient
import ai.opencode.core.sharing.SharedStore
import ai.opencode.core.store.TestStore
import ai.opencode.core.testing.TestIsolationRule
import ai.opencode.server.OpenCodeClient
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeModelRef
import ai.opencode.server.model.OpenCodeSession
import ai.opencode.server.model.OpenCodeSessionPage
import ai.opencode.server.model.OpenCodeSessionPageRequest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class UsageInsightsTests {
    @get:Rule val isolation = TestIsolationRule()

    private val server = OpenCodeServer(url = "http://localhost:9", username = "", password = "")
    private val zone = ZoneId.of("UTC")

    private fun session(
        id: String,
        updatedAt: Instant,
        cost: Double? = null,
        model: OpenCodeModelRef? = null,
    ) = OpenCodeSession(
        id = id,
        serverTitle = id,
        projectID = "p",
        directory = "/project",
        updatedAt = updatedAt,
        cost = cost,
        model = model,
    )

    private fun export(input: Long, output: Long, created: Instant, providerID: String = "p", modelID: String = "m"): ByteArray =
        """
        {"data":{"info":{"id":"s"},"messages":[
          {"id":"u","type":"user","text":"hi"},
          {"id":"a","type":"assistant","model":{"id":"$modelID","providerID":"$providerID"},
           "time":{"created":${created.toEpochMilli()}},
           "tokens":{"input":$input,"output":$output,"reasoning":0,"cache":{"read":0,"write":0}}}
        ]}}
        """.trimIndent().encodeToByteArray()

    @Test
    fun parsesExportedAssistantTokensModelsAndDays() {
        val session = session("s1", Instant.ofEpochMilli(1_700_000_000_000), model = OpenCodeModelRef("fallback", "p"))
        val day1 = Instant.parse("2024-01-01T10:00:00Z")
        val day2 = Instant.parse("2024-01-02T10:00:00Z")
        val body = """
            {"data":{"info":{"id":"s1"},"messages":[
              {"id":"u","type":"user","text":"hi"},
              {"id":"a1","type":"assistant","model":{"id":"m1","providerID":"p1"},
               "time":{"created":${day1.toEpochMilli()}},
               "tokens":{"input":100,"output":20,"reasoning":5,"cache":{"read":300,"write":10}}},
              {"id":"a2","type":"assistant","model":{"id":"m2","providerID":"p2"},
               "time":{"created":${day2.toEpochMilli()}},
               "tokens":{"input":40,"output":10,"reasoning":0,"cache":{"read":0,"write":5}}},
              {"id":"a0","type":"assistant","tokens":{"input":0,"output":0,"reasoning":0,"cache":{"read":0,"write":0}}}
            ]}}
        """.trimIndent().encodeToByteArray()
        val usage = parseExportedUsage(body, session, zone)!!
        assertEquals(140L, usage.input)
        assertEquals(30L, usage.output)
        assertEquals(5L, usage.reasoning)
        assertEquals(300L, usage.cacheRead)
        assertEquals(15L, usage.cacheWrite)
        assertEquals(490L, usage.total)
        assertEquals(435L, usage.byModel["p1|m1"])
        assertEquals(55L, usage.byModel["p2|m2"])
        assertEquals(435L, usage.byDay[LocalDate.of(2024, 1, 1).toEpochDay().toString()])
        assertEquals(55L, usage.byDay[LocalDate.of(2024, 1, 2).toEpochDay().toString()])
        assertNull(parseExportedUsage("not json".encodeToByteArray(), session, zone))
    }

    @Test
    fun aggregatesTotalsModelsDaysAndRecentSessions() {
        val now = Instant.parse("2024-01-10T12:00:00Z")
        val day = LocalDate.of(2024, 1, 5).toEpochDay().toString()
        val s1 = session("s1", Instant.parse("2024-01-05T10:00:00Z"), cost = 1.5, model = OpenCodeModelRef("m1", "p1"))
        val s2 = session("s2", Instant.parse("2024-01-08T10:00:00Z"), cost = 0.5, model = OpenCodeModelRef("m2", "p2"))
        val prefix = "${server.persistenceID}|"
        val entries = mapOf(
            prefix + "s1" to CachedSessionUsage(
                updatedAtMillis = s1.updatedAt.toEpochMilli(),
                input = 100, output = 20, reasoning = 5, cacheRead = 300, cacheWrite = 10,
                byModel = mapOf("p1|m1" to 435),
                byDay = mapOf(day to 435),
            ),
            prefix + "s2" to CachedSessionUsage(
                updatedAtMillis = s2.updatedAt.toEpochMilli(),
                output = 55,
                byModel = mapOf("p2|m2" to 55),
                byDay = mapOf(day to 55),
                partial = true,
            ),
        )
        val snapshot = aggregateUsage(listOf(s1, s2), entries, prefix, now, failedSessions = 1, zone = zone)
        assertEquals(490L, snapshot.totalTokens)
        assertEquals(140L, snapshot.input)
        assertEquals(75L, snapshot.output)
        assertEquals(5L, snapshot.reasoning)
        assertEquals(300L, snapshot.cacheRead)
        assertEquals(15L, snapshot.cacheWrite)
        assertEquals(2.0, snapshot.totalCost, 1e-9)
        assertEquals(2, snapshot.sessionCount)
        assertEquals(1, snapshot.failedSessions)
        assertEquals(1, snapshot.partialSessions)
        assertEquals(listOf("m1", "m2"), snapshot.models.map { it.modelID })
        assertEquals(listOf(435L, 55L), snapshot.models.map { it.tokens })
        assertEquals(USAGE_DAYS, snapshot.days.size)
        assertEquals(LocalDate.of(2024, 1, 10).toEpochDay(), snapshot.days.last().epochDay)
        assertEquals(490L, snapshot.days.first { it.epochDay == LocalDate.of(2024, 1, 5).toEpochDay() }.tokens)
        assertEquals(listOf("s2", "s1"), snapshot.sessions.map { it.id })
        assertEquals(55L, snapshot.sessions.first().tokens)
    }

    @Test
    fun loadsCachesByUpdatedAtAndRefreshesOnDemand() = runTest {
        val shared = SharedStore.inMemory()
        val now = Instant.parse("2024-01-10T12:00:00Z")
        var s1 = session("s1", Instant.parse("2024-01-05T10:00:00Z"), cost = 1.0, model = OpenCodeModelRef("m", "p"))
        var s2 = session("s2", Instant.parse("2024-01-06T10:00:00Z"), cost = 2.0, model = OpenCodeModelRef("m", "p"))
        val exports = mutableListOf<String>()
        val client = OpenCodeClient.testValue.copy(
            sessionPage = { _, request, _ ->
                when (request) {
                    is OpenCodeSessionPageRequest.Search -> OpenCodeSessionPage(listOf(s1), "next")
                    is OpenCodeSessionPageRequest.After -> OpenCodeSessionPage(listOf(s2), null)
                }
            },
            archivedSessions = { _, _, _ -> emptyList() },
            exportSession = { _, sessionID ->
                exports += sessionID
                if (sessionID == "s1") export(100, 20, Instant.parse("2024-01-05T10:00:00Z")) else export(10, 5, Instant.parse("2024-01-06T10:00:00Z"))
            },
        )
        fun dependencies(block: ai.opencode.core.dependencies.DependencyValues.Builder.() -> Unit = {}): ai.opencode.core.dependencies.DependencyValues.Builder.() -> Unit = {
            this[SharedStore] = shared
            this[DateClient] = DateClient.constant(now)
            this[OpenCodeClient] = client
            block()
        }

        val first = TestStore(UsageInsightsFeature.State(server), UsageInsightsFeature(), this, dependencies())
        first.exhaustive = false
        first.send(UsageInsightsFeature.Action.LoadRequested)
        first.receive({ it is UsageInsightsFeature.Action.LoadFinished }, "first load finished")
        assertEquals(UsageInsightsFeature.Phase.Loaded, first.state.phase)
        val firstSnapshot = first.state.snapshot!!
        assertEquals(135L, firstSnapshot.totalTokens)
        assertEquals(3.0, firstSnapshot.totalCost, 1e-9)
        assertEquals(2, firstSnapshot.sessionCount)
        assertEquals(listOf("s1", "s2"), exports)
        first.finish()

        // Reopening reuses the fresh s1 and only reads the changed s2.
        s2 = s2.copy(updatedAt = Instant.parse("2024-01-07T10:00:00Z"))
        val second = TestStore(UsageInsightsFeature.State(server), UsageInsightsFeature(), this, dependencies())
        second.exhaustive = false
        second.send(UsageInsightsFeature.Action.LoadRequested)
        second.receive({ it is UsageInsightsFeature.Action.LoadFinished }, "incremental load finished")
        assertEquals(listOf("s1", "s2", "s2"), exports)
        assertEquals(135L, second.state.snapshot!!.totalTokens)

        // Refresh reads both again even when updatedAt matches.
        second.send(UsageInsightsFeature.Action.RefreshTapped)
        second.receive({ it is UsageInsightsFeature.Action.LoadFinished }, "refresh finished")
        assertEquals(listOf("s1", "s2", "s2", "s1", "s2"), exports)
        second.finish()
    }

    @Test
    fun cancelStopsLoadingAndReturnsToIdle() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = OpenCodeClient.testValue.copy(
            sessionPage = { _, _, _ -> OpenCodeSessionPage(listOf(session("s1", Instant.parse("2024-01-05T10:00:00Z"))), null) },
            archivedSessions = { _, _, _ -> emptyList() },
            exportSession = { _, _ ->
                started.complete(Unit)
                release.await()
                export(1, 1, Instant.parse("2024-01-05T10:00:00Z"))
            },
        )
        val store = TestStore(UsageInsightsFeature.State(server), UsageInsightsFeature(), this) {
            this[SharedStore] = SharedStore.inMemory()
            this[DateClient] = DateClient.constant(Instant.parse("2024-01-10T12:00:00Z"))
            this[OpenCodeClient] = client
        }
        store.exhaustive = false
        store.send(UsageInsightsFeature.Action.LoadRequested)
        assertEquals(UsageInsightsFeature.Phase.Loading, store.state.phase)
        started.await()
        store.send(UsageInsightsFeature.Action.CancelTapped)
        assertEquals(UsageInsightsFeature.Phase.Idle, store.state.phase)
        assertNull(store.state.snapshot)
        release.complete(Unit)
        store.finish()
    }
}
