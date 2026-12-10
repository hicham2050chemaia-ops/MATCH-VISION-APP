package com.scoreradar.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

object Http {
    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36 ScoreRadar/1.0")
            c.setRequestProperty("Accept", "application/json, text/plain, */*")
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            for ((key, value) in headers) c.setRequestProperty(key, value)
            val code = c.responseCode
            if (code !in 200..299) {
                val detail = c.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty().take(180)
                throw java.io.IOException("HTTP $code${if (detail.isNotBlank()) ": $detail" else ""}")
            }
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

interface Source {
    val name: String
    fun load(day: Day): List<Entry>
}

/** المصدر 1: ESPN */
object EspnSource : Source {
    override val name = "ESPN"
    // (slug, اسم عربي)
    private val leagues = listOf(
        Pair("eng.1", "الدوري الإنجليزي الممتاز"),
        Pair("esp.1", "الليغا الإسبانية"),
        Pair("ita.1", "الدوري الإيطالي"),
        Pair("ger.1", "البوندسليغا"),
        Pair("fra.1", "الدوري الفرنسي"),
        Pair("uefa.champions", "دوري أبطال أوروبا"),
        Pair("uefa.europa", "الدوري الأوروبي"),
        Pair("uefa.europa.conf", "دوري المؤتمر"),
        Pair("ned.1", "الدوري الهولندي"),
        Pair("por.1", "الدوري البرتغالي"),
        Pair("sco.1", "الدوري الاسكتلندي"),
        Pair("tur.1", "الدوري التركي"),
        Pair("ksa.1", "الدوري السعودي"),
        Pair("eng.fa", "كأس الاتحاد الإنجليزي"),
        Pair("esp.copa_del_rey", "كأس الملك"),
        Pair("ger.dfb_pokal", "كأس ألمانيا"),
        Pair("ita.coppa_italia", "كأس إيطاليا"),
        Pair("fra.coupe_de_france", "كأس فرنسا")
    )

    override fun load(day: Day): List<Entry> {
        val pool = Executors.newFixedThreadPool(8)
        try {
            val futures = leagues.map { t ->
                pool.submit(Callable<List<Entry>> {
                    val url = "https://site.api.espn.com/apis/site/v2/sports/soccer/${t.first}/scoreboard?dates=${day.compact}"
                    parse(Http.get(url), t.second, Leagues.rank(t.second), t.first)
                })
            }
            var ok = 0
            var lastErr: String? = null
            val out = ArrayList<Entry>()
            for (f in futures) {
                try {
                    out.addAll(f.get())
                    ok++
                } catch (e: ExecutionException) {
                    lastErr = e.cause?.message
                }
            }
            if (ok == 0) throw Exception(lastErr ?: "تعذر الاتصال")
            return out
        } finally {
            pool.shutdown()
        }
    }

    private fun ml(o: JSONObject?): Double? {
        val v = o?.optString("moneyLine").orEmpty().toDoubleOrNull() ?: return null
        return if (v == 0.0) null else Predictor.moneyToDecimal(v)
    }

    /** أرقام الرهان (home, draw, away) إلا كانت ESPN باعثاها */
    private fun espnOdds(comp: JSONObject): Triple<Double, Double, Double>? {
        val o = comp.optJSONArray("odds")?.optJSONObject(0) ?: return null
        val h = ml(o.optJSONObject("homeTeamOdds")) ?: return null
        val d = ml(o.optJSONObject("drawOdds")) ?: return null
        val a = ml(o.optJSONObject("awayTeamOdds")) ?: return null
        return Triple(h, d, a)
    }

