// v6 search: names in Arabic and English, @usernames, and a word book (assets/search/dict.bin, packed) so
// "اخبار" also finds "News Today" and "برمجة" finds "Kotlin Tips". Whatever is typed is only ever
// compared as plain text (never run, never put into a query string), at most 60 characters.
package com.Passkalchannel

import android.content.Context
import java.util.Locale
import org.json.JSONObject

object SearchNorm {
    /** Lower case, Arabic letters unified (أإآ→ا, ة→ه, ى→ي, ؤ→و, ئ→ي), no diacritics or tatweel. */
    fun norm(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text.take(200).lowercase(Locale.ROOT)) {
            when (c) {
                in 'ً'..'ْ', 'ٰ', 'ـ' -> {}
                'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
                'ة' -> sb.append('ه')
                'ى' -> sb.append('ي')
                'ؤ' -> sb.append('و')
                'ئ' -> sb.append('ي')
                else -> sb.append(if (Character.isLetterOrDigit(c) || c == '_' || c == '@') c else ' ')
            }
        }
        return sb.toString().trim().replace(Regex("\\s+"), " ")
    }

    /** Words of a text; an Arabic word that starts with "ال" also counts without it. */
    fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        norm(text).split(' ').forEach { w ->
            val t = w.trim('@', '_')
            if (t.isEmpty()) return@forEach
            out.add(t)
            if (t.length > 4 && t.startsWith("ال")) out.add(t.substring(2))
            // "والأخبار", "بالعراق", "للرياضة": also without the little words in front (same as the server).
            if (t.length > 5 && (t.startsWith("وال") || t.startsWith("بال") || t.startsWith("فال") || t.startsWith("كال"))) out.add(t.substring(3))
            else if (t.length > 4 && t.startsWith("لل")) out.add(t.substring(2))
        }
        return out
    }

    /** A typo away (one letter changed, added, dropped or two swapped; words of 7+ letters may have two). */
    fun near(a: String, b: String): Boolean {
        if (b.length < 4 || kotlin.math.abs(a.length - b.length) > 2) return false
        val max = if (b.length >= 7) 2 else 1
        val w = if (a.length >= b.length + 1 && a.startsWith(b.take(maxOf(2, b.length - 2)))) a.take(b.length) else a
        val n = w.length
        val m = b.length
        var prev2: IntArray? = null
        var prev = IntArray(m + 1) { it }
        for (i in 1..n) {
            val cur = IntArray(m + 1)
            cur[0] = i
            var best = i
            for (j in 1..m) {
                val c = if (w[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + c)
                val p2 = prev2
                if (p2 != null && i > 1 && j > 1 && w[i - 1] == b[j - 2] && w[i - 2] == b[j - 1]) v = minOf(v, p2[j - 2] + 1)
                cur[j] = v
                if (v < best) best = v
            }
            if (best > max) return false
            prev2 = prev
            prev = cur
        }
        return prev[m] <= max
    }
}

object SearchDict {
    @Volatile private var groups: List<Set<String>>? = null

    private fun load(ctx: Context): List<Set<String>> {
        groups?.let { return it }
        val list = ArrayList<Set<String>>()
        try {
            val text = Packed.text(ctx, "search/dict.bin") ?: "{}"
            val arr = JSONObject(text).optJSONArray("groups")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val words = arr.optJSONObject(i)?.optJSONArray("words") ?: continue
                    val set = HashSet<String>()
                    for (k in 0 until words.length()) SearchNorm.tokens(words.optString(k)).forEach { set.add(it) }
                    if (set.isNotEmpty()) list.add(set)
                }
            }
        } catch (e: Throwable) { Watch.caught(e, "v6_Search.kt:58");
        }
        groups = list
        return list
    }

    /** Every word of every group that one of [tokens] belongs to (a word of 3+ letters may be typed half). */
    fun expand(ctx: Context, tokens: List<String>): Set<String> {
        val out = HashSet<String>()
        load(ctx).forEach { g ->
            val hit = tokens.any { t -> t in g || (t.length >= 3 && g.any { it.startsWith(t) }) }
            if (hit) out.addAll(g)
        }
        tokens.forEach { out.remove(it) }
        return out
    }
}

object ChannelSearch {
    /**
     * Channels that match [query], best first: exact @username, username start, name start,
     * name contains, every word found, description, then channels found through the word book.
     */
    fun rank(ctx: Context, channels: List<Channel>, query: String): List<Channel> {
        val q = SearchNorm.norm(query.take(Rules6.SEARCH_MAX))
        if (q.isEmpty()) return channels
        val qUser = q.removePrefix("@").replace(" ", "")
        val qTokens = SearchNorm.tokens(q)
        val extra = SearchDict.expand(ctx, qTokens)
        val scored = ArrayList<Pair<Channel, Int>>()
        channels.forEachIndexed { index, ch ->
            val title = SearchNorm.norm(ch.title)
            val user = ch.username.lowercase(Locale.US)
            val about = SearchNorm.norm(ch.about)
            val words = SearchNorm.tokens(ch.title + " " + ch.about + " " + ch.username.replace('_', ' '))
            var score = 0
            if (user.isNotEmpty() && qUser.isNotEmpty()) {
                score = maxOf(score, when {
                    user == qUser -> 1000
                    qUser.length >= 2 && user.startsWith(qUser) -> 500
                    qUser.length >= 3 && user.contains(qUser) -> 120
                    else -> 0
                })
            }
            val titleWords = SearchNorm.tokens(ch.title)
            fun hit(list: List<String>): Float = if (qTokens.isEmpty()) 0f else qTokens.sumOf { t ->
                when {
                    t in list -> 1.0
                    list.any { it.startsWith(t) } -> 0.8
                    list.any { SearchNorm.near(it, t) } -> 0.5
                    else -> 0.0
                }
            }.toFloat() / qTokens.size
            val inTitle = hit(titleWords)
            val inAll = hit(words)
            score = maxOf(score, when {
                title == q -> 400
                title.startsWith(q) -> 300
                title.contains(q) -> 200
                inTitle >= 1f -> 170
                inAll >= 1f -> 150
                inTitle >= 0.5f -> 100 + (40 * inTitle).toInt()
                about.contains(q) -> 60
                inAll >= 0.5f -> 50 + (20 * inAll).toInt()
                extra.isNotEmpty() && words.any { w -> w.length >= 3 && extra.any { e -> w == e || (e.length >= 4 && w.startsWith(e)) } } -> 40
                else -> 0
            })
            if (score > 0) scored.add(Pair(ch, score * 1000 - index))
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }
}
