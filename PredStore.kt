package com.scoreradar.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Saved(val ps: List<Pred>, val at: Long)

/** كيحفظ التوقعات فالهاتف باش يبقاو بعد نهاية المباراة (90 يوم) */
object PredStore {
    private var sp: SharedPreferences? = null
    private const val KEEP_MS = 90L * 24 * 3600 * 1000
    private val accents = Regex("\\p{M}+")
    private val junk = Regex("[^a-z0-9\\u0600-\\u06FF]+")

    @Synchronized
    fun init(c: Context) {
        if (sp != null) return
        val p = c.applicationContext.getSharedPreferences("score_radar_preds", Context.MODE_PRIVATE)
        sp = p
        try {
            val now = System.currentTimeMillis()
            val ed = p.edit()
            for ((k, v) in p.all) {
                if (!k.startsWith("k|")) continue
                val t = try { JSONObject(v as String).optLong("t", 0L) } catch (e: Exception) { 0L }
                if (t == 0L || now - t > KEEP_MS) ed.remove(k)
            }
            ed.apply()
        } catch (e: Exception) { }
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").lowercase(Locale.ROOT).replace(junk, "")

    /** مفتاح لكل اسم ديال الفريقين عند كل مصدر + نهار المباراة، باش نلقاوها حتى لو تبدل أول مصدر */
    private fun keys(m: Match): List<String> {
        val f = SimpleDateFormat("yyyyMMdd", Locale.ENGLISH)
        val days = (m.entries.map { it.kickoff } + m.kickoff).filter { it > 0 }.map { f.format(Date(it)) }.distinct()
        val out = LinkedHashSet<String>()
        for (e in m.entries) {
            val h = norm(e.home)
            val a = norm(e.away)
            if (h.isEmpty() || a.isEmpty()) continue
            for (d in days) out.add("k|$d|$h|$a")
        }
        return out.toList()
    }

    private fun toJson(p: Pred) = JSONObject()
        .put("s", p.source).put("k", p.kind).put("h", p.h).put("d", p.d).put("a", p.a)
        .put("b", p.btts).put("o", p.over).put("cs", p.correctScore).put("sp", p.scoreProbability)
        .put("o15", p.over15).put("o35", p.over35)

    private fun fromJson(o: JSONObject) = Pred(
        o.optString("s"), o.optString("k"), o.optInt("h"), o.optInt("d"), o.optInt("a"),
        o.optInt("b", -1), o.optInt("o", -1), o.optString("cs"), o.optInt("sp", -1),
        o.optInt("o15", -1), o.optInt("o35", -1)
    )

    @Synchronized
    fun get(m: Match): Saved? {
        val p = sp ?: return null
        for (k in keys(m)) {
            val raw = p.getString(k, null) ?: continue
            try {
                val j = JSONObject(raw)
                val arr = j.optJSONArray("ps") ?: continue
                val list = ArrayList<Pred>()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { list.add(fromJson(it)) }
                if (list.isNotEmpty()) return Saved(list, j.optLong("t", 0L))
            } catch (e: Exception) { }
        }
        return null
    }

    @Synchronized
    fun put(m: Match, ps: List<Pred>) {
        val p = sp ?: return
        if (ps.isEmpty()) return
        val ks = keys(m)
        if (ks.isEmpty()) return
        val arr = JSONArray()
        for (x in ps) arr.put(toJson(x))
        val v = JSONObject().put("t", System.currentTimeMillis()).put("ps", arr).toString()
        val ed = p.edit()
        for (k in ks) ed.putString(k, v)
        ed.apply()
    }

    /** ميزانية الطلبات المدفوعة (API-Football) فاليوم، باش ما نخسروش 100 طلب */
    @Synchronized
    fun takePaid(limit: Int): Boolean {
        val p = sp ?: return false
        val today = SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(Date())
        var n = if (p.getString("paid_day", "") == today) p.getInt("paid_n", 0) else 0
        if (n >= limit) return false
        n++
        p.edit().putString("paid_day", today).putInt("paid_n", n).apply()
        return true
    }
}