    private fun parse(body: String, leagueName: String, rank: Int, slug: String): List<Entry> {
        val root = JSONObject(body)
        val evs = root.optJSONArray("events") ?: return emptyList()
        val leagueLogo = root.optJSONArray("leagues")?.optJSONObject(0)?.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
        val out = ArrayList<Entry>()
        for (i in 0 until evs.length()) {
            val ev = evs.optJSONObject(i) ?: continue
            val comp = ev.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val cs = comp.optJSONArray("competitors") ?: continue
            var h: JSONObject? = null
            var a: JSONObject? = null
            for (j in 0 until cs.length()) {
                val c = cs.optJSONObject(j) ?: continue
                if (c.optString("homeAway") == "home") h = c else a = c
            }
            if (h == null || a == null) continue
            val hn = h.optJSONObject("team")?.optString("displayName").orEmpty()
            val an = a.optJSONObject("team")?.optString("displayName").orEmpty()
            if (hn.isEmpty() || an.isEmpty()) continue
            val type = ev.optJSONObject("status")?.optJSONObject("type")
            val st = when (type?.optString("state")) {
                "in" -> 1
                "post" -> 2
                else -> 0
            }
            val hs = if (st == 0) null else h.optString("score").toIntOrNull()
            val aws = if (st == 0) null else a.optString("score").toIntOrNull()
            out.add(
                Entry(name, hn, an, leagueName, Dates.parseUtc(ev.optString("date")), st, hs, aws,
                    type?.optString("shortDetail").orEmpty(), rank, id = ev.optString("id"), odds = espnOdds(comp),
                    slug = slug, homeId = h.optJSONObject("team")?.optString("id").orEmpty(),
                    awayId = a.optJSONObject("team")?.optString("id").orEmpty(),
                    homeLogo = h.optJSONObject("team")?.optString("logo").orEmpty(),
                    awayLogo = a.optJSONObject("team")?.optString("logo").orEmpty(),
                    leagueLogo = leagueLogo)
            )
        }
        return out
    }
}

/** المصدر 2 البديل: SportAPI (واجهة موثقة للمباريات والنتائج) */
object SportApiSource : Source {
    override val name = "SportAPI"
    @Volatile var token: String = ""

    private val lock = Any()
    private var cachedDay: String = ""
    private var cachedAt: Long = 0L
    private var cachedEntries: List<Entry> = emptyList()
    private const val CACHE_MS = 90_000L

    override fun load(day: Day): List<Entry> {
        val apiToken = token.trim()
        if (apiToken.isEmpty()) throw IllegalStateException("أدخل API Key من إعدادات SportAPI")

        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (cachedDay == day.iso && now - cachedAt < CACHE_MS) return cachedEntries

            val body = Http.get(
                "https://sportapi.ai/api/fixtures/date/${day.iso}",
                mapOf("X-Api-Key" to apiToken, "Accept" to "application/json")
            )
            val root = JSONObject(body)
            if (!root.optBoolean("success", false)) {
                throw java.io.IOException(root.optString("message", "SportAPI لم يرجع بيانات صحيحة"))
            }
            val fixtures = root.optJSONArray("data") ?: JSONArray()
            val out = ArrayList<Entry>()
            for (i in 0 until fixtures.length()) {
                val m = fixtures.optJSONObject(i) ?: continue
                val league = m.optString("league_name").ifBlank { "Football" }
                if (!Leagues.wanted(league)) continue

                val home = m.optString("home_team").trim()
                val away = m.optString("away_team").trim()
                if (home.isEmpty() || away.isEmpty()) continue

                val kickoff = Dates.parseUtc(m.optString("datetime"))
                if (kickoff > 0 && (kickoff < day.start || kickoff >= day.end)) continue

                val status = m.optString("status").trim().uppercase()
                val state = when (status) {
                    "LIVE", "IN PLAY", "IN_PROGRESS", "HT", "1H", "2H", "ET", "PEN" -> 1
                    "FT", "AET", "PENS", "FINISHED", "FULL TIME" -> 2
                    else -> 0
                }
                val hs = if (state == 0 || m.isNull("home_score")) null else m.optInt("home_score")
                val aws = if (state == 0 || m.isNull("away_score")) null else m.optInt("away_score")

                out.add(
                    Entry(
                        source = name,
                        home = home,
                        away = away,
                        league = league,
                        kickoff = kickoff,
                        state = state,
                        hs = hs,
                        aws = aws,
                        note = status,
                        rank = Leagues.rank(league),
                        id = m.optString("id")
                    )
                )
            }
            cachedDay = day.iso
            cachedAt = now
            cachedEntries = out
            return out
        }
    }

