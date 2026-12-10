package com.scoreradar.app

import org.json.JSONObject
import kotlin.math.roundToInt

/** توقع من مصدر واحد: نسب الفوز للمضيف / التعادل / الضيف (المجموع 100) */
data class Pred(
    val source: String, val kind: String, val h: Int, val d: Int, val a: Int,
    val btts: Int = -1, val over: Int = -1,
    val correctScore: String = "", val scoreProbability: Int = -1,
    val over15: Int = -1, val over35: Int = -1
)

data class Chip(val odds: String, val market: String, val pick: String)
data class PCard(val title: String, val pct: Int, val chips: List<Chip>)

object Predictor {

    /** احتمالات من أرقام decimal: نقلبها ونطبّعها باش يولي المجموع 100 (نحيدو هامش الموقع) */
    fun fromDecimal(source: String, kind: String, h: Double, d: Double, a: Double): Pred? {
        if (h <= 1.0 || d <= 1.0 || a <= 1.0) return null
        val ih = 1 / h
        val id = 1 / d
        val ia = 1 / a
        val sum = ih + id + ia
        val ph = (ih / sum * 100).roundToInt()
        val pd = (id / sum * 100).roundToInt()
        return Pred(source, kind, ph, pd, 100 - ph - pd)
    }

    /** American moneyline (مثلا -150 أو +220) إلى decimal */
    fun moneyToDecimal(ml: Double): Double = if (ml > 0) 1 + ml / 100 else 1 + 100 / -ml

    private fun fraction(s: String): Double? {
        val p = s.split("/")
        if (p.size == 2) {
            val n = p[0].trim().toDoubleOrNull() ?: return null
            val d = p[1].trim().toDoubleOrNull() ?: return null
            if (d == 0.0) return null
            return 1 + n / d
        }
        return s.trim().toDoubleOrNull()
    }

    /** كتجمع التوقعات ديال مباراة. خاصها تتشغل ف Thread ماشي ف UI */
    fun load(m: Match, auto: Boolean = false): List<Pred> {
        val out = ArrayList<Pred>()

        // 1) أرقام الرهان اللي جات من ESPN مع الجدول (بلا طلب إضافي)
        for (e in m.entries) {
            val o = e.odds ?: continue
            val p = fromDecimal(e.source, "احتمالات الرهان", o.first, o.second, o.third)
            if (p != null) out.add(p)
        }

        // 1.5) ESPN: summary (أرقام الرهان) + نموذج إحصائي من الترتيب
        val espn = m.entries.firstOrNull { it.source == EspnSource.name && it.slug.isNotEmpty() && it.id.isNotEmpty() }
        if (espn != null) {
            if (out.none { it.source == espn.source }) {
                try { espnSummary(espn)?.let { out.add(it) } } catch (e: Exception) { }
            }
            try { standingsModel(espn)?.let { out.add(it) } } catch (e: Exception) { }
        }

        // 2) بطولات ما فيهاش ESPN: ترتيب TheSportsDB (بلا مفتاح)
        if (out.none { it.kind.startsWith("نموذج") }) {
            val sdb = m.entries.firstOrNull {
                it.source == SportsDbSource.name && it.slug.contains("|") && it.homeId.isNotEmpty() && it.awayId.isNotEmpty()
            }
            if (sdb != null) try { sportsDbModel(sdb)?.let { out.add(it) } } catch (e: Exception) { }
        }

        // 3) آخر حل: توقعات API-Football الجاهزة (كتحتاج مفتاح، وطلب واحد لكل مباراة لأنها كتتحفظ)
        if (out.isEmpty()) {
            val af = m.entries.firstOrNull { it.source == ApiFootballSource.name && it.id.isNotEmpty() }
            if (af != null && ApiFootballSource.token.isNotBlank() && PredStore.takePaid(if (auto) 25 else 60)) {
                try { apiFootballPred(af)?.let { out.add(it) } } catch (e: Exception) { }
            }
        }

        return out
    }

