package ai.opencode.feature.drawer.usage

import ai.opencode.core.dependencies.DateClient
import ai.opencode.core.dependencies.dependency
import ai.opencode.core.log.AppLog
import ai.opencode.core.sharing.FileDirectory
import ai.opencode.core.sharing.SharedKey
import ai.opencode.core.sharing.shared
import ai.opencode.core.store.Effect
import ai.opencode.core.store.Reduced
import ai.opencode.core.store.Reducer
import ai.opencode.core.store.cancellable
import ai.opencode.core.strings.localized
import ai.opencode.feature.drawer.R
import ai.opencode.server.OpenCodeClient
import ai.opencode.server.OpenCodeClientError
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.model.OpenCodeModelRef
import ai.opencode.server.model.OpenCodeSession
import ai.opencode.server.model.OpenCodeSessionPageRequest
import ai.opencode.server.model.OpenCodeTranscriptItem
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val USAGE_CONCURRENCY = 5
internal const val USAGE_SESSION_PAGE_SIZE = 100
internal const val USAGE_MAX_SESSION_PAGES = 100
internal const val USAGE_ARCHIVED_LIMIT = 100
internal const val USAGE_TRANSCRIPT_LIMIT = 200
internal const val USAGE_DAYS = 14

/** One model's token counts inside a session. */
@Serializable
data class ModelTokenUsage(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
) {
    val total: Long get() = input + output + reasoning + cacheRead + cacheWrite
}

/** One session's token counts, cached by the session's [updatedAtMillis]. */
@Serializable
data class CachedSessionUsage(
    val updatedAtMillis: Long,
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    /** `"providerID|modelID"` → tokens. */
    val byModel: Map<String, Long> = emptyMap(),
    /** `"providerID|modelID"` → token breakdown for pricing. */
    val modelTokens: Map<String, ModelTokenUsage> = emptyMap(),
    /** Epoch day (as a string) → tokens. */
    val byDay: Map<String, Long> = emptyMap(),
    /** True when only output tokens were available (the transcript fallback). */
    val partial: Boolean = false,
) {
    val total: Long get() = input + output + reasoning + cacheRead + cacheWrite
}

/** Per-session usage cache, keyed by `"<serverID>|<sessionID>"`. */
internal val UsageInsightsCacheKey = SharedKey.fileStorage<Map<String, CachedSessionUsage>>(
    FileDirectory.Caches,
    "usage-insights-cache.json",
    emptyMap(),
)

data class ModelUsage(
    val providerID: String?,
    val modelID: String,
    val tokens: Long,
    val sessions: Int,
    /** False when the catalog has no price for this model. */
    val priced: Boolean = true,
)

data class DayUsage(val epochDay: Long, val tokens: Long)

data class SessionUsageSummary(
    val id: String,
    val title: String,
    val updatedAtMillis: Long,
    /** The server-reported cost, when configured. */
    val cost: Double?,
    val model: OpenCodeModelRef?,
    val tokens: Long,
    val input: Long,
    val output: Long,
    val reasoning: Long,
    val cacheRead: Long,
    val cacheWrite: Long,
    /** Cost estimated from models.dev prices when the server had none. */
    val estimatedCost: Double? = null,
    val costEstimated: Boolean = false,
)

data class UsageSnapshot(
    val input: Long = 0,
    val output: Long = 0,
    val reasoning: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
    /** Actual server cost plus any estimated cost. */
    val totalCost: Double = 0.0,
    val totalCostActual: Double = 0.0,
    val totalCostEstimated: Double = 0.0,
    val sessionCount: Int = 0,
    val models: List<ModelUsage> = emptyList(),
    val days: List<DayUsage> = emptyList(),
    val sessions: List<SessionUsageSummary> = emptyList(),
    val failedSessions: Int = 0,
    val partialSessions: Int = 0,
    val estimatedSessions: Int = 0,
    val unpricedSessions: Int = 0,
    val unknownModels: Int = 0,
    val pricingAvailable: Boolean = false,
) {
    val totalTokens: Long get() = input + output + reasoning + cacheRead + cacheWrite

    val hasUsage: Boolean get() = sessionCount > 0 && (totalTokens > 0 || totalCost > 0.0)
}

