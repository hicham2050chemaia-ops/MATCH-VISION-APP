package com.scoreradar.app

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object Merger {
    private val stop = setOf(
        "fc", "cf", "ac", "as", "afc", "sc", "fk", "cd", "ud", "rc", "rcd", "ca", "sv",
        "vfb", "vfl", "bv", "tsg", "fsv", "ssc", "us", "the", "de", "del", "la", "club",
        "calcio", "futbol", "1", "04", "05", "09", "1899", "1846"
    )
    private val generic = setOf(
        "united", "city", "town", "athletic", "sporting", "real", "inter",
        "borussia", "atletico", "olympique", "saint", "st"
    )
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val accents = Regex("\\p{M}+")
    private val nonAlnum = Regex("[^a-z0-9]+")

    private fun tokens(name: String): List<String> = cache.getOrPut(name) {
        val s = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(accents, "")
            .lowercase(Locale.ROOT)
            .replace(nonAlnum, " ")
            .trim()
        s.split(" ").filter { it.isNotEmpty() && it !in stop }
    }

    private fun sameTeam(a: String, b: String): Boolean {
        val ta = tokens(a)
        val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return a.trim().equals(b.trim(), ignoreCase = true)
        // إلا كان عند الجوج كلمة عامة مختلفة (Real / Atletico، United / City) ما شي نفس الفريق
        val ga = ta.filter { it in generic }.toSet()
        val gb = tb.filter { it in generic }.toSet()
        if (ga.isNotEmpty() && gb.isNotEmpty() && ga.intersect(gb).isEmpty()) return false
        val ca = ta.filter { it !in generic }.ifEmpty { ta }
        val cb = tb.filter { it !in generic }.ifEmpty { tb }
        for (x in ca) for (y in cb) {
            if (x == y) return true
            val s = if (x.length <= y.length) x else y
            val l = if (x.length <= y.length) y else x
            if (s.length >= 3 && l.startsWith(s)) return true
        }
        return false
    }

    private fun timeClose(a: Long, b: Long): Boolean =
        a == 0L || b == 0L || abs(a - b) <= 4L * 3600 * 1000

    private fun same(m: Match, e: Entry): Boolean =
        timeClose(m.kickoff, e.kickoff) && sameTeam(m.home, e.home) && sameTeam(m.away, e.away)

    fun merge(lists: List<List<Entry>>): List<Match> {
        val out = ArrayList<Match>()
        for (list in lists) for (e in list) {
            val m = out.firstOrNull { same(it, e) }
            if (m == null) out.add(Match(e))
            else if (m.entries.none { it.source == e.source }) m.entries.add(e)
        }
        return out.sortedWith(compareBy<Match>({ it.rank }, { it.league }, { it.kickoff }))
    }
}