    private fun ml(o: JSONObject?): Double? {
        val v = o?.optString("moneyLine").orEmpty().toDoubleOrNull() ?: return null
        return if (v == 0.0) null else moneyToDecimal(v)
    }

    private fun espnSummary(e: Entry): Pred? {
        val j = JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/soccer/${e.slug}/summary?event=${e.id}"))
        for (key in listOf("pickcenter", "odds")) {
            val arr = j.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val h = ml(o.optJSONObject("homeTeamOdds")) ?: continue
                val d = ml(o.optJSONObject("drawOdds")) ?: continue
                val a = ml(o.optJSONObject("awayTeamOdds")) ?: continue
                return fromDecimal(e.source, "احتمالات الرهان", h, d, a)
            }
        }
        return null
    }

    private class TeamStat(val gp: Double, val gf: Double, val ga: Double)
    private val standingsCache = HashMap<String, Pair<Long, Map<String, TeamStat>>>()

    @Synchronized
    private fun standings(slug: String): Map<String, TeamStat> {
        val now = System.currentTimeMillis()
        standingsCache[slug]?.let { if (now - it.first < 30 * 60 * 1000) return it.second }
        val j = JSONObject(Http.get("https://site.api.espn.com/apis/v2/sports/soccer/$slug/standings"))
        val lists = ArrayList<org.json.JSONArray>()
        j.optJSONObject("standings")?.optJSONArray("entries")?.let { lists.add(it) }
        val ch = j.optJSONArray("children")
        if (ch != null) for (i in 0 until ch.length()) {
            ch.optJSONObject(i)?.optJSONObject("standings")?.optJSONArray("entries")?.let { lists.add(it) }
        }
        val out = HashMap<String, TeamStat>()
        for (arr in lists) for (i in 0 until arr.length()) {
            val en = arr.optJSONObject(i) ?: continue
            val id = en.optJSONObject("team")?.optString("id").orEmpty()
            val st = en.optJSONArray("stats") ?: continue
            val vals = HashMap<String, Double>()
            for (k in 0 until st.length()) {
                val o = st.optJSONObject(k) ?: continue
                if (o.has("value")) vals[o.optString("name")] = o.optDouble("value")
            }
            val gp = vals["gamesPlayed"] ?: continue
            val gf = vals["pointsFor"] ?: vals["goalsFor"] ?: continue
            val ga = vals["pointsAgainst"] ?: vals["goalsAgainst"] ?: continue
            if (id.isNotEmpty() && !gp.isNaN() && !gf.isNaN() && !ga.isNaN()) out[id] = TeamStat(gp, gf, ga)
        }
        standingsCache[slug] = Pair(now, out)
        return out
    }

    /** نموذج Poisson بسيط: قوة الهجوم والدفاع من الأهداف ف ترتيب الدوري */
    private fun standingsModel(e: Entry): Pred? = poisson(e.source, standings(e.slug), e.homeId, e.awayId)

    private val sdbCache = HashMap<String, Pair<Long, Map<String, TeamStat>>>()

    /** ترتيب TheSportsDB: slug = "idLeague|season" */
    @Synchronized
    private fun sportsDbTable(lid: String, season: String): Map<String, TeamStat> {
        val key = "$lid|$season"
        val now = System.currentTimeMillis()
        sdbCache[key]?.let { if (now - it.first < 30 * 60 * 1000) return it.second }
        val enc = java.net.URLEncoder.encode(season, "UTF-8")
        val j = JSONObject(Http.get("https://www.thesportsdb.com/api/v1/json/123/lookuptable.php?l=$lid&s=$enc"))
        val arr = j.optJSONArray("table")
        val out = HashMap<String, TeamStat>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("idTeam")
            val gp = o.optString("intPlayed").toDoubleOrNull() ?: continue
            val gf = o.optString("intGoalsFor").toDoubleOrNull() ?: continue
            val ga = o.optString("intGoalsAgainst").toDoubleOrNull() ?: continue
            if (id.isNotEmpty()) out[id] = TeamStat(gp, gf, ga)
        }
        sdbCache[key] = Pair(now, out)
        return out
    }

    private fun sportsDbModel(e: Entry): Pred? {
        val parts = e.slug.split("|")
        if (parts.size != 2 || parts[0].isEmpty()) return null
        return poisson(e.source, sportsDbTable(parts[0], parts[1]), e.homeId, e.awayId)
    }

    /** توقعات جاهزة من API-Football (/predictions) */
    private fun apiFootballPred(e: Entry): Pred? {
        val j = JSONObject(Http.get(
            "https://v3.football.api-sports.io/predictions?fixture=${e.id}",
            mapOf("x-apisports-key" to ApiFootballSource.token.trim(), "Accept" to "application/json")
        ))
        val errs = j.opt("errors")
        if (errs is JSONObject && errs.length() > 0) return null
        val pc = j.optJSONArray("response")?.optJSONObject(0)?.optJSONObject("predictions")?.optJSONObject("percent") ?: return null
        fun v(k: String) = pc.optString(k).replace("%", "").trim().toDoubleOrNull()
        val h = v("home") ?: return null
        val d = v("draw") ?: return null
        val a = v("away") ?: return null
        val sum = h + d + a
        if (sum <= 0.0) return null
        val ih = (h / sum * 100).roundToInt()
        val id = (d / sum * 100).roundToInt()
        return Pred(e.source, "توقع API-Football", ih, id, 100 - ih - id)
    }

    private fun poisson(source: String, t: Map<String, TeamStat>, homeId: String, awayId: String): Pred? {
        val h = t[homeId] ?: return null
        val a = t[awayId] ?: return null
        val totGp = t.values.sumOf { it.gp }
        val totGf = t.values.sumOf { it.gf }
        if (totGp < 10 || totGf <= 0) return null
        val avg = totGf / totGp
        val k = 6.0
        fun att(s: TeamStat) = ((s.gf + k * avg) / (s.gp + k)) / avg
        fun def(s: TeamStat) = ((s.ga + k * avg) / (s.gp + k)) / avg
        val lh = avg * att(h) * def(a) * 1.12
        val la = avg * att(a) * def(h) / 1.12
        val n = 10
        val fh = DoubleArray(n + 1)
        val fa = DoubleArray(n + 1)
        var th = Math.exp(-lh)
        var ta = Math.exp(-la)
        for (g in 0..n) {
            fh[g] = th
            fa[g] = ta
            th *= lh / (g + 1)
            ta *= la / (g + 1)
        }
        var ph = 0.0
        var pd = 0.0
        var pa = 0.0
        var pBtts = 0.0
        var pOver15 = 0.0
        var pOver25 = 0.0
        var pOver35 = 0.0
        var bestScore = ""
        var bestScoreP = -1.0
        for (x in 0..n) for (y in 0..n) {
            val p = fh[x] * fa[y]
            if (x > y) ph += p else if (x == y) pd += p else pa += p
            if (x > 0 && y > 0) pBtts += p
            if (x + y >= 2) pOver15 += p
            if (x + y >= 3) pOver25 += p
            if (x + y >= 4) pOver35 += p
            if (p > bestScoreP) {
                bestScoreP = p
                bestScore = "$x-$y"
            }
        }
        val sum = ph + pd + pa
        if (sum <= 0.0 || bestScore.isEmpty()) return null
        val ih = (ph / sum * 100).roundToInt()
        val id = (pd / sum * 100).roundToInt()
        val ia = 100 - ih - id
        return Pred(
            source, "نموذج إحصائي من ترتيب الدوري", ih, id, ia,
            btts = (pBtts * 100).roundToInt(), over = (pOver25 * 100).roundToInt(),
            correctScore = bestScore, scoreProbability = (bestScoreP / sum * 100).roundToInt(), over15 = (pOver15 * 100).roundToInt(),
            over35 = (pOver35 * 100).roundToInt()
        )
    }

    private fun fair(p: Int): String =
        if (p <= 0) "—" else String.format(java.util.Locale.ENGLISH, "%.2f", 100.0 / p)

    /** بطاقات التوقع بحال التطبيقات: نسبة + أسواق (الرقم هو الكوت العادل = 100 / النسبة) */
    fun cards(ps: List<Pred>): List<PCard> {
        val out = ArrayList<PCard>()
        for (p in ps) {
            val best = maxOf(p.h, p.d, p.a)
            if (p.kind.startsWith("نموذج")) {
                val pick = when (best) {
                    p.h -> "FT 1"
                    p.a -> "FT 2"
                    else -> "FT X"
                }
                out.add(PCard("الفائز / التعادل / الخسارة", best, listOf(
                    Chip("${p.h}%", "1", "فوز صاحب الأرض"),
                    Chip("${p.d}%", "X", "تعادل"),
                    Chip("${p.a}%", "2", "فوز الضيف")
                )))
                if (p.correctScore.isNotEmpty()) {
                    out.add(PCard("النتيجة الصحيحة الأرجح", p.scoreProbability.coerceAtLeast(0),
                        listOf(Chip("—", "Correct Score", p.correctScore))))
                }
                if (p.over15 >= 0) out.add(PCard("أكثر من / أقل من 1.5 هدف", maxOf(p.over15, 100 - p.over15),
                    listOf(Chip("${p.over15}%", "Over 1.5", "أكثر من"), Chip("${100 - p.over15}%", "Under 1.5", "أقل من"))))
                if (p.over >= 0) out.add(PCard("أكثر من / أقل من 2.5 هدف", maxOf(p.over, 100 - p.over),
                    listOf(Chip("${p.over}%", "Over 2.5", "أكثر من"), Chip("${100 - p.over}%", "Under 2.5", "أقل من"))))
                if (p.over35 >= 0) out.add(PCard("أكثر من / أقل من 3.5 هدف", maxOf(p.over35, 100 - p.over35),
                    listOf(Chip("${p.over35}%", "Over 3.5", "أكثر من"), Chip("${100 - p.over35}%", "Under 3.5", "أقل من"))))
                if (p.btts >= 0) {
                    val yes = p.btts >= 50
                    val pc = if (yes) p.btts else 100 - p.btts
                    out.add(PCard("الطرفان يسجلان", pc,
                        listOf(Chip(fair(pc), "BTTS", if (yes) "Yes" else "No"))))
                }
            } else {
                out.add(PCard(if (p.kind.startsWith("احتمالات")) "كوت عادل (من احتمالات الرهان)" else p.kind, best, listOf(
                    Chip(fair(p.h), "FT", "1"), Chip(fair(p.d), "FT", "X"), Chip(fair(p.a), "FT", "2")
                )))
            }
        }
        return out
    }

    /** النص اللي كيبان ف نافذة التفاصيل */
    fun format(m: Match, ps: List<Pred>): String {
        if (ps.isEmpty()) return "🔮 التوقعات: ما كاينة حتى معلومة متاحة لهاد المباراة."
        val sb = StringBuilder("🔮 التوقعات\n")
        // المتوسط ديال الاحتمالات (نستعملو غير أرقام الرهان إلا كانت، حيث أدق من تصويت الجمهور)
        val base = ps.filter { it.kind.startsWith("احتمالات") }.ifEmpty { ps }
        val h = base.map { it.h }.average().roundToInt()
        val d = base.map { it.d }.average().roundToInt()
        val a = 100 - h - d
        val best = maxOf(h, d, a)
        val pick = when (best) {
            h -> "فوز ${m.home}"
            a -> "فوز ${m.away}"
            else -> "التعادل"
        }
        sb.append("الأرجح: $pick ($best%)\n")
        sb.append("${m.home} $h% · تعادل $d% · ${m.away} $a%\n\n")
        for (p in ps) {
            sb.append("${p.source} · ${p.kind}: ${p.h}% / ${p.d}% / ${p.a}%\n")
        }
        sb.append("\nالتوقعات احتمالات، ماشي ضمانة.")
        return sb.toString()
    }
}