    fun clearCache() {
        synchronized(lock) {
            cachedDay = ""
            cachedAt = 0L
            cachedEntries = emptyList()
        }
    }
}

/** المصدر 3: TheSportsDB */
object SportsDbSource : Source {
    override val name = "TheSportsDB"

    override fun load(day: Day): List<Entry> {
        val j = JSONObject(Http.get("https://www.thesportsdb.com/api/v1/json/123/eventsday.php?d=${day.iso}&s=Soccer"))
        val evs = j.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Entry>()
        for (i in 0 until evs.length()) {
            val e = evs.optJSONObject(i) ?: continue
            val lg = e.optString("strLeague")
            if (!Leagues.wanted(lg)) continue
            val k = Dates.parseUtc(e.optString("strTimestamp"))
            if (k > 0 && (k < day.start || k >= day.end)) continue
            val hn = e.optString("strHomeTeam")
            val an = e.optString("strAwayTeam")
            if (hn.isEmpty() || an.isEmpty()) continue
            val hsRaw = if (e.isNull("intHomeScore")) null else e.optString("intHomeScore").toIntOrNull()
            val asRaw = if (e.isNull("intAwayScore")) null else e.optString("intAwayScore").toIntOrNull()
            val s = e.optString("strStatus").lowercase()
            val st = when {
                s.contains("finish") || s == "ft" || s == "aet" || s == "pen" -> 2
                s in listOf("1h", "2h", "ht", "et", "p", "live") -> 1
                else -> 0
            }
            out.add(
                Entry(name, hn, an, lg, k, st, if (st == 0) null else hsRaw, if (st == 0) null else asRaw,
                    e.optString("strStatus"), Leagues.rank(lg),
                    homeLogo = e.optString("strHomeTeamBadge"), awayLogo = e.optString("strAwayTeamBadge"),
                    slug = if (e.optString("idLeague").isNotBlank() && e.optString("strSeason").isNotBlank()) "${e.optString("idLeague")}|${e.optString("strSeason")}" else "",
                    homeId = e.optString("idHomeTeam"), awayId = e.optString("idAwayTeam"))
            )
        }
        return out
    }
}

/** المصدر 4: OpenLigaDB (البوندسليغا 1 و 2) */
object OpenLigaSource : Source {
    override val name = "OpenLigaDB"

    override fun load(day: Day): List<Entry> {
        val c = Calendar.getInstance()
        c.timeInMillis = day.start
        val season = if (c.get(Calendar.MONTH) >= Calendar.JULY) c.get(Calendar.YEAR) else c.get(Calendar.YEAR) - 1
        val now = System.currentTimeMillis()
        val out = ArrayList<Entry>()
        var ok = 0
        var err: String? = null
        for (lg in listOf("bl1", "bl2")) {
            try {
                val arr = JSONArray(Http.get("https://api.openligadb.de/getmatchdata/$lg/$season"))
                ok++
                for (i in 0 until arr.length()) {
                    val m = arr.optJSONObject(i) ?: continue
                    val ko = Dates.parseUtc(m.optString("matchDateTimeUTC"))
                    if (ko < day.start || ko >= day.end) continue
                    val hn = m.optJSONObject("team1")?.optString("teamName").orEmpty()
                    val an = m.optJSONObject("team2")?.optString("teamName").orEmpty()
                    if (hn.isEmpty() || an.isEmpty()) continue
                    val results = m.optJSONArray("matchResults")
                    var fin: JSONObject? = null
                    if (results != null) for (r in 0 until results.length()) {
                        val o = results.optJSONObject(r) ?: continue
                        if (fin == null || o.optInt("resultTypeID") == 2) fin = o
                    }
                    val st = when {
                        m.optBoolean("matchIsFinished") -> 2
                        fin != null && now >= ko && now < ko + 3L * 3600 * 1000 -> 1
                        else -> 0
                    }
                    val hs = if (st == 0) null else fin?.optInt("pointsTeam1")
                    val aws = if (st == 0) null else fin?.optInt("pointsTeam2")
                    val league = m.optString("leagueName").ifEmpty { "Bundesliga" }
                    out.add(Entry(name, hn, an, league, ko, st, hs, aws, "", Leagues.rank("bundesliga")))
                }
            } catch (e: Exception) {
                err = e.message
            }
        }
        if (ok == 0) throw Exception(err ?: "تعذر الاتصال")
        return out
    }
}


