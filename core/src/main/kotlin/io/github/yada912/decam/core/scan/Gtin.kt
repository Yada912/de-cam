package io.github.yada912.decam.core.scan

/** What a printed number means for a product lookup. */
sealed interface GtinResult {
    /** [code] is 13 digits, or 8 for a short EAN, which is how the open databases store them. */
    data class Product(val code: String) : GtinResult

    /** Numbers a shop prints for itself, for example on weighed meat. No public database has them. */
    data class StoreInternal(val code: String) : GtinResult

    /** Books and magazines. Valid, but the product databases do not cover them. */
    data class Publication(val code: String) : GtinResult

    data class Invalid(val reason: String) : GtinResult
}

object Gtin {
    fun checkDigit(body: String): Int {
        var sum = 0
        for (i in body.indices) {
            val digit = body[body.length - 1 - i] - '0'
            sum += if (i % 2 == 0) digit * 3 else digit
        }
        return (10 - sum % 10) % 10
    }

    fun isValid(code: String): Boolean =
        code.length in setOf(8, 12, 13, 14) && code.all { it in '0'..'9' } && checkDigit(code.dropLast(1)) == code.last() - '0'

    /** [upcE] says the scanner read a UPC-E, which has 8 digits like an EAN-8 but means something else. */
    fun classify(raw: String, upcE: Boolean = false): GtinResult {
        val digits = raw.trim()
        if (digits.isEmpty() || digits.any { it !in '0'..'9' }) return GtinResult.Invalid("Not a number")
        val expanded = if (upcE) expandUpcE(digits) ?: return GtinResult.Invalid("Bad UPC-E") else digits
        if (!isValid(expanded)) return GtinResult.Invalid("Check digit does not match")
        if (expanded.length == 8) {
            return if (expanded[0] == '0' || expanded[0] == '2') GtinResult.StoreInternal(expanded) else GtinResult.Product(expanded)
        }
        val gtin13 = when (expanded.length) {
            12 -> "0$expanded"
            13 -> expanded
            // A case of products: drop the packaging digit and work out the unit's own check digit.
            else -> expanded.substring(1, 13).let { it + checkDigit(it) }
        }
        val prefix = gtin13.take(3).toInt()
        return when (prefix) {
            in 20..29, in 40..59, in 200..299 -> GtinResult.StoreInternal(gtin13)
            in 977..979 -> GtinResult.Publication(gtin13)
            else -> GtinResult.Product(gtin13)
        }
    }

    fun expandUpcE(code: String): String? {
        val full = when (code.length) {
            6 -> "0$code"
            7, 8 -> code
            else -> return null
        }
        if (full[0] != '0' && full[0] != '1') return null
        val d = full.substring(1, 7)
        val body = full[0] + when (d[5]) {
            '0', '1', '2' -> d.substring(0, 2) + d[5] + "0000" + d.substring(2, 5)
            '3' -> d.substring(0, 3) + "00000" + d.substring(3, 5)
            '4' -> d.substring(0, 4) + "00000" + d[4]
            else -> d.substring(0, 5) + "0000" + d[5]
        }
        val upcA = body + checkDigit(body)
        if (code.length == 8 && code.last() != upcA.last()) return null
        return upcA
    }
}