/**
 * Usage Insights: reads every session on the current server, sums its assistant token usage and
 * session cost, and keeps per-model and per-day totals for the charts. Message usage is cached by
 * session `updatedAt`, so reopening only reads sessions that changed.
 */
class UsageInsightsFeature : Reducer<UsageInsightsFeature.State, UsageInsightsFeature.Action> {
    enum class Phase { Idle, Loading, Loaded, Failed }

    data class Progress(val completed: Int = 0, val total: Int = 0) {
        val fraction: Float?
            get() = if (total > 0) (completed.toFloat() / total).coerceIn(0f, 1f) else null
    }

    data class State(
        val server: OpenCodeServer,
        val phase: Phase = Phase.Idle,
        val snapshot: UsageSnapshot? = null,
        val progress: Progress = Progress(),
        val errorMessage: String? = null,
    ) {
        val isLoading: Boolean get() = phase == Phase.Loading
    }

    sealed interface Action {
        data object LoadRequested : Action
        data object RefreshTapped : Action
        data object CancelTapped : Action
        data class LoadProgress(val completed: Int, val total: Int) : Action
        data class LoadFinished(
            val snapshot: UsageSnapshot,
            val entries: Map<String, CachedSessionUsage>,
            val validKeys: Set<String>,
            /** A newly fetched models.dev catalog to cache; null keeps the cached one. */
            val pricing: ModelsDevCatalog? = null,
        ) : Action
        data class LoadFailed(val message: String?) : Action
    }

    private object CancelID {
        data object Load
    }

    override fun reduce(state: State, action: Action): Reduced<State, Action> = when (action) {
        Action.LoadRequested -> if (state.phase == Phase.Loading) Reduced(state) else startLoad(state, force = false)
        Action.RefreshTapped -> if (state.phase == Phase.Loading) Reduced(state) else startLoad(state, force = true)
        Action.CancelTapped -> {
            if (state.phase != Phase.Loading) {
                Reduced(state)
            } else {
                Reduced(
                    state.copy(
                        phase = if (state.snapshot != null) Phase.Loaded else Phase.Idle,
                        progress = Progress(),
                        errorMessage = null,
                    ),
                    Effect.cancel(CancelID.Load),
                )
            }
        }
        is Action.LoadProgress -> {
            if (state.phase != Phase.Loading) Reduced(state)
            else Reduced(state.copy(progress = Progress(action.completed, action.total)))
        }
        is Action.LoadFinished -> {
            if (state.phase != Phase.Loading) {
                Reduced(state)
            } else {
                writeCache(state.server, action.entries, action.validKeys)
                action.pricing?.let { shared(ModelsDevPricingCacheKey).set(it) }
                Reduced(
                    state.copy(
                        phase = Phase.Loaded,
                        snapshot = action.snapshot,
                        progress = Progress(action.snapshot.sessionCount, action.snapshot.sessionCount),
                        errorMessage = null,
                    ),
                )
            }
        }
        is Action.LoadFailed -> {
            if (state.phase != Phase.Loading) {
                Reduced(state)
            } else {
                val message = action.message ?: localized(R.string.drawer_usage_insights_load_failed_message)
                Reduced(
                    state.copy(
                        phase = if (state.snapshot != null) Phase.Loaded else Phase.Failed,
                        progress = Progress(),
                        errorMessage = message,
                    ),
                )
            }
        }
    }

    private fun writeCache(server: OpenCodeServer, entries: Map<String, CachedSessionUsage>, validKeys: Set<String>) {
        val cache = shared(UsageInsightsCacheKey)
        val current = cache.value
        val merged = LinkedHashMap(current)
        merged.putAll(entries)
        val prefix = "${server.persistenceID}|"
        for (key in current.keys) {
            if (key.startsWith(prefix) && key !in validKeys) merged.remove(key)
        }
        if (merged != current) cache.set(merged)
    }