/** المصدر 5: football-data.org (يتطلب Token من المستخدم، والخطة المجانية نتائجها متأخرة) */
object FootballDataSource : Source {
    override val name = "football-data.org"
    @Volatile var token: String = ""

    override fun load(day: Day): List<Entry> {
        val apiToken = token.trim()
        if (apiToken.isEmpty()) throw IllegalStateException("أدخل API Token من إعدادات football-data.org")

        val url = URL("https://api.football-data.org/v4/matches?dateFrom=${day.iso}&dateTo=${day.iso}")
        val c = url.openConnection() as HttpURLConnection
        val body: String
        try {
            c.connectTimeout = 12000
            c.readTimeout = 15000
            c.requestMethod = "GET"
            c.setRequestProperty("X-Auth-Token", apiToken)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "SCORE-RADAR-Android/1.0")
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = when (code) {
                    401, 403 -> "Token غير صحيح أو البطولة غير متاحة في خطتك"
                    429 -> "تجاوزت حد الطلبات المجانية (10 طلبات في الدقيقة)"
                    else -> "HTTP $code"
                }
                throw java.io.IOException("$detail${if (response.isNotBlank()) " · $response" else ""}")
            }
            body = response
        } finally {
            c.disconnect()
        }

        val matches = JSONObject(body).optJSONArray("matches") ?: return emptyList()
        val out = ArrayList<Entry>()
        for (i in 0 until matches.length()) {
            val m = matches.optJSONObject(i) ?: continue
            val competition = m.optJSONObject("competition")
            val league = competition?.optString("name").orEmpty()
            if (!Leagues.wanted(league)) continue
            val homeObj = m.optJSONObject("homeTeam")
            val awayObj = m.optJSONObject("awayTeam")
            val home = homeObj?.optString("name").orEmpty()
            val away = awayObj?.optString("name").orEmpty()
            if (home.isBlank() || away.isBlank()) continue

            val kickoff = Dates.parseUtc(m.optString("utcDate"))
            if (kickoff > 0 && (kickoff < day.start || kickoff >= day.end)) continue
            val status = m.optString("status").uppercase()
            val state = when (status) {
                "IN_PLAY", "PAUSED", "SUSPENDED", "EXTRA_TIME", "PENALTY_SHOOTOUT" -> 1
                "FINISHED", "AWARDED" -> 2
                else -> 0
            }
            val fullTime = m.optJSONObject("score")?.optJSONObject("fullTime")
            val homeScore = fullTime?.takeIf { !it.isNull("home") }?.optInt("home")
            val awayScore = fullTime?.takeIf { !it.isNull("away") }?.optInt("away")
            out.add(
                Entry(
                    source = name,
                    home = home,
                    away = away,
                    league = league,
                    kickoff = kickoff,
                    state = state,
                    hs = if (state == 0) null else homeScore,
                    aws = if (state == 0) null else awayScore,
                    note = status,
                    rank = Leagues.rank(league),
                    id = m.optString("id"),
                    homeId = homeObj?.optString("id").orEmpty(),
                    awayId = awayObj?.optString("id").orEmpty()
                )
            )
        }
        return out
    }
}


/** المصدر الجديد: Footballdata.io (Bearer API key) */
object FootballdataIoSource : Source {
    override val name = "Footballdata.io"
    @Volatile var token: String = ""

    private val lock = Any()
    private var cachedDay = ""
    private var cachedAt = 0L
    private var cachedEntries: List<Entry> = emptyList()
    private const val CACHE_MS = 120_000L

