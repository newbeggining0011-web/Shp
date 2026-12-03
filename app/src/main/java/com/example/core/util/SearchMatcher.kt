package com.example.core.util

import kotlin.math.max
import kotlin.math.min

data class FuzzySearchResult<T>(
    val items: List<T>,
    val isFuzzyMatchUsed: Boolean
)

/**
 * Offline typo-tolerant & phonetic search engine tailored for shop customer names, products,
 * SKUs, and Indian phonetic spelling variations (e.g., "hira lal pal" / "heera lal paap" -> "Heera Lal Pal").
 */
object SearchMatcher {

    fun <T> search(
        items: List<T>,
        query: String,
        minScore: Double = 0.54,
        fieldsProvider: (T) -> List<String>
    ): FuzzySearchResult<T> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return FuzzySearchResult(items, isFuzzyMatchUsed = false)

        val scored = items.mapNotNull { item ->
            val fields = fieldsProvider(item).filter { it.isNotBlank() }
            if (fields.isEmpty()) return@mapNotNull null
            var bestScore = 0.0
            var exactHit = false
            for (field in fields) {
                val (s, isExact) = scoreField(trimmed, field)
                if (s > bestScore) {
                    bestScore = s
                    exactHit = isExact
                } else if (isExact) {
                    exactHit = true
                }
            }
            if (bestScore >= minScore) ScoredItem(item, bestScore, exactHit) else null
        }.sortedWith(
            compareByDescending<ScoredItem<T>> { it.isExact }
                .thenByDescending { it.score }
        )

