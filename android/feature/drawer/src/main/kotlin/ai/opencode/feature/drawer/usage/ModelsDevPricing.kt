package ai.opencode.feature.drawer.usage

import ai.opencode.core.dependencies.DependencyKey
import ai.opencode.core.dependencies.dependency
import ai.opencode.core.log.AppLog
import ai.opencode.core.sharing.FileDirectory
import ai.opencode.core.sharing.SharedKey
import ai.opencode.core.sharing.shared
import ai.opencode.server.model.OpenCodeModelRef
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

internal const val MODELS_DEV_URL = "https://models.dev/api.json"
internal const val MODELS_DEV_TTL_MILLIS = 24L * 60 * 60 * 1000
internal const val MODELS_DEV_FETCH_TIMEOUT_MILLIS = 10_000L

/** One model's price in USD per 1M tokens, as models.dev publishes it. */
@Serializable
data class ModelPricing(
    val input: Double = 0.0,
    val output: Double = 0.0,
    val cacheRead: Double = 0.0,
    val cacheWrite: Double = 0.0,
)

/** The cached models.dev price catalog: providerID → modelID → price. */
@Serializable
data class ModelsDevCatalog(
    val fetchedAtMillis: Long = 0L,
    val providers: Map<String, Map<String, ModelPricing>> = emptyMap(),
) {
    fun isFresh(nowMillis: Long, ttlMillis: Long = MODELS_DEV_TTL_MILLIS): Boolean =
        fetchedAtMillis > 0L && nowMillis - fetchedAtMillis in 0L until ttlMillis

    /**
     * Finds a model's price by provider and model ID, tolerating provider aliases/canonical
     * providers, provider-qualified model IDs and a date suffix on the model ID.
     */
    fun resolve(providerID: String?, modelID: String?): ModelPricing? {
        val id = modelID?.trim().orEmpty()
        if (id.isEmpty()) return null
        val candidates = modelCandidates(id)
        val provider = providerID?.trim().orEmpty()
        if (provider.isNotEmpty()) {
            providers[provider]?.let { models -> findModel(models, candidates)?.let { return it } }
            val normalized = normalizeProvider(provider)
            if (normalized.isNotEmpty()) {
                val matched = providers.entries
                    .filter { (pid, _) ->
                        val other = normalizeProvider(pid)
                        other.isNotEmpty() && (other == normalized || other.contains(normalized) || normalized.contains(other))
                    }
                    .sortedWith(compareBy({ normalizeProvider(it.key) != normalized }, { it.key }))
                for ((_, models) in matched) findModel(models, candidates)?.let { return it }
            }
        }
        for ((_, models) in providers.toSortedMap()) {
            findModel(models, candidates)?.let { return it }
        }
        return null
    }
}

internal val ModelsDevPricingCacheKey = SharedKey.fileStorage<ModelsDevCatalog?>(
    FileDirectory.Caches,
    "models-dev-pricing.json",
    null,
)

/** Fetches models.dev's catalog; live does the network read on IO, tests stay inert. */
class ModelsDevPricingClient(val fetch: suspend () -> String?) {
    companion object Key : DependencyKey<ModelsDevPricingClient> {
        override val liveValue: ModelsDevPricingClient = ModelsDevPricingClient {
            withContext(Dispatchers.IO) { fetchModelsDevJson() }
        }
        override val testValue: ModelsDevPricingClient = ModelsDevPricingClient { null }
    }
}

/** The catalog to use for an aggregation and, when freshly fetched, the value to cache. */
internal data class PricingLoad(val catalog: ModelsDevCatalog?, val fresh: ModelsDevCatalog? = null)