    override fun load(day: Day): List<Entry> {
        val key = token.trim()
        if (key.isEmpty()) throw IllegalStateException("أدخل API Key من إعدادات Footballdata.io")
        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (cachedDay == day.iso && now - cachedAt < CACHE_MS) return cachedEntries

            val c = URL("https://footballdata.io/api/v1/matches/date/${day.iso}?limit=100")
                .openConnection() as HttpURLConnection
            val response: String
            try {
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.requestMethod = "GET"
                c.setRequestProperty("Authorization", "Bearer $key")
                c.setRequestProperty("Accept", "application/json")
                c.setRequestProperty("User-Agent", "SCORE-RADAR-Android/1.0")
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = when (code) {
                        401 -> "مفتاح Footballdata.io غير صحيح أو مفقود"
                        403 -> "مفتاح API غير نشيط أو الصلاحية غير متاحة"
                        429 -> "تم تجاوز حد طلبات Footballdata.io"
                        else -> "Footballdata.io HTTP $code"
                    }
                    throw java.io.IOException("$detail${if (response.isNotBlank()) " · ${response.take(180)}" else ""}")
                }
            } finally { c.disconnect() }

            val root = JSONObject(response)
            if (!root.optBoolean("success", true)) {
                val err = root.optJSONObject("error")
                throw java.io.IOException(err?.optString("message").orEmpty().ifBlank { "Footballdata.io أعاد استجابة غير ناجحة" })
            }
            val data = root.optJSONObject("data")
            val arr = when {
                root.opt("data") is JSONArray -> root.optJSONArray("data")
                data?.opt("matches") is JSONArray -> data?.optJSONArray("matches")
                else -> root.optJSONArray("matches")
            } ?: JSONArray()

            val out = ArrayList<Entry>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val leagueObj = m.optJSONObject("league")
                val league = leagueObj?.optString("name").orEmpty().ifBlank { leagueObj?.optString("competition_name").orEmpty() }
                if (league.isBlank() || !Leagues.wanted(league)) continue
                val homeObj = m.optJSONObject("home_team")
                val awayObj = m.optJSONObject("away_team")
                val home = homeObj?.optString("team_name").orEmpty().trim()
                val away = awayObj?.optString("team_name").orEmpty().trim()
                if (home.isBlank() || away.isBlank()) continue

                val unix = m.optLong("date_unix", 0L)
                val kickoff = if (unix > 0) unix * 1000L else Dates.parseUtc(m.optString("match_date"))
                if (kickoff > 0 && (kickoff < day.start || kickoff >= day.end)) continue
                val status = m.optString("status").trim().lowercase()
                val state = when (status) {
                    "live", "in_play", "in progress", "in_progress", "1h", "2h", "ht", "half_time", "extra_time", "penalties", "paused" -> 1
                    "complete", "completed", "finished", "ft", "aet", "full_time" -> 2
                    else -> 0
                }
                val score = m.optJSONObject("score")
                val hs = score?.takeIf { !it.isNull("home") }?.optInt("home")
                val aws = score?.takeIf { !it.isNull("away") }?.optInt("away")
                val odds = m.optJSONObject("odds")
                val hOdds = odds?.optDouble("home_win", Double.NaN)?.takeIf { it.isFinite() && it > 1.0 }
                val dOdds = odds?.optDouble("draw", Double.NaN)?.takeIf { it.isFinite() && it > 1.0 }
                val aOdds = odds?.optDouble("away_win", Double.NaN)?.takeIf { it.isFinite() && it > 1.0 }
                val oddsTriple = if (hOdds != null && dOdds != null && aOdds != null) Triple(hOdds, dOdds, aOdds) else null
                out.add(Entry(
                    source = name, home = home, away = away, league = league,
                    kickoff = kickoff, state = state,
                    hs = if (state == 0) null else hs, aws = if (state == 0) null else aws,
                    note = m.optString("status_localized").ifBlank { status },
                    rank = Leagues.rank(league), id = m.optString("match_id"), odds = oddsTriple,
                    homeId = homeObj?.optString("team_id").orEmpty(), awayId = awayObj?.optString("team_id").orEmpty()
                ))
            }
            cachedDay = day.iso
            cachedAt = now
            cachedEntries = out
            return out
        }
    }

    fun clearCache() = synchronized(lock) { cachedDay = ""; cachedAt = 0L; cachedEntries = emptyList() }
}