    private fun startLoad(state: State, force: Boolean): Reduced<State, Action> {
        val client = dependency(OpenCodeClient)
        val server = state.server
        val now = dependency(DateClient).now()
        val cached = shared(UsageInsightsCacheKey).value
        return Reduced(
            state.copy(phase = Phase.Loading, progress = Progress(), errorMessage = null),
            Effect.run<Action> { send ->
                coroutineScope {
                    val pricingDeferred = async { loadModelsDevPricing(now.toEpochMilli()) }
                    try {
                        val sessions = loadAllSessions(client, server)
                        val prefix = "${server.persistenceID}|"
                        val cachedForServer = sessions.associate { session ->
                            val key = prefix + session.id
                            key to cached[key]?.takeIf { it.updatedAtMillis == session.updatedAt.toEpochMilli() }
                        }
                        val pending = if (force) sessions else sessions.filter { cachedForServer[prefix + it.id] == null }
                        var completed = sessions.size - pending.size
                        send(Action.LoadProgress(completed, sessions.size))
                        val fetched = LinkedHashMap<String, CachedSessionUsage>()
                        var failed = 0
                        for (chunk in pending.chunked(USAGE_CONCURRENCY)) {
                            val results = coroutineScope {
                                chunk.map { session ->
                                    async { session to fetchSessionUsage(client, server, session) }
                                }.awaitAll()
                            }
                            for ((session, usage) in results) {
                                if (usage == null) {
                                    failed += 1
                                } else {
                                    fetched[prefix + session.id] = usage
                                }
                                completed += 1
                                send(Action.LoadProgress(completed, sessions.size))
                            }
                        }
                        val entries = LinkedHashMap<String, CachedSessionUsage>()
                        for (session in sessions) {
                            val key = prefix + session.id
                            val entry = fetched[key] ?: cachedForServer[key]
                            if (entry != null) entries[key] = entry
                        }
                        val pricing = pricingDeferred.await()
                        val snapshot = aggregateUsage(sessions, entries, prefix, now, failed, pricing = pricing.catalog)
                        send(Action.LoadFinished(snapshot, fetched, entries.keys, pricing.fresh))
                    } catch (cancelled: CancellationException) {
                        pricingDeferred.cancel()
                        throw cancelled
                    } catch (error: OpenCodeClientError) {
                        pricingDeferred.cancel()
                        AppLog.network.notice { "Usage insights failed: ${error.logSummary}" }
                        send(Action.LoadFailed(error.message))
                    } catch (error: Exception) {
                        pricingDeferred.cancel()
                        AppLog.network.notice { "Usage insights failed: ${error.javaClass.simpleName}" }
                        send(Action.LoadFailed(null))
                    }
                }
            }.cancellable(CancelID.Load, cancelInFlight = true),
        )
    }
}

private suspend fun loadAllSessions(client: OpenCodeClient, server: OpenCodeServer): List<OpenCodeSession> {
    val seen = LinkedHashMap<String, OpenCodeSession>()
    var cursor: String? = null
    var pages = 0
    do {
        val request = if (cursor == null) OpenCodeSessionPageRequest.Search("") else OpenCodeSessionPageRequest.After(cursor)
        val page = client.sessionPage(server, request, USAGE_SESSION_PAGE_SIZE)
        for (session in page.sessions) seen.putIfAbsent(session.id, session)
        cursor = page.next
        pages += 1
    } while (cursor != null && pages < USAGE_MAX_SESSION_PAGES)
    try {
        for (session in client.archivedSessions(server, "", USAGE_ARCHIVED_LIMIT)) seen.putIfAbsent(session.id, session)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: OpenCodeClientError) {
        AppLog.network.notice { "Usage insights archived list failed: ${error.logSummary}" }
    }
    return seen.values.toList()
}

private suspend fun fetchSessionUsage(
    client: OpenCodeClient,
    server: OpenCodeServer,
    session: OpenCodeSession,
): CachedSessionUsage? {
    try {
        val body = client.exportSession(server, session.id)
        val parsed = parseExportedUsage(body, session)
        if (parsed != null) return parsed
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: OpenCodeClientError) {
        AppLog.network.notice { "Usage export failed: ${error.logSummary}" }
    }
    return try {
        fetchTranscriptUsage(client, server, session)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: OpenCodeClientError) {
        AppLog.network.notice { "Usage transcript failed: ${error.logSummary}" }
        null
    }
}