internal suspend fun loadModelsDevPricing(
    nowMillis: Long,
    forceRefresh: Boolean = false,
): PricingLoad {
    val cache = shared(ModelsDevPricingCacheKey)
    val cached = cache.value
    if (!forceRefresh && cached != null && cached.isFresh(nowMillis)) return PricingLoad(cached)
    val raw = try {
        withTimeoutOrNull(MODELS_DEV_FETCH_TIMEOUT_MILLIS) { dependency(ModelsDevPricingClient).fetch() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        AppLog.network.notice { "models.dev pricing unavailable ${error.javaClass.simpleName}" }
        null
    }
    if (raw != null) {
        val parsed = withContext(Dispatchers.Default) {
            runCatching { parseModelsDevCatalog(raw, nowMillis) }.getOrNull()
        }
        if (parsed != null) return PricingLoad(parsed, fresh = parsed)
        AppLog.network.notice("models.dev pricing parse failed")
    }
    return PricingLoad(cached)
}

internal fun fetchModelsDevJson(): String? {
    val connection = (URL(MODELS_DEV_URL).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "opencode-android")
    }
    return try {
        val code = connection.responseCode
        if (code !in 200..299) {
            AppLog.network.notice("models.dev pricing fetch failed status=$code")
            null
        } else {
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    } catch (error: IOException) {
        AppLog.network.notice { "models.dev pricing fetch failed ${error.javaClass.simpleName}" }
        null
    } finally {
        connection.disconnect()
    }
}

/** Parses models.dev's `api.json`: providerID → `{ models: { modelID: { cost: … } } }`. */
internal fun parseModelsDevCatalog(json: String, fetchedAtMillis: Long): ModelsDevCatalog? {
    val root = runCatching { Json.parseToJsonElement(json) }.getOrNull() as? JsonObject ?: return null
    val providerObjects = providerMap(root) ?: return null
    val providers = LinkedHashMap<String, Map<String, ModelPricing>>()
    for ((providerID, element) in providerObjects) {
        val provider = element as? JsonObject ?: continue
        val modelsObject = provider["models"] as? JsonObject ?: continue
        val models = LinkedHashMap<String, ModelPricing>()
        for ((modelID, modelElement) in modelsObject) {
            val model = modelElement as? JsonObject ?: continue
            val cost = model["cost"] as? JsonObject ?: continue
            models[modelID] = parsePricing(cost)
        }
        if (models.isNotEmpty()) providers[providerID] = models
    }
    return if (providers.isEmpty()) null else ModelsDevCatalog(fetchedAtMillis = fetchedAtMillis, providers = providers)
}

private fun providerMap(root: JsonObject): JsonObject? {
    if (looksLikeProviders(root)) return root
    for (key in listOf("providers", "data")) {
        val nested = root[key] as? JsonObject ?: continue
        if (looksLikeProviders(nested)) return nested
    }
    val data = root["data"] as? JsonObject
    val nestedProviders = data?.get("providers") as? JsonObject
    if (nestedProviders != null && looksLikeProviders(nestedProviders)) return nestedProviders
    return null
}

private fun looksLikeProviders(obj: JsonObject): Boolean =
    obj.values.any { value -> (value as? JsonObject)?.get("models") is JsonObject }

private fun parsePricing(cost: JsonObject): ModelPricing {
    val input = cost.double("input") ?: cost.double("prompt") ?: 0.0
    val output = cost.double("output") ?: cost.double("completion") ?: 0.0
    val cacheRead = cost.double("cache_read") ?: cost.double("cacheRead") ?: 0.0
    val cacheWrite = cost.double("cache_write") ?: cost.double("cacheWrite") ?: 0.0
    return ModelPricing(input = input, output = output, cacheRead = cacheRead, cacheWrite = cacheWrite)
}

private fun JsonObject.double(key: String): Double? {
    val primitive = this[key] as? JsonPrimitive ?: return null
    return primitive.doubleOrNull ?: primitive.content.toDoubleOrNull()
}

private fun modelCandidates(id: String): List<String> = listOf(
    id,
    id.substringAfterLast('/'),
    id.substringAfterLast(':'),
    id.substringAfterLast('@'),
).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun findModel(models: Map<String, ModelPricing>, candidates: List<String>): ModelPricing? {
    for (candidate in candidates) models[candidate]?.let { return it }
    for ((key, pricing) in models) {
        if (modelMatches(key, candidates)) return pricing
    }
    return null
}

private fun modelMatches(key: String, candidates: List<String>): Boolean {
    val normalizedKey = key.lowercase()
    for (candidate in candidates) {
        val normalized = candidate.lowercase()
        if (normalizedKey == normalized || normalizedKey.endsWith("/$normalized") || normalized.endsWith("/$normalizedKey")) return true
        if (normalizedKey.startsWith("$normalized-")) {
            val suffix = normalizedKey.removePrefix("$normalized-")
            if (suffix.isNotEmpty() && suffix.all { it.isDigit() }) return true
        }
        if (normalized.startsWith("$normalizedKey-")) {
            val suffix = normalized.removePrefix("$normalizedKey-")
            if (suffix.isNotEmpty() && suffix.all { it.isDigit() }) return true
        }
    }
    return false
}

private fun normalizeProvider(id: String): String = id.lowercase().filter { it.isLetterOrDigit() }

/** One session's estimated cost and the models that had no catalog price. */
internal data class CostEstimate(val cost: Double?, val unknownModels: Set<String>)

internal fun estimateSessionCost(
    entry: CachedSessionUsage,
    sessionModel: OpenCodeModelRef?,
    pricing: ModelsDevCatalog?,
): CostEstimate {
    if (entry.total <= 0) return CostEstimate(null, emptySet())
    if (pricing == null) {
        val keys = when {
            entry.modelTokens.isNotEmpty() -> entry.modelTokens.keys
            entry.byModel.isNotEmpty() -> entry.byModel.keys
            else -> setOf(modelKey(sessionModel?.providerID, sessionModel?.id))
        }
        return CostEstimate(null, keys.toSet())
    }
    val unknown = LinkedHashSet<String>()
    var total = 0.0
    var pricedAny = false
    if (entry.modelTokens.isNotEmpty()) {
        for ((key, tokens) in entry.modelTokens) {
            if (tokens.total <= 0) continue
            val providerID = key.substringBefore('|').takeIf { it.isNotEmpty() }
            val modelID = key.substringAfter('|')
            val price = pricing.resolve(providerID, modelID)
            if (price == null) {
                unknown += key
            } else {
                pricedAny = true
                total += costFor(tokens, price)
            }
        }
    } else {
        val price = pricing.resolve(sessionModel?.providerID, sessionModel?.id)
        if (price == null) {
            val keys = entry.byModel.keys.ifEmpty { setOf(modelKey(sessionModel?.providerID, sessionModel?.id)) }
            unknown += keys
        } else {
            pricedAny = true
            total += costFor(
                ModelTokenUsage(
                    input = entry.input,
                    output = entry.output,
                    reasoning = entry.reasoning,
                    cacheRead = entry.cacheRead,
                    cacheWrite = entry.cacheWrite,
                ),
                price,
            )
        }
    }
    return CostEstimate(if (pricedAny) total else null, unknown)
}

internal fun costFor(tokens: ModelTokenUsage, price: ModelPricing): Double =
    (tokens.input * price.input +
        tokens.output * price.output +
        tokens.reasoning * price.output +
        tokens.cacheRead * price.cacheRead +
        tokens.cacheWrite * price.cacheWrite) / 1_000_000.0
