package org.tabulis.logic

/**
 * Three-way merge by lines (diff3). Returns null when both sides changed the same lines,
 * which the caller turns into a conflict copy instead of guessing.
 */
object Merge {
    fun merge(base: String, ours: String, theirs: String): String? {
        if (ours == theirs || theirs == base) return ours
        if (ours == base) return theirs
        val b = base.split("\n")
        val o = ours.split("\n")
        val t = theirs.split("\n")
        // The LCS table is lines times lines; past this a copy is cheaper than the memory.
        if (b.size.toLong() * maxOf(o.size, t.size) > 4_000_000) return null
        val mo = match(b, o)
        val mt = match(b, t)
        val out = ArrayList<String>()
        var ib = 0
        var io = 0
        var it = 0
        while (true) {
            // Next base line that both sides kept, in order.
            var sb = ib
            while (sb < b.size && !(mo[sb] >= io && mt[sb] >= it)) sb++
            val eo = if (sb < b.size) mo[sb] else o.size
            val et = if (sb < b.size) mt[sb] else t.size
            val baseChunk = b.subList(ib, sb)
            val ourChunk = o.subList(io, eo)
            val theirChunk = t.subList(it, et)
            when {
                ourChunk == theirChunk -> out += ourChunk
                ourChunk == baseChunk -> out += theirChunk
                theirChunk == baseChunk -> out += ourChunk
                else -> return null
            }
            if (sb >= b.size) break
            out += b[sb]
            ib = sb + 1
            io = eo + 1
            it = et + 1
        }
        return out.joinToString("\n")
    }

    /** For each line of [a], its index in [b] on a longest common subsequence, or -1. */
    private fun match(a: List<String>, b: List<String>): IntArray {
        val n = a.size
        val m = b.size
        val lcs = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
        val out = IntArray(n) { -1 }
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] == b[j] -> { out[i] = j; i++; j++ }
                lcs[i + 1][j] >= lcs[i][j + 1] -> i++
                else -> j++
            }
        }
        return out
    }
}
