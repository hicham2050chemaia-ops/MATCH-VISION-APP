package com.scoreradar.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.concurrent.Callable
import java.util.Date
import java.util.Locale
import android.text.InputType
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val BG = Color.parseColor("#0A1110")
    private val CARD = Color.parseColor("#121D1A")
    private val LINE = Color.parseColor("#1E3029")
    private val INK = Color.parseColor("#F2F6F4")
    private val MUTED = Color.parseColor("#8FA39B")
    private val ACCENT = Color.parseColor("#19C37D")
    private val GOLD = Color.parseColor("#F5C04A")
    private val LIVE = Color.parseColor("#FF4D5A")
    private val OK = Color.parseColor("#2FD27F")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val cal: Calendar = Calendar.getInstance()
    private var loadToken = 0
    private var matches: List<Match> = emptyList()
    private var results: List<SrcResult> = emptyList()
    private var filter = 0
    // null = all leagues; otherwise show only the selected league
    private var selectedLeague: String? = null
    private var lastUpdate = 0L
    private val settings by lazy { getSharedPreferences("score_radar_settings", MODE_PRIVATE) }

    private lateinit var apiFootballSetup: TextView
    private lateinit var sportApiSetup: TextView
    private lateinit var footballDataSetup: TextView
    private lateinit var footballdataIoSetup: TextView
    private lateinit var dateTv: TextView
    private lateinit var statusTv: TextView
    private lateinit var chipsRow: LinearLayout
    private lateinit var leagueRow: LinearLayout
    private lateinit var listBox: LinearLayout
    private val filterViews = ArrayList<TextView>()
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            if (isToday() && matches.any { it.state == 1 }) load(true)
            handler.postDelayed(this, 60000)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun bg(color: Int, r: Int, stroke: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        if (stroke != 0) g.setStroke(dp(1), stroke)
        return g
    }

    private fun lp(w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.setMargins(dp(l), dp(t), dp(r), dp(b))
        return p
    }

    private fun isToday(): Boolean =
        Dates.day(Calendar.getInstance()).start == Dates.day(cal).start

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PredStore.init(this)
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.setPadding(dp(14), dp(14), dp(14), dp(8))
        root.setOnApplyWindowInsetsListener { v, ins ->
            v.setPadding(dp(14), ins.systemWindowInsetTop + dp(10), dp(14), ins.systemWindowInsetBottom)
            ins
        }

        val titleRow = LinearLayout(this)
        titleRow.gravity = Gravity.CENTER_VERTICAL
        val titleBox = LinearLayout(this)
        titleBox.orientation = LinearLayout.VERTICAL
        val logoRow = LinearLayout(this)
        logoRow.layoutDirection = View.LAYOUT_DIRECTION_LTR
        logoRow.addView(tv("Kora", 26f, INK, true))
        logoRow.addView(tv("Scope", 26f, ACCENT, true))
        titleBox.addView(logoRow)
        titleBox.addView(tv("كل النتائج من عدة مصادر، فمكان واحد", 12f, MUTED))
        titleRow.addView(titleBox, LinearLayout.LayoutParams(0, WRAP, 1f))
        val gear = tv("⚙", 20f, ACCENT, true)
        gear.gravity = Gravity.CENTER
        gear.background = bg(CARD, 22, LINE)
        titleRow.addView(gear, lp(dp(44), dp(44)))
        root.addView(titleRow, lp(MATCH, WRAP, 0, 0, 0, 10))

        val setupBox = LinearLayout(this)
        setupBox.orientation = LinearLayout.VERTICAL
        setupBox.background = bg(CARD, 16, LINE)
        setupBox.setPadding(dp(14), dp(8), dp(14), dp(8))
        setupBox.visibility = View.GONE
        gear.setOnClickListener {
            setupBox.visibility = if (setupBox.visibility == View.GONE) View.VISIBLE else View.GONE
        }
        apiFootballSetup = tv("", 13f, INK, true)
        apiFootballSetup.setPadding(0, dp(9), 0, dp(9))
        apiFootballSetup.setOnClickListener { configureApiFootball() }
        setupBox.addView(apiFootballSetup)
        sportApiSetup = tv("", 13f, INK, true)
        sportApiSetup.setPadding(0, dp(9), 0, dp(9))
        sportApiSetup.setOnClickListener { configureSportApi() }
        setupBox.addView(sportApiSetup)
        footballDataSetup = tv("", 13f, INK, true)
        footballDataSetup.setPadding(0, dp(9), 0, dp(9))
        footballDataSetup.setOnClickListener { configureFootballData() }
        setupBox.addView(footballDataSetup)
        footballdataIoSetup = tv("", 13f, INK, true)
        footballdataIoSetup.setPadding(0, dp(9), 0, dp(9))
        footballdataIoSetup.setOnClickListener { configureFootballdataIo() }
        setupBox.addView(footballdataIoSetup)
        setupBox.addView(tv("المصادر بمفتاح اختيارية. ESPN وTheSportsDB وOpenLigaDB كيخدمو بلا مفتاح.", 11f, MUTED), lp(WRAP, WRAP, 0, 2, 0, 4))
        root.addView(setupBox, lp(MATCH, WRAP, 0, 0, 0, 10))

        // صف التاريخ
        val dateRow = LinearLayout(this)
        dateRow.gravity = Gravity.CENTER_VERTICAL
        val prev = navBtn("›")
        val next = navBtn("‹")
        dateTv = tv("", 16f, INK, true)
        dateTv.gravity = Gravity.CENTER
        dateTv.setPadding(dp(8), dp(10), dp(8), dp(10))
        dateTv.setOnClickListener {
            cal.timeInMillis = System.currentTimeMillis()
            ApiFootballSource.clearCache()
            SportApiSource.clearCache()
            FootballdataIoSource.clearCache()
            load(false)
        }
        prev.setOnClickListener { cal.add(Calendar.DAY_OF_MONTH, -1); load(false) }
        next.setOnClickListener { cal.add(Calendar.DAY_OF_MONTH, 1); load(false) }
        dateRow.addView(prev, lp(dp(44), dp(44)))
        dateRow.addView(dateTv, LinearLayout.LayoutParams(0, WRAP, 1f))
        dateRow.addView(next, lp(dp(44), dp(44)))
        root.addView(dateRow, lp(MATCH, WRAP, 0, 0, 0, 8))

        // حالة المصادر
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        chipsRow = LinearLayout(this)
        hs.addView(chipsRow)
        root.addView(hs, lp(MATCH, WRAP, 0, 0, 0, 8))

        // اختيار الدوري: كل دوري يفتح قائمة مبارياته بشكل مستقل
        val leagueScroll = HorizontalScrollView(this)
        leagueScroll.isHorizontalScrollBarEnabled = false
        leagueRow = LinearLayout(this)
        leagueRow.orientation = LinearLayout.HORIZONTAL
        leagueScroll.addView(leagueRow)
        root.addView(leagueScroll, lp(MATCH, WRAP, 0, 0, 0, 8))

        // الفلاتر
        val fr = LinearLayout(this)
        val names = listOf("الكل", "مباشر", "قادمة", "انتهت")
        for (i in names.indices) {
            val t = tv(names[i], 13f, INK, true)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(9), 0, dp(9))
            t.setOnClickListener { filter = i; styleFilters(); render() }
            filterViews.add(t)
            fr.addView(t, lp(0, WRAP, 3, 0, 3, 0).also { it.weight = 1f })
        }
        root.addView(fr, lp(MATCH, WRAP, 0, 0, 0, 6))
        styleFilters()

        statusTv = tv("", 12f, MUTED)
        root.addView(statusTv, lp(WRAP, WRAP, 2, 0, 0, 6))

        val sv = ScrollView(this)
        listBox = LinearLayout(this)
        listBox.orientation = LinearLayout.VERTICAL
        sv.addView(listBox)
        root.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))

        setContentView(root)
        refreshSetupLabels()
        root.requestApplyInsets()
        load(false)
        handler.postDelayed(ticker, 60000)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        loadToken++
    }

    private fun navBtn(s: String): TextView {
        val t = tv(s, 22f, ACCENT, true)
        t.gravity = Gravity.CENTER
        t.background = bg(CARD, 22, LINE)
        return t
    }

    private fun styleFilters() {
        for (i in filterViews.indices) {
            val t = filterViews[i]
            if (i == filter) {
                t.background = bg(ACCENT, 20)
                t.setTextColor(Color.parseColor("#06130E"))
            } else {
                t.background = bg(CARD, 20, LINE)
                t.setTextColor(MUTED)
            }
        }
    }

    private fun saveKey(k: String, v: String) {
        val ok = settings.edit().putString(k, v).commit()
        val back = settings.getString(k, "").orEmpty()
        val msg = when {
            v.isEmpty() -> "تم مسح المفتاح"
            ok && back == v -> "تم الحفظ ✓ (…" + v.takeLast(4) + ")"
            else -> "ما تحفظش، عاود المحاولة"
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        refreshSetupLabels()
    }

    private fun refreshSetupLabels() {
        fun mark(k: String) = if (settings.getString(k, "").isNullOrBlank()) "" else "  ✓ محفوظ"
        apiFootballSetup.text = "API-Football (كل البطولات)" + mark("api_football_key")
        sportApiSetup.text = "SportAPI" + mark("sport_api_key")
        footballDataSetup.text = "football-data.org" + mark("football_data_token")
        footballdataIoSetup.text = "Footballdata.io" + mark("footballdata_io_key")
    }

    private fun configureApiFootball() {
        val input = EditText(this)
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.hint = "لصق API-Football Key هنا"
        input.setText(settings.getString("api_football_key", ""))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(tv("سجل مجاناً فـ dashboard.api-football.com وخذ المفتاح من Account ← My Access.", 13f, INK))
        box.addView(tv("الخطة المجانية: 100 طلب فاليوم. التطبيق كيدير طلب واحد لكل تحميل ويخزنو 10 دقايق.", 11f, MUTED), lp(MATCH, WRAP, 0, 6, 0, 8))
        box.addView(input, lp(MATCH, WRAP))
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("إعداد API-Football")
            .setView(box)
            .setPositiveButton("حفظ المفتاح") { _, _ ->
                val value = input.text.toString().trim()
                saveKey("api_football_key", value)
                ApiFootballSource.token = value
                ApiFootballSource.clearCache()
                load(false)
            }
            .setNeutralButton("مسح المفتاح") { _, _ ->
                settings.edit().remove("api_football_key").apply()
                ApiFootballSource.token = ""
                ApiFootballSource.clearCache()
                load(false)
            }
            .setNegativeButton("إلغاء", null)
            .setCancelable(false)
            .show()
    }

    private fun configureSportApi() {
        val input = EditText(this)
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.hint = "لصق SportAPI Key هنا"
        input.setText(settings.getString("sport_api_key", ""))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(tv("أنشئ حساباً مجانياً في sportapi.ai ثم أنشئ مفتاحاً من My Access.", 13f, INK))
        box.addView(tv("الخطة المجانية المنشورة: 1,000 طلب يومياً و7,000 شهرياً. المصدر يعيد جميع مباريات اليوم، مع تخزين مؤقت محلي لمدة 90 ثانية.", 11f, MUTED), lp(MATCH, WRAP, 0, 6, 0, 8))
        box.addView(input, lp(MATCH, WRAP))
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("إعداد SportAPI")
            .setView(box)
            .setPositiveButton("حفظ المفتاح") { _, _ ->
                val value = input.text.toString().trim()
                saveKey("sport_api_key", value)
                SportApiSource.token = value
                SportApiSource.clearCache()
                load(false)
            }
            .setNeutralButton("مسح المفتاح") { _, _ ->
                settings.edit().remove("sport_api_key").apply()
                SportApiSource.token = ""
                SportApiSource.clearCache()
                load(false)
            }
            .setNegativeButton("إلغاء", null)
            .setCancelable(false)
            .show()
    }

    private fun configureFootballData() {
        val input = EditText(this)
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.hint = "لصق API Token هنا"
        input.setText(settings.getString("football_data_token", ""))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(tv("سجل مجاناً في football-data.org وخذ Token من حسابك.", 13f, INK))
        box.addView(tv("الخطة المجانية: 12 بطولة، نتائج متأخرة، و10 طلبات في الدقيقة. يلزم اتصال الإنترنت.", 11f, MUTED), lp(MATCH, WRAP, 0, 6, 0, 8))
        box.addView(input, lp(MATCH, WRAP))
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("إعداد football-data.org")
            .setView(box)
            .setPositiveButton("حفظ الرمز") { _, _ ->
                val value = input.text.toString().trim()
                saveKey("football_data_token", value)
                FootballDataSource.token = value
                load(false)
            }
            .setNeutralButton("مسح الرمز") { _, _ ->
                settings.edit().remove("football_data_token").apply()
                FootballDataSource.token = ""
                load(false)
            }
            .setNegativeButton("إلغاء", null)
            .setCancelable(false)
            .show()
    }

    private fun configureFootballdataIo() {
        val input = EditText(this)
        input.setSingleLine(true)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.hint = "لصق Footballdata.io API Key هنا"
        input.setText(settings.getString("footballdata_io_key", ""))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(tv("استعمل المفتاح من لوحة Footballdata.io. المصادقة تتم عبر Authorization: Bearer.", 13f, INK))
        box.addView(tv("حدود الطلبات والتغطية حسب خطتك كما تظهر في لوحة تحكم Footballdata.io. التطبيق يخزن نتيجة اليوم مؤقتاً لمدة دقيقتين.", 11f, MUTED), lp(MATCH, WRAP, 0, 6, 0, 8))
        box.addView(input, lp(MATCH, WRAP))
        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("إعداد Footballdata.io")
            .setView(box)
            .setPositiveButton("حفظ المفتاح") { _, _ ->
                val value = input.text.toString().trim()
                saveKey("footballdata_io_key", value)
                FootballdataIoSource.token = value
                FootballdataIoSource.clearCache()
                load(false)
            }
            .setNeutralButton("مسح المفتاح") { _, _ ->
                settings.edit().remove("footballdata_io_key").apply()
                FootballdataIoSource.token = ""
                FootballdataIoSource.clearCache()
                load(false)
            }
            .setNegativeButton("إلغاء", null)
            .setCancelable(false)
            .show()
    }

    // ===== التحميل =====
    private fun load(silent: Boolean) {
        val token = ++loadToken
        val day = Dates.day(cal)
        dateTv.text = SimpleDateFormat("EEEE d MMMM yyyy", Locale("ar")).format(Date(day.start))
        if (!silent) {
            listBox.removeAllViews()
            chipsRow.removeAllViews()
            statusTv.text = "جاري تحميل المباريات من المصادر..."
        }
        Thread {
            FootballDataSource.token = settings.getString("football_data_token", "").orEmpty()
            FootballdataIoSource.token = settings.getString("footballdata_io_key", "").orEmpty()
            SportApiSource.token = settings.getString("sport_api_key", "").orEmpty()
            ApiFootballSource.token = settings.getString("api_football_key", "").orEmpty()
            val sources = listOf<Source>(EspnSource, ApiFootballSource, SportApiSource, SportsDbSource, OpenLigaSource, FootballDataSource, FootballdataIoSource)
            val pool = Executors.newFixedThreadPool(4)
            val futures = sources.map { s ->
                pool.submit(Callable<SrcResult> {
                    try {
                        SrcResult(s.name, s.load(day), null)
                    } catch (e: Exception) {
                        SrcResult(s.name, emptyList(), e.message ?: e.javaClass.simpleName)
                    }
                })
            }
            val res = futures.map { it.get() }
            pool.shutdown()
            val merged = Merger.merge(res.map { it.entries })
            runOnUiThread {
                if (token == loadToken) {
                    results = res
                    matches = merged
                    lastUpdate = System.currentTimeMillis()
                    render()
                    captureUpcoming(merged)
                }
            }
        }.start()
    }

    private val capturing = java.util.concurrent.atomic.AtomicBoolean(false)

    /** كيحفظ توقعات المباريات الجاية (ف 36 ساعة) ف الخلفية باش تبقى حتى بعد نهاية المباراة */
    private fun captureUpcoming(list: List<Match>) {
        if (!capturing.compareAndSet(false, true)) return
        Thread {
            try {
                val now = System.currentTimeMillis()
                var n = 0
                for (m in list) {
                    if (n >= 30) break
                    if (m.state != 0 || m.kickoff <= 0) continue
                    if (m.kickoff - now > 36L * 3600 * 1000 || m.kickoff < now - 30 * 60_000L) continue
                    if (PredStore.get(m) != null) continue
                    n++
                    val ps = try { Predictor.load(m, auto = true) } catch (e: Exception) { emptyList() }
                    if (ps.isNotEmpty()) PredStore.put(m, ps)
                }
            } catch (e: Exception) {
            } finally {
                capturing.set(false)
            }
        }.start()
    }

    // ===== العرض =====
    private fun render() {
        refreshSetupLabels()
        listBox.removeAllViews()
        chipsRow.removeAllViews()
        for (r in results) {
            val good = r.error == null
            val keyPref = when (r.name) {
                FootballDataSource.name -> "football_data_token"
                SportApiSource.name -> "sport_api_key"
                ApiFootballSource.name -> "api_football_key"
                FootballdataIoSource.name -> "footballdata_io_key"
                else -> null
            }
            val unconfigured = keyPref != null && settings.getString(keyPref, "").isNullOrBlank()
            val label = when {
                unconfigured -> "${r.name} ⚙ إعداد"
                good -> "${r.name} ✓ ${r.entries.size}"
                else -> "${r.name} ✕"
            }
            val color = if (unconfigured) ACCENT else if (good) OK else LIVE
            val t = tv(label, 11f, color, true)
            t.setPadding(dp(10), dp(5), dp(10), dp(5))
            t.background = bg(CARD, 14, color)
            if (unconfigured) t.setOnClickListener {
                when (r.name) {
                    FootballDataSource.name -> configureFootballData()
                    SportApiSource.name -> configureSportApi()
                    FootballdataIoSource.name -> configureFootballdataIo()
                    else -> configureApiFootball()
                }
            }
            else if (!good) t.setOnClickListener { Toast.makeText(this, "${r.name}: ${r.error}", Toast.LENGTH_LONG).show() }
            chipsRow.addView(t, lp(WRAP, WRAP, 0, 0, 6, 0))
        }

        leagueRow.removeAllViews()
        val leagues = matches.map { it.league.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        fun addLeagueChoice(label: String, league: String?) {
            val selected = selectedLeague == league
            val choice = tv(label, 12f, if (selected) Color.parseColor("#06130E") else INK, true)
            choice.gravity = Gravity.CENTER
            choice.setPadding(dp(14), dp(9), dp(14), dp(9))
            choice.background = bg(if (selected) ACCENT else CARD, 18, if (selected) ACCENT else LINE)
            choice.setOnClickListener {
                selectedLeague = league
                render()
            }
            leagueRow.addView(choice, lp(WRAP, WRAP, 0, 0, 6, 0))
        }
        addLeagueChoice("كل الدوريات", null)
        for (league in leagues) addLeagueChoice(league, league)

        val leagueMatches = if (selectedLeague == null) matches else matches.filter { it.league.trim() == selectedLeague }
        val shown = leagueMatches.filter {
            when (filter) {
                1 -> it.state == 1
                2 -> it.state == 0
                3 -> it.state == 2
                else -> true
            }
        }
        val hm = SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(lastUpdate))
        val leagueLabel = selectedLeague?.let { " · $it" } ?: " · كل الدوريات"
        statusTv.text = "${shown.size} مباراة$leagueLabel · آخر تحديث $hm"

        if (shown.isEmpty()) {
            val allFailed = results.isNotEmpty() && results.all { it.error != null }
            val msg = if (allFailed) "تعذر الاتصال بكل المصادر. تحقق من الإنترنت ثم اضغط على التاريخ للتحديث."
            else if (selectedLeague != null) "لا توجد مباريات لهذا الدوري في هذا التاريخ أو الفلتر."
            else "لا توجد مباريات لهذا اليوم أو هذا الفلتر."
            val t = tv(msg, 14f, MUTED)
            t.gravity = Gravity.CENTER
            listBox.addView(t, lp(MATCH, WRAP, 0, 40, 0, 0))
            return
        }

        var lastLeague: String? = null
        for (m in shown) {
            if (m.league != lastLeague) {
                val head = LinearLayout(this)
                head.gravity = Gravity.CENTER_VERTICAL
                if (m.leagueLogo.isNotBlank()) head.addView(logoView(m.leagueLogo, 22), lp(WRAP, WRAP, 0, 0, 8, 0))
                head.addView(tv(m.league, 13f, MUTED, true))
                listBox.addView(head, lp(WRAP, WRAP, 2, 8, 0, 6))
                lastLeague = m.league
            }
            listBox.addView(card(m), lp(MATCH, WRAP, 0, 0, 0, 8))
        }
    }

    /** شعار دائري صغير. كيبان placeholder رمادي حتى يتحمل الشعار */
    private fun logoView(url: String, sizeDp: Int): ImageView {
        val img = ImageView(this)
        img.scaleType = ImageView.ScaleType.FIT_CENTER
        img.adjustViewBounds = true
        val ph = GradientDrawable()
        ph.shape = GradientDrawable.OVAL
        ph.setColor(LINE)
        img.setImageDrawable(ph)
        img.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        Logos.load(url) { bmp -> img.setImageBitmap(bmp) }
        return img
    }

    /** الشعار فوق، والاسم تحتو */
    private fun teamBox(name: String, logoUrl: String, sizeDp: Int, textSize: Float): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.addView(logoView(logoUrl, sizeDp))
        val t = tv(name, textSize, INK, true)
        t.gravity = Gravity.CENTER
        t.maxLines = 2
        box.addView(t, lp(MATCH, WRAP, 0, 4, 0, 0))
        return box
    }

    private fun card(m: Match): View {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = bg(CARD, 18, if (m.state == 1) LIVE else LINE)
        c.setPadding(dp(14), dp(12), dp(14), dp(12))

        val row = LinearLayout(this)
        row.layoutDirection = View.LAYOUT_DIRECTION_LTR
        row.gravity = Gravity.CENTER_VERTICAL

        val h = teamBox(m.home, m.homeLogo, 38, 13f)
        val a = teamBox(m.away, m.awayLogo, 38, 13f)

        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.VERTICAL
        mid.gravity = Gravity.CENTER
        mid.minimumWidth = dp(76)
        val st = m.state
        val score = m.score
        val big = when {
            st == 0 -> if (m.kickoff > 0) SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(m.kickoff)) else "—"
            score != null -> "${score.first} - ${score.second}"
            else -> "؟"
        }
        val bigTv = tv(big, 21f, if (st == 1) LIVE else if (st == 0) GOLD else INK, true)
        bigTv.textDirection = View.TEXT_DIRECTION_LTR
        bigTv.gravity = Gravity.CENTER
        mid.addView(bigTv)
        mid.addView(tv(stateWord(st), 11f, if (st == 1) LIVE else MUTED, st == 1))

        row.addView(h, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(mid, lp(WRAP, WRAP, 6, 0, 6, 0))
        row.addView(a, LinearLayout.LayoutParams(0, WRAP, 1f))
        c.addView(row)

        if (m.conflict) c.addView(tv("⚠ اختلاف في النتيجة بين المصادر", 11f, LIVE, true), lp(WRAP, WRAP, 0, 2, 0, 0))

        c.setOnClickListener { showDetail(m) }
        return c
    }

    private fun stateWord(s: Int) = when (s) {
        1 -> "مباشر"
        2 -> "انتهت"
        else -> "لم تبدأ"
    }

    private fun showDetail(m: Match) {
        val sb = StringBuilder()
        sb.append(m.league).append("\n\n")
        val sc = m.score
        sb.append(if (sc != null) "${sc.first} - ${sc.second}" else "—").append("  (").append(stateWord(m.state)).append(")\n")
        if (m.conflict) sb.append("\n⚠ المصادر ما متفقاش على النتيجة. المعروضة هي الأكثر تكراراً.")

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.layoutDirection = View.LAYOUT_DIRECTION_RTL
        box.setPadding(dp(16), dp(8), dp(16), dp(8))
        val teams = LinearLayout(this)
        teams.layoutDirection = View.LAYOUT_DIRECTION_LTR
        teams.gravity = Gravity.CENTER_VERTICAL
        val sc2 = m.score
        val mid = tv(if (sc2 != null) "${sc2.first} - ${sc2.second}" else "—", 22f, INK, true)
        mid.gravity = Gravity.CENTER
        teams.addView(teamBox(m.home, m.homeLogo, 56, 13f), LinearLayout.LayoutParams(0, WRAP, 1f))
        teams.addView(mid, lp(WRAP, WRAP, 6, 0, 6, 0))
        teams.addView(teamBox(m.away, m.awayLogo, 56, 13f), LinearLayout.LayoutParams(0, WRAP, 1f))
        box.addView(teams, lp(MATCH, WRAP, 0, 0, 0, 10))
        box.addView(tv(sb.toString().trim(), 13f, INK))
        val predBox = LinearLayout(this)
        predBox.orientation = LinearLayout.VERTICAL
        box.addView(predBox, lp(MATCH, WRAP, 0, 12, 0, 0))
        val sv = ScrollView(this)
        sv.addView(box)

        val dlg = AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("${m.home} - ${m.away}")
            .setView(sv)
            .setPositiveButton("إغلاق", null)
            .show()

        run {
            predBox.addView(tv("🔮 جاري تحميل التوقعات...", 13f, MUTED))
            Thread {
                val saved = PredStore.get(m)
                var fromSaved = false
                val ps: List<Pred>
                if (saved != null && m.state >= 1) {
                    // المباراة بدات ولا سالات: كنعرضو التوقع المحفوظ من قبل
                    ps = saved.ps
                    fromSaved = true
                } else {
                    val fresh = try { Predictor.load(m) } catch (e: Exception) { emptyList() }
                    if (fresh.isNotEmpty()) {
                        if (m.state != 2) PredStore.put(m, fresh)
                        ps = fresh
                    } else if (saved != null) {
                        ps = saved.ps
                        fromSaved = true
                    } else ps = emptyList()
                }
                runOnUiThread {
                    if (!dlg.isShowing) return@runOnUiThread
                    predBox.removeAllViews()
                    val cards = Predictor.cards(ps)
                    if (cards.isEmpty()) {
                        predBox.addView(tv("🔮 ما لقينا مصدر توقعات لهاد المباراة (غالباً بطولة ما كتوفرش ترتيب ولا أرقام رهان). ممكن تضيف مفتاح API-Football من الإعدادات باش تجي توقعات لأغلب البطولات.", 13f, MUTED))
                        return@runOnUiThread
                    }
                    predBox.addView(tv("🔮 التوقعات", 15f, INK, true), lp(WRAP, WRAP, 0, 0, 0, 2))
                    val legend = tv("1 = ${m.home}  ·  X = Draw  ·  2 = ${m.away}", 11f, MUTED)
                    legend.textDirection = View.TEXT_DIRECTION_LTR
                    legend.gravity = Gravity.START
                    predBox.addView(legend, lp(MATCH, WRAP, 0, 0, 0, 8))
                    for (c in cards) predBox.addView(predCard(c), lp(MATCH, WRAP, 0, 0, 0, 8))
                    predBox.addView(tv("الأرقام كوت عادلة (100 ÷ النسبة). توقعات، ماشي ضمانة.", 11f, MUTED))
                    if (fromSaved && saved != null) {
                        val whenTxt = SimpleDateFormat("d MMM HH:mm", Locale("ar")).format(Date(saved.at))
                        predBox.addView(tv("💾 توقعات محفوظة من قبل المباراة ($whenTxt).", 11f, MUTED), lp(MATCH, WRAP, 0, 4, 0, 0))
                    } else if (m.state == 2) {
                        predBox.addView(tv("المباراة انتهت: ما كانش توقع محفوظ، هاد التوقعات محسوبة من الترتيب الحالي وممكن تختلف عن اللي كان قبل المباراة.", 11f, MUTED), lp(MATCH, WRAP, 0, 4, 0, 0))
                    }
                }
            }.start()
        }
    }

    private fun predCard(c: PCard): View {
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.layoutDirection = View.LAYOUT_DIRECTION_RTL
        card.background = bg(CARD, 16, LINE)
        card.setPadding(dp(12), dp(10), dp(12), dp(10))

        val head = LinearLayout(this)
        head.layoutDirection = View.LAYOUT_DIRECTION_RTL
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(tv(c.title, 13f, INK, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(tv(String.format(Locale.ENGLISH, "%d%%", c.pct), 15f, OK, true))
        card.addView(head)

        val line = View(this)
        line.setBackgroundColor(LINE)
        card.addView(line, lp(MATCH, dp(1), 0, 8, 0, 8))

        val row = LinearLayout(this)
        row.layoutDirection = View.LAYOUT_DIRECTION_LTR
        row.gravity = Gravity.CENTER
        for (ch in c.chips) {
            // كل شريحة كتاخد عرض متساوي، والمحتوى عمودي: الرقم فوق والتسمية تحت
            val chip = LinearLayout(this)
            chip.orientation = LinearLayout.VERTICAL
            chip.gravity = Gravity.CENTER
            chip.background = bg(Color.parseColor("#17302A"), 8)
            chip.setPadding(dp(4), dp(8), dp(4), dp(8))
            if (ch.odds != "\u2014") {
                val o = tv(ch.odds, 15f, ACCENT, true)
                o.gravity = Gravity.CENTER
                chip.addView(o)
            }
            val mk = tv(ch.market, 10f, MUTED)
            mk.gravity = Gravity.CENTER
            val pk = tv(ch.pick, 13f, ACCENT, true)
            pk.gravity = Gravity.CENTER
            chip.addView(mk)
            chip.addView(pk)
            val lpChip = LinearLayout.LayoutParams(0, WRAP, 1f)
            lpChip.setMargins(dp(4), 0, dp(4), 0)
            row.addView(chip, lpChip)
        }
        card.addView(row, lp(MATCH, WRAP))
        return card
    }
}