        val anyNonExact = scored.any { !it.isExact } && scored.none { it.isExact }
        return FuzzySearchResult(
            items = scored.map { it.item },
            isFuzzyMatchUsed = anyNonExact
        )
    }

    fun scoreField(rawQuery: String, rawCandidate: String): Pair<Double, Boolean> {
        val qLower = rawQuery.trim().lowercase()
        val cLower = rawCandidate.trim().lowercase()
        if (qLower.isEmpty() || cLower.isEmpty()) return 0.0 to false

        // 1. Direct substring / exact match
        if (qLower == cLower) return 1.0 to true
        if (cLower.contains(qLower)) {
            val coverage = (qLower.length.toDouble() / cLower.length.toDouble()).coerceIn(0.0, 1.0)
            return (0.93 + coverage * 0.06) to true
        }

        // 2. Digit-only match (phone numbers, barcodes, SKUs with dashes)
        val qDigits = qLower.filter(Char::isDigit)
        val cDigits = cLower.filter(Char::isDigit)
        if (qDigits.length >= 3 && cDigits.contains(qDigits)) {
            return 0.95 to true
        }

        val qTokens = tokenize(qLower)
        val cTokens = tokenize(cLower)
        if (qTokens.isEmpty() || cTokens.isEmpty()) return 0.0 to false

        val pqFull = phoneticNormalize(qTokens.joinToString(""))
        val pcFull = phoneticNormalize(cTokens.joinToString(""))
        if (pqFull.isNotEmpty() && pcFull.contains(pqFull)) {
            val cov = (pqFull.length.toDouble() / max(1, pcFull.length)).coerceIn(0.0, 1.0)
            return (0.89 + cov * 0.05) to false
        }

        // 3. Token-wise best match across raw + phonetic + prefix + Damerau-Levenshtein
        var tokenScoreSum = 0.0
        var strongMatches = 0

        for (qt in qTokens) {
            val pqt = phoneticNormalize(qt)
            var bestTokenScore = 0.0

            for (ct in cTokens) {
                val pct = phoneticNormalize(ct)
                val s = when {
                    qt == ct -> 1.0
                    pqt.isNotEmpty() && pqt == pct -> 0.94
                    ct.startsWith(qt) -> 0.88 + 0.08 * (qt.length.toDouble() / ct.length)
                    pqt.isNotEmpty() && pct.startsWith(pqt) -> 0.84 + 0.08 * (pqt.length.toDouble() / max(1, pct.length))
                    else -> {
                        val rawSim = damerauSimilarity(qt, ct)
                        val phonSim = if (pqt.isNotEmpty() && pct.isNotEmpty()) damerauSimilarity(pqt, pct) * 0.96 else 0.0
                        var combined = max(rawSim, phonSim)
                        // Small bonus when first letter matches (common typing mistake at end like "paap" vs "pal")
                        if (qt.firstOrNull() == ct.firstOrNull() && qt.length >= 3 && combined >= 0.55) {
                            combined = (combined + 0.06).coerceAtMost(0.92)
                        }
                        combined
                    }
                }
                if (s > bestTokenScore) bestTokenScore = s
            }
            if (bestTokenScore >= 0.60) strongMatches++
            tokenScoreSum += bestTokenScore
        }

        val avgTokenScore = tokenScoreSum / qTokens.size
        // Whole-string phonetic edit similarity (catches missing spaces like "hiralalpal")
        val wholePhoneticSim = if (pqFull.length >= 3 && pcFull.length >= 3) {
            damerauSimilarity(pqFull, pcFull) * 0.92
        } else 0.0

        // Initials check (e.g., "hlp" -> "Heera Lal Pal")
        val initials = cTokens.mapNotNull { it.firstOrNull() }.joinToString("")
        val initialsScore = if (qTokens.size == 1 && qLower.length in 2..5 && initials.startsWith(qLower)) {
            0.70
        } else 0.0

        var finalScore = max(avgTokenScore, max(wholePhoneticSim, initialsScore))

        // Boost slightly when multiple query tokens match strongly (e.g., "heera lal paap" matching 2 exact + 1 near)
        if (qTokens.size >= 2 && strongMatches == qTokens.size) {
            finalScore = (finalScore + 0.04).coerceAtMost(0.95)
        }
        // Guard against tiny single-letter noise matching long unrelated tokens too loosely
        if (qTokens.size == 1 && qLower.length <= 2 && finalScore < 0.75) {
            finalScore *= 0.6
        }

        return finalScore to false
    }

    internal fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }

    internal fun phoneticNormalize(word: String): String {
        if (word.isBlank()) return ""
        var s = word.lowercase().replace(Regex("[^a-z0-9]"), "")
        if (s.isEmpty()) return ""

        // Indian & common English phonetic equivalents
        s = s
            .replace("chh", "ch")
            .replace("sh", "s")
            .replace("ph", "f")
            .replace("bh", "b")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("th", "t")
            .replace("dh", "d")
            .replace("jh", "j")
            .replace("ee", "i")
            .replace("ea", "i")
            .replace("ie", "i")
            .replace("oo", "u")
            .replace("ou", "u")
            .replace("aa", "a")
            .replace("ai", "e")
            .replace("ei", "e")
            .replace("au", "o")
            .replace("ow", "o")
            .replace("w", "v")
            .replace("z", "j")
            .replace("q", "k")
            .replace("x", "ks")
            .replace(Regex("c(?=[eiy])"), "s")
            .replace("c", "k")

        // Collapse repeated consecutive characters ("paap" -> "pap", "ball" -> "bal")
        val collapsed = StringBuilder(s.length)
        var prev: Char? = null
        for (ch in s) {
            if (ch != prev) {
                collapsed.append(ch)
                prev = ch
            }
        }
        var result = collapsed.toString()
        if (result.length > 2 && result.endsWith("y")) {
            result = result.dropLast(1) + "i"
        }
        return result
    }

    internal fun damerauSimilarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val dist = damerauLevenshteinDistance(a, b)
        val maxLen = max(a.length, b.length)
        return (1.0 - dist.toDouble() / maxLen.toDouble()).coerceIn(0.0, 1.0)
    }

    internal fun damerauLevenshteinDistance(a: String, b: String): Int {
        val n = a.length
        val m = b.length
        if (n == 0) return m
        if (m == 0) return n

        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) dp[i][0] = i
        for (j in 0..m) dp[0][j] = j

        for (i in 1..n) {
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = min(best, dp[i - 2][j - 2] + cost)
                }
                dp[i][j] = best
            }
        }
        return dp[n][m]
    }

    private data class ScoredItem<T>(
        val item: T,
        val score: Double,
        val isExact: Boolean
    )
}