/** المصدر 6: API-Football (api-sports.io): أكثر من 1000 بطولة. الخطة المجانية 100 طلب فاليوم */
object ApiFootballSource : Source {
    override val name = "API-Football"
    @Volatile var token: String = ""

    private val lock = Any()
    private var cachedKey: String = ""
    private var cachedAt: Long = 0L
    private var cachedEntries: List<Entry> = emptyList()
    // طلب واحد لكل تحميل. كنخزنو 10 دقايق باش ما نخسروش 100 طلب ديال اليوم
    private const val CACHE_MS = 10 * 60_000L

    override fun load(day: Day): List<Entry> {
        val key = token.trim()
        if (key.isEmpty()) throw IllegalStateException("أدخل API Key ديال API-Football")
        val tz = java.util.TimeZone.getDefault().id
        val cacheKey = "${day.iso}|$tz"

        synchronized(lock) {
            val now = System.currentTimeMillis()
            if (cachedKey == cacheKey && now - cachedAt < CACHE_MS) return cachedEntries

            val body = Http.get(
                "https://v3.football.api-sports.io/fixtures?date=${day.iso}&timezone=${java.net.URLEncoder.encode(tz, "UTF-8")}",
                mapOf("x-apisports-key" to key, "Accept" to "application/json")
            )
            val root = JSONObject(body)
            // API-Football كيرجع 200 حتى مع الأخطاء، وكيحط الخطأ ف "errors"
            val errs = root.opt("errors")
            val errText = when (errs) {
                is JSONObject -> errs.keys().asSequence().joinToString(" · ") { errs.optString(it) }
                is JSONArray -> if (errs.length() > 0) errs.toString() else ""
                else -> ""
            }
            if (errText.isNotBlank()) throw java.io.IOException(errText.take(180))

            val arr = root.optJSONArray("response") ?: JSONArray()
            val out = ArrayList<Entry>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val fx = m.optJSONObject("fixture") ?: continue
                val lg = m.optJSONObject("league")
                val teams = m.optJSONObject("teams") ?: continue
                val goals = m.optJSONObject("goals")

                val lgName = lg?.optString("name").orEmpty()
                if (!Leagues.wanted(lgName)) continue
                val country = lg?.optString("country").orEmpty()
                val league = if (country.isBlank() || country == "World") lgName else "$lgName ($country)"

                val home = teams.optJSONObject("home")?.optString("name").orEmpty().trim()
                val away = teams.optJSONObject("away")?.optString("name").orEmpty().trim()
                if (home.isEmpty() || away.isEmpty()) continue

                val kickoff = fx.optLong("timestamp", 0L) * 1000L
                if (kickoff > 0 && (kickoff < day.start || kickoff >= day.end)) continue

                val status = fx.optJSONObject("status")?.optString("short").orEmpty().uppercase()
                if (status in setOf("CANC", "ABD", "PST")) continue
                val state = when (status) {
                    "1H", "HT", "2H", "ET", "BT", "P", "SUSP", "INT", "LIVE" -> 1
                    "FT", "AET", "PEN", "AWD", "WO" -> 2
                    else -> 0
                }
                val hs = if (state == 0 || goals == null || goals.isNull("home")) null else goals.optInt("home")
                val aws = if (state == 0 || goals == null || goals.isNull("away")) null else goals.optInt("away")

                out.add(
                    Entry(
                        source = name, home = home, away = away, league = league,
                        kickoff = kickoff, state = state, hs = hs, aws = aws,
                        note = status, rank = Leagues.rank(lgName), id = fx.optString("id"),
                        homeLogo = teams.optJSONObject("home")?.optString("logo").orEmpty(),
                        awayLogo = teams.optJSONObject("away")?.optString("logo").orEmpty(),
                        leagueLogo = lg?.optString("logo").orEmpty()
                    )
                )
            }
            cachedKey = cacheKey
            cachedAt = now
            cachedEntries = out
            return out
        }
    }

    fun clearCache() {
        synchronized(lock) { cachedKey = ""; cachedAt = 0L; cachedEntries = emptyList() }
    }
}
