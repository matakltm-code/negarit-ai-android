package com.example.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min

data class MatchedContact(
    val displayName: String,
    val phoneNumber: String,
    val score: Float
)

/**
 * Pure-Kotlin fuzzy contact matcher supporting:
 * - Ge'ez homophone folding (ሐ/ኀ -> ሀ, ሠ -> ሰ, ዐ -> አ, ፀ -> ጸ)
 * - Common Amharic <-> Latin phonetic aliases
 * - Levenshtein similarity scoring and token substring ranking
 */
object ContactFuzzyMatcher {
    private val phoneticAliases: Map<String, List<String>> = mapOf(
        "አበበ" to listOf("abebe"),
        "abebe" to listOf("አበበ"),
        "ኤልሳ" to listOf("elsa", "elza"),
        "elsa" to listOf("ኤልሳ"),
        "ዳዊት" to listOf("dawit", "david"),
        "dawit" to listOf("ዳዊት"),
        "እናት" to listOf("mom", "mother", "mama", "enat"),
        "mom" to listOf("እናት", "mother", "mama"),
        "አባት" to listOf("dad", "father", "abat"),
        "ሰላም" to listOf("selam"),
        "selam" to listOf("ሰላም"),
        "ብርሃኑ" to listOf("birhanu", "berhanu"),
        "ታደሰ" to listOf("tadesse", "tadese"),
        "ሳራ" to listOf("sara", "sarah"),
        "ዮሐንስ" to listOf("yohannes", "john")
    )

    fun extractTargetQuery(transcript: String): String? {
        val cleaned = DeterministicPlanner.normalize(transcript)
            .substringBefore("፡")
            .substringBefore(":")
            .trim()
        if (cleaned.isEmpty()) return null

        val folded = DeterministicPlanner.foldGeezHomophones(cleaned).lowercase()

        // Amharic pattern: "ለ<name> ደውል" / "መልዕክት ለ<name> ላክ"
        val amMatch = Regex("""(?:^|\s)ለ([^\s]+)""").find(folded)
        if (amMatch != null) {
            return amMatch.groupValues[1].trim()
        }

        // English pattern: "call <name>" / "dial <name>" / "text <name>" / "sms <name>"
        val enMatch = Regex("""(?:call|dial|text|sms|message)\s+(?:to\s+)?([a-zA-Z\u1200-\u137F]+)""").find(folded)
        if (enMatch != null) {
            return enMatch.groupValues[1].trim()
        }
        return null
    }

    fun rankMatches(
        query: String,
        candidates: List<Pair<String, String>>,
        minScore: Float = 0.55f,
        maxResults: Int = 5
    ): List<MatchedContact> {
        val cleanQuery = DeterministicPlanner.foldGeezHomophones(query).trim().lowercase()
        if (cleanQuery.isEmpty() || candidates.isEmpty()) return emptyList()

        val expandedQueries = buildSet {
            add(cleanQuery)
            phoneticAliases[cleanQuery]?.forEach { alias ->
                add(DeterministicPlanner.foldGeezHomophones(alias).lowercase())
            }
            phoneticAliases.entries.firstOrNull { (k, _) ->
                DeterministicPlanner.foldGeezHomophones(k).lowercase() == cleanQuery
            }?.value?.forEach { alias ->
                add(DeterministicPlanner.foldGeezHomophones(alias).lowercase())
            }
        }

        return candidates
            .distinctBy { (name, num) -> "${name.lowercase()}|${num.filter { it.isDigit() || it == '+' }}" }
            .mapNotNull { (name, rawPhone) ->
                val sanitized = ActionExecutor.sanitizeDialNumber(rawPhone) ?: return@mapNotNull null
                val foldedName = DeterministicPlanner.foldGeezHomophones(name).trim().lowercase()
                val tokens = foldedName.split(Regex("""\s+""")).filter { it.isNotBlank() }

                var best = 0f
                for (q in expandedQueries) {
                    if (foldedName == q) {
                        best = maxOf(best, 1.0f)
                    } else if (tokens.any { it == q }) {
                        best = maxOf(best, 0.96f)
                    } else if (foldedName.contains(q) || q.contains(foldedName)) {
                        best = maxOf(best, 0.85f)
                    } else {
                        for (tok in tokens) {
                            val sim = similarity(q, tok)
                            if (sim > best) best = sim
                        }
                        val fullSim = similarity(q, foldedName)
                        if (fullSim > best) best = fullSim
                    }
                }
                if (best >= minScore) {
                    MatchedContact(displayName = name, phoneNumber = sanitized, score = best)
                } else {
                    null
                }
            }
            .sortedWith(compareByDescending<MatchedContact> { it.score }.thenBy { it.displayName })
            .take(maxResults)
    }

    internal fun similarity(a: String, b: String): Float {
        if (a == b) return 1f
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1f
        val dist = levenshtein(a, b)
        return (1f - dist.toFloat() / maxLen.toFloat()).coerceIn(0f, 1f)
    }

    private fun levenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val dp = IntArray(n + 1) { it }
        for (i in 1..m) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..n) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return dp[n]
    }
}

/**
 * Optional `READ_CONTACTS` repository. Never requests or assumes permission; callers
 * handle empty/permission-denied states gracefully.
 */
class ContactLookupRepository(private val context: Context) {
    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun findMatches(query: String, maxResults: Int = 5): List<MatchedContact> =
        withContext(Dispatchers.IO) {
            if (!hasContactsPermission() || query.isBlank()) return@withContext emptyList()
            val candidates = mutableListOf<Pair<String, String>>()
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            runCatching {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection,
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    var limit = 0
                    while (cursor.moveToNext() && limit < 500) {
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                        val num = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                        if (name.isNotEmpty() && num.isNotEmpty()) {
                            candidates.add(name to num)
                            limit++
                        }
                    }
                }
            }
            ContactFuzzyMatcher.rankMatches(query, candidates, maxResults = maxResults)
        }
}
