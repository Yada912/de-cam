package io.github.yada912.decam.core.product

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

@Serializable
data class Product(
    val code: String,
    val name: String?,
    val brand: String?,
    val category: String?,
    val imageUrl: String?,
    val source: String,
)

sealed interface LookupResult {
    data class Found(val product: Product, val fromCache: Boolean) : LookupResult

    /** The databases answered and do not know this code. */
    data object Unknown : LookupResult

    /** Nobody could be asked, so this must not be shown as "not found". */
    data class Unavailable(val retryAfterMs: Long?) : LookupResult
}

sealed interface SourceAnswer {
    data class Hit(val product: Product) : SourceAnswer
    data object Miss : SourceAnswer
    data class Failed(val retryAfterMs: Long? = null) : SourceAnswer
}

fun interface ProductSource {
    suspend fun fetch(code: String): SourceAnswer
}

/** [product] is null when the databases were asked and had nothing. */
data class CachedProduct(val code: String, val product: Product?, val savedAtMs: Long)

interface ProductCache {
    suspend fun get(code: String): CachedProduct?
    suspend fun put(entry: CachedProduct)
}

/** Open Food Facts bans addresses that pass 15 product reads a minute, so the app stays below it. */
class RateLimiter(private val permits: Int, private val windowMs: Long, private val now: () -> Long) {
    private val used = ArrayDeque<Long>()

    /** Returns 0 when the call may go ahead, otherwise how long to wait. */
    @Synchronized
    fun tryAcquire(): Long {
        val t = now()
        while (used.isNotEmpty() && t - used.first() >= windowMs) used.removeFirst()
        if (used.size < permits) {
            used.addLast(t)
            return 0
        }
        return windowMs - (t - used.first())
    }
}

/**
 * Cache first, then the network, never both at once for one code.
 *
 * Found products are kept for good, and still shown when stale and offline. Misses are remembered
 * for a day, so an unknown product does not cost a request each time it passes the lens.
 */
class ProductRepository(
    private val cache: ProductCache,
    private val sources: List<ProductSource>,
    private val scope: CoroutineScope,
    private val limiter: RateLimiter,
    private val now: () -> Long,
    private val missTtlMs: Long = 24L * 3600 * 1000,
    private val refreshAfterMs: Long = 90L * 24 * 3600 * 1000,
) {
    private val inFlight = HashMap<String, CompletableDeferred<LookupResult>>()
    private val mutex = Mutex()

    suspend fun lookup(code: String): LookupResult {
        val cached = cache.get(code)
        val age = cached?.let { now() - it.savedAtMs }
        if (cached != null && age != null) {
            val product = cached.product
            if (product != null && age < refreshAfterMs) return LookupResult.Found(product, fromCache = true)
            if (product == null && age < missTtlMs) return LookupResult.Unknown
        }
        val fresh = shared(code)
        val stale = cached?.product
        return if (fresh !is LookupResult.Found && stale != null) LookupResult.Found(stale, fromCache = true) else fresh
    }

    private suspend fun shared(code: String): LookupResult {
        var mine = false
        val deferred = mutex.withLock {
            inFlight.getOrPut(code) {
                mine = true
                CompletableDeferred()
            }
        }
        if (mine) {
            // Runs in the repository's scope: closing the result card must not waste the request.
            scope.async {
                val result = runCatching { fetch(code) }.getOrElse { LookupResult.Unavailable(null) }
                mutex.withLock { inFlight.remove(code) }
                deferred.complete(result)
            }
        }
        return deferred.await()
    }

    private suspend fun fetch(code: String): LookupResult {
        var failure: LookupResult.Unavailable? = null
        for (source in sources) {
            val wait = limiter.tryAcquire()
            if (wait > 0) return LookupResult.Unavailable(wait)
            when (val answer = source.fetch(code)) {
                is SourceAnswer.Hit -> {
                    cache.put(CachedProduct(code, answer.product, now()))
                    return LookupResult.Found(answer.product, fromCache = false)
                }
                SourceAnswer.Miss -> Unit
                is SourceAnswer.Failed -> failure = LookupResult.Unavailable(answer.retryAfterMs)
            }
        }
        // Only a clean "no" from every source counts as a miss worth remembering.
        failure?.let { return it }
        cache.put(CachedProduct(code, null, now()))
        return LookupResult.Unknown
    }
}

object OpenFactsParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** Reads a v3 product answer from any of the Open Food/Beauty/Products Facts sites. */
    fun parse(code: String, body: String): SourceAnswer {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return SourceAnswer.Failed()
        val product = root["product"] as? JsonObject
        if (product == null || product.isEmpty()) {
            val result = (root["result"] as? JsonObject)?.text("id")
            return if (result == "product_not_found") SourceAnswer.Miss else SourceAnswer.Failed()
        }
        val name = product.text("product_name")
        val brand = product.text("brands")?.substringBefore(',')?.trim()
        // Volunteers create entries by scanning, so some hold a barcode and nothing else.
        if (name == null && brand == null) return SourceAnswer.Miss
        val category = (product["categories_tags"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.lastOrNull { it.startsWith("en:") }
            ?.removePrefix("en:")?.replace('-', ' ')?.replaceFirstChar { it.uppercase() }
        val image = product.text("image_front_small_url")?.takeIf { it.startsWith("https://") }
        val type = product.text("product_type") ?: "food"
        return SourceAnswer.Hit(Product(code, name, brand, category, image, "Open ${type.replaceFirstChar { it.uppercase() }} Facts"))
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}
