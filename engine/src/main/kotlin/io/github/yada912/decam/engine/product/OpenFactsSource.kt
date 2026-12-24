package io.github.yada912.decam.engine.product

import io.github.yada912.decam.core.product.OpenFactsParser
import io.github.yada912.decam.core.product.ProductSource
import io.github.yada912.decam.core.product.SourceAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * One request covers food, beauty, pet food and everything else: with product_type=all the server
 * redirects to whichever sister site holds the code. That matters under a 15 per minute limit.
 *
 * [userAgent] is required by the service. It should name the app and a contact address, which is
 * the owner's choice to publish, so the default is generic.
 */
class OpenFactsSource(private val userAgent: String = "AndroidBarcodeLookup/0.1") : ProductSource {
    override suspend fun fetch(code: String): SourceAnswer = withContext(Dispatchers.IO) {
        require(code.all { it in '0'..'9' }) { "Only digits may reach the URL" }
        val url = URL("https://world.openfoodfacts.org/api/v3/product/$code.json?product_type=all&fields=$FIELDS")
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 4_000
            connection.readTimeout = 6_000
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept", "application/json")
            when (val status = connection.responseCode) {
                200 -> OpenFactsParser.parse(code, connection.inputStream.readCapped())
                // An unknown product is also a 404, but with a JSON body that says so.
                404 -> OpenFactsParser.parse(code, connection.errorStream?.readCapped().orEmpty())
                429, 503 -> SourceAnswer.Failed(connection.getHeaderField("Retry-After")?.toLongOrNull()?.times(1000) ?: 60_000)
                else -> SourceAnswer.Failed(if (status >= 500) 30_000 else null)
            }
        } catch (_: IOException) {
            SourceAnswer.Failed()
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readCapped(): String = use {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = it.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw IOException("Answer too large")
        }
        out.toString("UTF-8")
    }

    private companion object {
        const val FIELDS = "code,product_name,brands,categories_tags,image_front_small_url,product_type"
        const val MAX_BYTES = 256 * 1024
    }
}
