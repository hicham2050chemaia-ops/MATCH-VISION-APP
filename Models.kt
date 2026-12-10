package com.scoreradar.app

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** سطر واحد من مصدر واحد. state: 0 قادمة، 1 مباشرة، 2 منتهية */
data class Entry(
    val source: String,
    val home: String,
    val away: String,
    val league: String,
    val kickoff: Long,
    val state: Int,
    val hs: Int?,
    val aws: Int?,
    val note: String = "",
    val rank: Int = 99,
    val id: String = "",
    val odds: Triple<Double, Double, Double>? = null,
    val slug: String = "",
    val homeId: String = "",
    val awayId: String = "",
    val homeLogo: String = "",
    val awayLogo: String = "",
    val leagueLogo: String = ""
)

class SrcResult(val name: String, val entries: List<Entry>, val error: String?)

class Day(val start: Long, val end: Long, val iso: String, val compact: String)

object Dates {
    fun day(cal: Calendar): Day {
        val c = cal.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val start = c.timeInMillis
        val iso = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(c.time)
        val compact = SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(c.time)
        c.add(Calendar.DAY_OF_MONTH, 1)
        return Day(start, c.timeInMillis, iso, compact)
    }

    fun parseUtc(s: String?): Long {
        if (s.isNullOrBlank()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (p in patterns) {
            try {
                val f = SimpleDateFormat(p, Locale.ENGLISH)
                f.timeZone = TimeZone.getTimeZone("UTC")
                f.isLenient = false
                val d = f.parse(s.trim())
                if (d != null) return d.time
            } catch (e: Exception) {
                // جرّب الصيغة التالية
            }
        }
        return 0L
    }
}

object Leagues {
    private class Known(val ar: String, val re: Regex)

    // الترتيب هو أولوية العرض. أي بطولة ما فهاد اللائحة كتبان من بعد، مرتبة بالاسم، وكل وحدة فقسم بوحدها
    private val known = listOf(
        Known("دوري أبطال أوروبا", Regex("""^(uefa )?champions league$""")),
        Known("الدوري الأوروبي", Regex("""^(uefa )?europa league$""")),
        Known("دوري المؤتمر", Regex("""^(uefa )?(europa )?conference league$""")),
        Known("الدوري الإنجليزي الممتاز", Regex("""^(english )?premier league( \(england\))?$""")),
        Known("الليغا الإسبانية", Regex("""^(spanish )?(la ?liga|primera division)( \(spain\))?$""")),
        Known("الدوري الإيطالي", Regex("""^(italian )?serie a( \(italy\))?$""")),
        Known("البوندسليغا", Regex("""^(?!.*(2\. ?(fu|bundes)|bundesliga 2|austria|women)).*bundesliga.*$""")),
        Known("الدوري الفرنسي", Regex("""^(french )?ligue 1( \(france\))?$""")),
        Known("الدوري الهولندي", Regex("""^(dutch )?eredivisie( \(netherlands\))?$""")),
        Known("الدوري البرتغالي", Regex("""^(portuguese )?(primeira liga|liga portugal)( \(portugal\))?$""")),
        Known("الدوري الاسكتلندي", Regex("""^(scottish )?premiership( \(scotland\))?$""")),
        Known("الدوري التركي", Regex("""^(turkish )?s[uü]per lig( \(turkey\))?$""")),
        Known("الدوري السعودي", Regex("""saudi""")),
        Known("كأس الاتحاد الإنجليزي", Regex("""^(english )?fa cup( \(england\))?$""")),
        Known("كأس الملك", Regex("""^(spanish )?copa del rey( \(spain\))?$""")),
        Known("كأس ألمانيا", Regex("""^(german )?dfb[ -]pokal( \(germany\))?$""")),
        Known("كأس إيطاليا", Regex("""^(italian )?coppa italia( \(italy\))?$""")),
        Known("كأس فرنسا", Regex("""^(french )?coupe de france( \(france\))?$"""))
    )
    private val bad = listOf(
        "women", "feminin", "femenin", "u17", "u18", "u19", "u20", "u21", "u23",
        "youth", "reserve", "amateur", "primavera", "juniors", "academy"
    )

    /** كنعرضو كل البطولات، ونحيدو غير النسائية والشباب والاحتياط */
    fun wanted(name: String): Boolean {
        val l = name.lowercase(Locale.ROOT)
        return l.isNotBlank() && bad.none { l.contains(it) }
    }

    private fun idx(name: String): Int {
        val t = name.trim()
        val l = t.lowercase(Locale.ROOT)
        return known.indexOfFirst { it.ar == t || it.re.containsMatchIn(l) }
    }

    fun rank(name: String): Int = idx(name).let { if (it < 0) 99 else it }

    /** نفس البطولة بأسماء مختلفة من المصادر كتولي بنفس الاسم العربي */
    fun display(name: String): String = idx(name).let { if (it < 0) name else known[it].ar }
}

/** مباراة واحدة مدمجة من عدة مصادر */
class Match(first: Entry) {
    val entries = arrayListOf(first)

    val home: String get() = entries[0].home
    val away: String get() = entries[0].away
    val league: String get() = Leagues.display(entries.firstOrNull { it.league.isNotBlank() }?.league ?: "")
    val kickoff: Long get() = entries.map { it.kickoff }.firstOrNull { it > 0 } ?: 0L
    val rank: Int get() = Leagues.rank(league)
    val homeLogo: String get() = entries.map { it.homeLogo }.firstOrNull { it.startsWith("http") } ?: ""
    val awayLogo: String get() = entries.map { it.awayLogo }.firstOrNull { it.startsWith("http") } ?: ""
    val leagueLogo: String get() = entries.map { it.leagueLogo }.firstOrNull { it.startsWith("http") } ?: ""

    val state: Int
        get() {
            val c = IntArray(3)
            for (e in entries) c[e.state]++
            val max = c.max()
            // عند التعادل كنقدمو حالة أول مصدر
            return if (c[entries[0].state] == max) entries[0].state else c.indexOf(max)
        }

    private fun votes(): Map<Pair<Int, Int>, Int> {
        val m = HashMap<Pair<Int, Int>, Int>()
        for (e in entries) {
            if (e.state >= 1 && e.hs != null && e.aws != null) {
                val k = Pair(e.hs, e.aws)
                m[k] = (m[k] ?: 0) + 1
            }
        }
        return m
    }

    val score: Pair<Int, Int>? get() = votes().maxByOrNull { it.value }?.key
    val conflict: Boolean get() = votes().size > 1
}
