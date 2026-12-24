package io.github.yada912.decam.core

import io.github.yada912.decam.core.product.CachedProduct
import io.github.yada912.decam.core.product.LookupResult
import io.github.yada912.decam.core.product.OpenFactsParser
import io.github.yada912.decam.core.product.Product
import io.github.yada912.decam.core.product.ProductCache
import io.github.yada912.decam.core.product.ProductRepository
import io.github.yada912.decam.core.product.ProductSource
import io.github.yada912.decam.core.product.RateLimiter
import io.github.yada912.decam.core.product.SourceAnswer
import io.github.yada912.decam.core.scan.Detection
import io.github.yada912.decam.core.scan.DetectionKind
import io.github.yada912.decam.core.scan.Gtin
import io.github.yada912.decam.core.scan.GtinResult
import io.github.yada912.decam.core.scan.ScanStabilizer
import io.github.yada912.decam.core.scan.VisionThrottle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanAndProductTest {
    @Test
    fun `codes are normalised the way the databases store them`() {
        assertEquals(GtinResult.Product("8886008101053"), Gtin.classify("8886008101053"))
        assertEquals(GtinResult.Product("0089686010947"), Gtin.classify("089686010947"))
        assertEquals(GtinResult.Product("0042100005264"), Gtin.classify("04252614", upcE = true))
        assertTrue(Gtin.classify("8886008101054") is GtinResult.Invalid)
        assertTrue(Gtin.classify("9780306406157") is GtinResult.Publication)
        assertTrue(Gtin.classify("2012345000003".dropLast(1) + Gtin.checkDigit("201234500000")) is GtinResult.StoreInternal)
        val case = "1" + "888600810105"
        assertEquals(GtinResult.Product("8886008101053"), Gtin.classify(case + Gtin.checkDigit(case)))
        assertTrue(Gtin.classify("https://x") is GtinResult.Invalid)
    }

    @Test
    fun `the pill needs agreement to appear and time to vanish`() {
        val s = ScanStabilizer()
        val qr = Detection(DetectionKind.QR, "hello")
        assertTrue(s.update(listOf(qr), 0).isEmpty())
        assertEquals(1, s.update(listOf(qr), 100).size)
        assertEquals("one missed frame does not flicker", 1, s.update(emptyList(), 200).size)
        assertTrue(s.update(emptyList(), 2000).isEmpty())
        val text = { v: String -> listOf(Detection(DetectionKind.TEXT, v)) }
        s.update(text("Hello, World"), 3000)
        assertEquals("hello world.", s.update(text("hello world."), 5000).single().value)
        assertEquals("text outlives a slow reader", 1, s.update(emptyList(), 9000).size)
    }

    @Test
    fun `throttle holds the rate, backs off when slow and stops when hot`() {
        val t = VisionThrottle(maxFps = 12.0)
        fun run(cost: Long): Int {
            var n = 0
            for (i in 0 until 300) if (t.tryStart(1_000_000_000_000 + n0 + i * 33_333_333L)) {
                n++
                t.finish(cost)
            }
            n0 += 300 * 33_333_333L
            return n
        }
        assertTrue(run(5_000_000) in 95..125)
        assertTrue("200 ms per scan at half duty is 2.5 a second", run(200_000_000) in 22..45)
        val cold = VisionThrottle()
        assertTrue(cold.tryStart(0))
        cold.finish(4_000_000_000)
        assertTrue("a slow model load is not held against it", cold.tryStart(1_000_000_000))
        t.thermalFactor = 0.0
        assertEquals(0, run(1))
        t.thermalFactor = 1.0
        assertTrue(t.tryStart(Long.MAX_VALUE / 2))
        assertFalse("never two at once", t.tryStart(Long.MAX_VALUE - 1))
    }

    private var n0 = 0L

    private class MemoryCache : ProductCache {
        val map = HashMap<String, CachedProduct>()
        override suspend fun get(code: String) = map[code]
        override suspend fun put(entry: CachedProduct) {
            map[entry.code] = entry
        }
    }

    private val tea = Product("1", "Tea", null, null, null, "test")

    @Test
    fun `simultaneous lookups share one request and then hit the cache`() = runTest {
        var calls = 0
        val gate = CompletableDeferred<Unit>()
        val source = ProductSource { calls++; gate.await(); SourceAnswer.Hit(tea) }
        val repo = ProductRepository(MemoryCache(), listOf(source), this, RateLimiter(10, 60_000) { 0 }, { 0 })
        val all = List(5) { async { repo.lookup("1") } }
        testScheduler.runCurrent()
        gate.complete(Unit)
        assertTrue(all.awaitAll().all { it == LookupResult.Found(tea, false) })
        assertEquals(1, calls)
        assertEquals(LookupResult.Found(tea, true), repo.lookup("1"))
        assertEquals(1, calls)
    }

    @Test
    fun `offline is not the same as unknown`() = runTest {
        var time = 0L
        var answer: SourceAnswer = SourceAnswer.Failed()
        var calls = 0
        val cache = MemoryCache()
        val repo = ProductRepository(cache, listOf(ProductSource { calls++; answer }), this, RateLimiter(100, 60_000) { time }, { time })
        assertEquals(LookupResult.Unavailable(null), repo.lookup("1"))
        assertTrue("a failure is never cached as a miss", cache.map.isEmpty())
        answer = SourceAnswer.Miss
        assertEquals(LookupResult.Unknown, repo.lookup("1"))
        repo.lookup("1")
        assertEquals(2, calls)
        time = 25L * 3600 * 1000
        answer = SourceAnswer.Hit(tea)
        assertEquals("a miss is retried after a day", LookupResult.Found(tea, false), repo.lookup("1"))
        time += 200L * 24 * 3600 * 1000
        answer = SourceAnswer.Failed()
        assertEquals("stale beats nothing", LookupResult.Found(tea, true), repo.lookup("1"))
    }

    @Test
    fun `rate limit is respected`() = runTest {
        var time = 0L
        val limiter = RateLimiter(2, 60_000) { time }
        val repo = ProductRepository(MemoryCache(), listOf(ProductSource { SourceAnswer.Miss }), this, limiter, { time })
        repo.lookup("1")
        repo.lookup("2")
        assertEquals(LookupResult.Unavailable(60_000), repo.lookup("3"))
        time = 60_000
        assertEquals(LookupResult.Unknown, repo.lookup("3"))
    }

    @Test
    fun `reads real Open Food Facts answers`() {
        // Copied from the live v3 API on 2026-12-25.
        val hit = """{"code":"8886008101053","errors":[],"product":{"brands":"Danone","categories_tags":["en:beverages-and-beverages-preparations","en:beverages","en:waters","en:spring-waters","en:mineral-waters","en:natural-mineral-waters"],"code":"8886008101053","image_front_small_url":"https://images.openfoodfacts.org/images/products/888/600/810/1053/front_en.25.200.jpg","product_name":"Aqua Botol 600 ml","product_type":"food"},"result":{"id":"product_found","lc_name":"Product found","name":"Product found"},"status":"success","warnings":[]}"""
        val product = (OpenFactsParser.parse("8886008101053", hit) as SourceAnswer.Hit).product
        assertEquals("Aqua Botol 600 ml", product.name)
        assertEquals("Danone", product.brand)
        assertEquals("Natural mineral waters", product.category)
        assertEquals("Open Food Facts", product.source)
        val miss = """{"code":"8999999999990","errors":[],"result":{"id":"product_not_found"},"status":"failure","warnings":[]}"""
        assertEquals(SourceAnswer.Miss, OpenFactsParser.parse("8999999999990", miss))
        assertTrue(OpenFactsParser.parse("1", "<html>busy</html>") is SourceAnswer.Failed)
        assertEquals(SourceAnswer.Miss, OpenFactsParser.parse("1", """{"product":{"code":"1"},"status":"success"}"""))
    }
}