private suspend fun fetchTranscriptUsage(
    client: OpenCodeClient,
    server: OpenCodeServer,
    session: OpenCodeSession,
): CachedSessionUsage {
    val items = client.transcript(server, session.id, USAGE_TRANSCRIPT_LIMIT)
    var output = 0L
    for (item in items) {
        if (item is OpenCodeTranscriptItem.AssistantMarkdown) output += item.usage?.outputTokens?.toLong() ?: 0L
    }
    val byModel = HashMap<String, Long>()
    val byDay = HashMap<String, Long>()
    if (output > 0) {
        val key = modelKey(session.model?.providerID, session.model?.id)
        byModel[key] = output
        val day = session.updatedAt.atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay().toString()
        byDay[day] = output
    }
    val modelTokens = if (output > 0) {
        val key = modelKey(session.model?.providerID, session.model?.id)
        mapOf(key to ModelTokenUsage(output = output))
    } else {
        emptyMap()
    }
    return CachedSessionUsage(
        updatedAtMillis = session.updatedAt.toEpochMilli(),
        output = output,
        byModel = byModel,
        modelTokens = modelTokens,
        byDay = byDay,
        partial = true,
    )
}

/** Parses the `SessionTransfer` JSON export's assistant message token counts. */
internal fun parseExportedUsage(
    body: ByteArray,
    session: OpenCodeSession,
    zone: ZoneId = ZoneId.systemDefault(),
): CachedSessionUsage? {
    val root = runCatching { Json.parseToJsonElement(body.decodeToString()) }.getOrNull() as? JsonObject ?: return null
    val transfer = root["data"] as? JsonObject ?: return null
    val messages = transfer["messages"] as? JsonArray ?: return null
    val fallbackMillis = session.updatedAt.toEpochMilli()
    var input = 0L
    var output = 0L
    var reasoning = 0L
    var cacheRead = 0L
    var cacheWrite = 0L
    val byModel = HashMap<String, Long>()
    val modelTokens = HashMap<String, ModelTokenUsage>()
    val byDay = HashMap<String, Long>()
    for (element in messages) {
        val message = element as? JsonObject ?: continue
        if (message.stringValue("type") != "assistant") continue
        val tokens = message["tokens"] as? JsonObject ?: continue
        val messageInput = tokens.longValue("input")
        val messageOutput = tokens.longValue("output")
        val messageReasoning = tokens.longValue("reasoning")
        val cache = tokens["cache"] as? JsonObject
        val messageCacheRead = cache?.longValue("read") ?: 0L
        val messageCacheWrite = cache?.longValue("write") ?: 0L
        val total = messageInput + messageOutput + messageReasoning + messageCacheRead + messageCacheWrite
        if (total <= 0) continue
        input += messageInput
        output += messageOutput
        reasoning += messageReasoning
        cacheRead += messageCacheRead
        cacheWrite += messageCacheWrite
        val model = (message["model"] as? JsonObject)?.let(::modelRef) ?: session.model
        val key = modelKey(model?.providerID, model?.id)
        byModel[key] = (byModel[key] ?: 0L) + total
        val existing = modelTokens[key] ?: ModelTokenUsage()
        modelTokens[key] = ModelTokenUsage(
            input = existing.input + messageInput,
            output = existing.output + messageOutput,
            reasoning = existing.reasoning + messageReasoning,
            cacheRead = existing.cacheRead + messageCacheRead,
            cacheWrite = existing.cacheWrite + messageCacheWrite,
        )
        val created = (message["time"] as? JsonObject)?.longValueOrNull("created") ?: fallbackMillis
        val day = Instant.ofEpochMilli(created).atZone(zone).toLocalDate().toEpochDay().toString()
        byDay[day] = (byDay[day] ?: 0L) + total
    }
    return CachedSessionUsage(
        updatedAtMillis = fallbackMillis,
        input = input,
        output = output,
        reasoning = reasoning,
        cacheRead = cacheRead,
        cacheWrite = cacheWrite,
        byModel = byModel,
        modelTokens = modelTokens,
        byDay = byDay,
    )
}

internal fun aggregateUsage(
    sessions: List<OpenCodeSession>,
    entries: Map<String, CachedSessionUsage>,
    prefix: String,
    now: Instant,
    failedSessions: Int,
    zone: ZoneId = ZoneId.systemDefault(),
    pricing: ModelsDevCatalog? = null,
): UsageSnapshot {
    var input = 0L
    var output = 0L
    var reasoning = 0L
    var cacheRead = 0L
    var cacheWrite = 0L
    var totalCostActual = 0.0
    var totalCostEstimated = 0.0
    var estimatedSessions = 0
    var unpricedSessions = 0
    var partialSessions = 0
    val modelMap = HashMap<String, Long>()
    val modelSessions = HashMap<String, Int>()
    val dayMap = HashMap<Long, Long>()
    val summaries = ArrayList<SessionUsageSummary>(sessions.size)
    for (session in sessions) {
        val entry = entries[prefix + session.id] ?: CachedSessionUsage(updatedAtMillis = session.updatedAt.toEpochMilli())
        input += entry.input
        output += entry.output
        reasoning += entry.reasoning
        cacheRead += entry.cacheRead
        cacheWrite += entry.cacheWrite
        if (entry.partial) partialSessions += 1
        val actualCost = session.cost?.takeIf { it > 0.0 }
        val estimate = if (actualCost == null) estimateSessionCost(entry, session.model, pricing) else null
        val estimatedCost = estimate?.cost
        val costEstimated = actualCost == null && estimatedCost != null
        when {
            actualCost != null -> totalCostActual += actualCost
            estimatedCost != null -> {
                totalCostEstimated += estimatedCost
                estimatedSessions += 1
            }
            entry.total > 0 -> unpricedSessions += 1
        }
        for ((key, tokens) in entry.byModel) {
            if (tokens <= 0) continue
            modelMap[key] = (modelMap[key] ?: 0L) + tokens
            modelSessions[key] = (modelSessions[key] ?: 0) + 1
        }
        for ((dayKey, tokens) in entry.byDay) {
            val day = dayKey.toLongOrNull() ?: continue
            dayMap[day] = (dayMap[day] ?: 0L) + tokens
        }
        summaries += SessionUsageSummary(
            id = session.id,
            title = session.title,
            updatedAtMillis = session.updatedAt.toEpochMilli(),
            cost = actualCost,
            model = session.model,
            tokens = entry.total,
            input = entry.input,
            output = entry.output,
            reasoning = entry.reasoning,
            cacheRead = entry.cacheRead,
            cacheWrite = entry.cacheWrite,
            estimatedCost = estimatedCost,
            costEstimated = costEstimated,
        )
    }
    val models = modelMap.map { (key, tokens) ->
        val providerID = key.substringBefore('|').takeIf { it.isNotEmpty() }
        val modelID = key.substringAfter('|')
        val priced = pricing == null || pricing.resolve(providerID, modelID) != null
        ModelUsage(providerID, modelID, tokens, modelSessions[key] ?: 0, priced = priced)
    }.sortedWith(compareByDescending<ModelUsage> { it.tokens }.thenBy { it.modelID })
    val today = now.atZone(zone).toLocalDate().toEpochDay()
    val days = (today - (USAGE_DAYS - 1)..today).map { DayUsage(it, dayMap[it] ?: 0L) }
    summaries.sortByDescending { it.updatedAtMillis }
    return UsageSnapshot(
        input = input,
        output = output,
        reasoning = reasoning,
        cacheRead = cacheRead,
        cacheWrite = cacheWrite,
        totalCost = totalCostActual + totalCostEstimated,
        totalCostActual = totalCostActual,
        totalCostEstimated = totalCostEstimated,
        sessionCount = sessions.size,
        models = models,
        days = days,
        sessions = summaries,
        failedSessions = failedSessions,
        partialSessions = partialSessions,
        estimatedSessions = estimatedSessions,
        unpricedSessions = unpricedSessions,
        unknownModels = if (pricing == null) 0 else models.count { !it.priced },
        pricingAvailable = pricing != null,
    )
}

internal fun modelKey(providerID: String?, modelID: String?): String = "${providerID.orEmpty()}|${modelID.orEmpty()}"

private fun modelRef(obj: JsonObject): OpenCodeModelRef? {
    val id = obj.stringValue("id") ?: return null
    val providerID = obj.stringValue("providerID") ?: return null
    return OpenCodeModelRef(id = id, providerID = providerID, variant = obj.stringValue("variant"))
}

private fun JsonObject.stringValue(key: String): String? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content else null
}

private fun JsonObject.longValue(key: String): Long = longValueOrNull(key) ?: 0L

private fun JsonObject.longValueOrNull(key: String): Long? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return primitive.content.toLongOrNull() ?: primitive.content.toDoubleOrNull()?.toLong()
}
