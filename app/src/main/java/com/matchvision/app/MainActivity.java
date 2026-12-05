package com.matchvision.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {

    private static final String HOST = "https://v3.football.api-sports.io";
    private static final String TZ = "Africa/Casablanca";

    private static final int BG = Color.rgb(8,13,21);
    private static final int PANEL = Color.rgb(21,29,40);
    private static final int GREEN = Color.rgb(48,220,143);
    private static final int MUTED = Color.rgb(168,181,194);

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService images = Executors.newFixedThreadPool(3);

    private final Map<Integer,Stats> cache = new HashMap<>();

    private SharedPreferences prefs;
    private EditText keyInput;
    private Spinner leagueSpinner;
    private LinearLayout list;
    private TextView status,dateLabel;

    private Calendar day = Calendar.getInstance(TimeZone.getTimeZone(TZ));

    private final SimpleDateFormat dateFmt =
            new SimpleDateFormat("yyyy-MM-dd",Locale.US);

    private final String[] leagues = {
            "جميع الدوريات",
            "دوري أبطال أوروبا",
            "الدوري الإنجليزي",
            "الدوري الإسباني",
            "الدوري الإيطالي",
            "الدوري الألماني",
            "الدوري الفرنسي",
            "الدوري المغربي"
    };

    private final int[] leagueIds = {0,2,39,140,135,78,61,200};

    static class Stats {
        int n,homeN,awayN;
        double gf,ga,hgf,hga,agf,aga;

        boolean valid() {
            return n >= 5;
        }
    }

    static class Prediction {
        String pick,score,detail;
        double probability,home,draw,away,over,under;
    }

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        prefs = getSharedPreferences("mv",MODE_PRIVATE);
        dateFmt.setTimeZone(TimeZone.getTimeZone(TZ));

        buildUi();
    }

    private int dp(float v) {
        return (int)(v * getResources().getDisplayMetrics().density + .5f);
    }

    private GradientDrawable shape(int color,int radius,int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));

        if(stroke != 0) d.setStroke(dp(1),stroke);

        return d;
    }

    private TextView label(String s,int size,int color,boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);

        if(bold) t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);

        t.setPadding(dp(5),dp(4),dp(5),dp(4));
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void buildUi() {

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout page = column();
        page.setPadding(dp(16),dp(20),dp(16),dp(28));

        scroll.addView(page);
        setContentView(scroll);

        TextView brand = label("MATCH VISION",27,GREEN,true);
        brand.setGravity(Gravity.CENTER);
        page.addView(brand);

        TextView sub = label(
                "منصة تحليل وتوقع مباريات كرة القدم",
                14,Color.WHITE,false
        );

        sub.setGravity(Gravity.CENTER);
        page.addView(sub);

        LinearLayout keyPanel = column();
        keyPanel.setPadding(dp(12),dp(10),dp(12),dp(10));
        keyPanel.setBackground(shape(PANEL,16,0));

        LinearLayout.LayoutParams pp =
                new LinearLayout.LayoutParams(-1,-2);

        pp.topMargin = dp(18);
        page.addView(keyPanel,pp);

        keyPanel.addView(label(
                "إعداد مفتاح API-Football",
                16,Color.WHITE,true
        ));

        keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setTextColor(Color.WHITE);
        keyInput.setHintTextColor(MUTED);
        keyInput.setHint("ألصق مفتاح API الخاص بك هنا");
        keyInput.setText(prefs.getString("api_key",""));

        keyPanel.addView(keyInput);

        Button save = button("حفظ المفتاح");
        keyPanel.addView(save);

        save.setOnClickListener(v -> {
            String k = keyInput.getText().toString().trim();

            if(k.isEmpty()) {
                toast("أدخل مفتاح API أولاً");
                return;
            }

            prefs.edit().putString("api_key",k).apply();
            toast("تم حفظ المفتاح على الهاتف");
        });

        LinearLayout controls = column();
        controls.setPadding(dp(12),dp(10),dp(12),dp(10));
        controls.setBackground(shape(PANEL,16,0));

        LinearLayout.LayoutParams cp =
                new LinearLayout.LayoutParams(-1,-2);

        cp.topMargin = dp(12);
        page.addView(controls,cp);

        controls.addView(label("اختيار الدوري",14,MUTED,true));

        leagueSpinner = new Spinner(this);

        ArrayAdapter<String> adapter =
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        leagues
                );

        leagueSpinner.setAdapter(adapter);
        controls.addView(leagueSpinner);

        LinearLayout dates = row();

        Button prev = button("◀ السابق");
        Button next = button("التالي ▶");

        dateLabel = label("",15,Color.WHITE,true);
        dateLabel.setGravity(Gravity.CENTER);

        dates.addView(prev,new LinearLayout.LayoutParams(0,-2,1));
        dates.addView(dateLabel,new LinearLayout.LayoutParams(0,-2,2));
        dates.addView(next,new LinearLayout.LayoutParams(0,-2,1));

        controls.addView(dates);

        prev.setOnClickListener(v -> {
            day.add(Calendar.DAY_OF_MONTH,-1);
            load();
        });

        next.setOnClickListener(v -> {
            day.add(Calendar.DAY_OF_MONTH,1);
            load();
        });

        Button fetch = button("جلب المباريات وتحليلها");
        controls.addView(fetch);

        fetch.setOnClickListener(v -> load());

        status = label(
                "أدخل مفتاح API ثم اضغط جلب المباريات.",
                13,MUTED,false
        );

        status.setPadding(dp(4),dp(12),dp(4),dp(8));
        page.addView(status);

        list = column();
        page.addView(list);

        TextView disclaimer = label(
                "تنبيه: التوقعات احتمالات إحصائية وليست ضماناً للنتيجة أو نصيحة للمراهنة.",
                12,MUTED,false
        );

        disclaimer.setGravity(Gravity.CENTER);
        page.addView(disclaimer);

        updateDate();
    }

    private Button button(String s) {
        Button b = new Button(this);

        b.setText(s);
        b.setTextColor(Color.rgb(4,24,17));
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        b.setBackground(shape(GREEN,12,0));

        return b;
    }

    private void toast(String s) {
        Toast.makeText(this,s,Toast.LENGTH_LONG).show();
    }

    private void updateDate() {
        dateLabel.setText(dateFmt.format(day.getTime()));
    }

    private void load() {

        String key = keyInput.getText().toString().trim();

        if(key.isEmpty()) {
            key = prefs.getString("api_key","");
        }

        if(key.isEmpty()) {
            toast("دخل مفتاح API-Football أولاً");
            return;
        }

        prefs.edit().putString("api_key",key).apply();

        updateDate();
        list.removeAllViews();

        status.setText("جاري جلب المباريات وتحليل عينة محدودة…");

        int selected = leagueSpinner.getSelectedItemPosition();

        int league = leagueIds[
                Math.max(0,Math.min(selected,leagueIds.length-1))
        ];

        String date = dateFmt.format(day.getTime());
        final String apiKey = key;

        worker.execute(() -> {

            try {

                cache.clear();

                String path =
                        "/fixtures?date=" + date +
                        "&timezone=Africa%2FCasablanca" +
                        (league > 0
                                ? "&league=" + league +
                                  "&season=" + day.get(Calendar.YEAR)
                                : "");

                JSONObject data = new JSONObject(request(path,apiKey));
                checkApiErrors(data);

                JSONArray fixtures = data.optJSONArray("response");

                if(fixtures == null || fixtures.length() == 0) {

                    runOnUiThread(() -> {
                        status.setText("لا توجد مباريات في هذا التاريخ أو الدوري.");
                        list.removeAllViews();
                    });

                    return;
                }

                ArrayList<JSONObject> items = new ArrayList<>();
                ArrayList<Prediction> predictions = new ArrayList<>();
                ArrayList<JSONObject> homeTeams = new ArrayList<>();
                ArrayList<JSONObject> awayTeams = new ArrayList<>();

                int analyze = Math.min(fixtures.length(),12);

                for(int i=0;i<fixtures.length();i++) {

                    JSONObject f = fixtures.getJSONObject(i);
                    items.add(f);

                    JSONObject ts = f.optJSONObject("teams");

                    JSONObject h = ts == null ? null : ts.optJSONObject("home");
                    JSONObject a = ts == null ? null : ts.optJSONObject("away");

                    homeTeams.add(h == null ? new JSONObject() : h);
                    awayTeams.add(a == null ? new JSONObject() : a);

                    Prediction p = null;

                    if(i < analyze && h != null && a != null) {

                        int hid = h.optInt("id");
                        int aid = a.optInt("id");

                        if(hid > 0 && aid > 0) {

                            Stats hs = teamStats(hid,apiKey);
                            Stats as = teamStats(aid,apiKey);

                            p = predict(
                                    h.optString("name"),
                                    a.optString("name"),
                                    hs,as
                            );
                        }
                    }

                    predictions.add(p);
                }

                Prediction best = null;
                int bestIndex = -1;

                for(int i=0;i<predictions.size();i++) {

                    Prediction p = predictions.get(i);

                    if(p != null &&
                            (best == null || p.probability > best.probability)) {

                        best = p;
                        bestIndex = i;
                    }
                }

                final Prediction daily = best;
                final int dailyIndex = bestIndex;

                runOnUiThread(() ->
                        render(items,homeTeams,awayTeams,
                                predictions,daily,dailyIndex,analyze)
                );

            } catch(Exception e) {

                String msg = e.getMessage() == null
                        ? "خطأ غير معروف"
                        : e.getMessage();

                runOnUiThread(() -> {
                    status.setText("تعذر جلب البيانات: " + msg);
                    list.removeAllViews();
                });
            }
        });
    }

    private void checkApiErrors(JSONObject o) throws Exception {

        JSONObject errors = o.optJSONObject("errors");

        if(errors != null && errors.length() > 0) {
            throw new Exception(errors.toString());
        }
    }

    private String request(String path,String key) throws Exception {

        HttpURLConnection c = null;

        try {

            URL url = new URL(HOST + path);

            c = (HttpURLConnection)url.openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("x-apisports-key",key);

            int code = c.getResponseCode();

            InputStream in = (code >= 200 && code < 300)
                    ? c.getInputStream()
                    : c.getErrorStream();

            if(in == null) {
                throw new IOException("HTTP " + code);
            }

            BufferedReader r =
                    new BufferedReader(new InputStreamReader(in,"UTF-8"));

            StringBuilder out = new StringBuilder();
            String line;

            while((line = r.readLine()) != null) {
                out.append(line);
            }

            r.close();

            if(code < 200 || code >= 300) {
                throw new IOException("HTTP " + code + ": " + out);
            }

            JSONObject parsed = new JSONObject(out.toString());
            checkApiErrors(parsed);

            return out.toString();

        } finally {

            if(c != null) {
                c.disconnect();
            }
        }
    }

    private Stats teamStats(int id,String key) throws Exception {

        if(cache.containsKey(id)) {
            return cache.get(id);
        }

        JSONObject data = new JSONObject(
                request("/fixtures?team=" + id + "&last=10",key)
        );

        JSONArray arr = data.optJSONArray("response");

        Stats s = new Stats();

        double total=0,gf=0,ga=0;
        double hgf=0,hga=0,agf=0,aga=0;
        double hw=0,aw=0;

        int completed=0;

        if(arr != null) {

            for(int i=0;i<arr.length();i++) {

                JSONObject f = arr.optJSONObject(i);

                if(f == null) continue;

                JSONObject fx = f.optJSONObject("fixture");
                JSONObject st = fx == null ? null : fx.optJSONObject("status");

                String shortStatus = st == null
                        ? ""
                        : st.optString("short");

                if(!("FT".equals(shortStatus) ||
                     "AET".equals(shortStatus) ||
                     "PEN".equals(shortStatus))) {
                    continue;
                }

                JSONObject ts = f.optJSONObject("teams");
                JSONObject goals = f.optJSONObject("goals");

                if(ts == null || goals == null) continue;

                JSONObject h = ts.optJSONObject("home");
                JSONObject a = ts.optJSONObject("away");

                if(h == null || a == null) continue;

                int hg = goals.optInt("home",-1);
                int ag = goals.optInt("away",-1);

                if(hg < 0 || ag < 0) continue;

                boolean home = h.optInt("id") == id;
                boolean away = a.optInt("id") == id;

                if(!home && !away) continue;

                double w = Math.pow(.88,completed++);

                double scored = home ? hg : ag;
                double conceded = home ? ag : hg;

                gf += scored * w;
                ga += conceded * w;
                total += w;

                if(home) {

                    hgf += scored * w;
                    hga += conceded * w;
                    hw += w;
                    s.homeN++;

                } else {

                    agf += scored * w;
                    aga += conceded * w;
                    aw += w;
                    s.awayN++;
                }

                s.n++;
            }
        }

        if(total > 0) {
            s.gf = gf / total;
            s.ga = ga / total;
        }

        if(hw > 0) {
            s.hgf = hgf / hw;
            s.hga = hga / hw;
        }

        if(aw > 0) {
            s.agf = agf / aw;
            s.aga = aga / aw;
        }

        cache.put(id,s);

        return s;
    }

    private Prediction predict(String hn,String an,Stats h,Stats a) {

        if(!h.valid() || !a.valid()) {
            return null;
        }

        double ha = h.homeN >= 2
                ? .65*h.hgf + .35*h.gf
                : h.gf;

        double hd = h.homeN >= 2
                ? .65*h.hga + .35*h.ga
                : h.ga;

        double aa = a.awayN >= 2
                ? .65*a.agf + .35*a.gf
                : a.gf;

        double ad = a.awayN >= 2
                ? .65*a.aga + .35*a.ga
                : a.ga;

        double lh = clamp((ha+ad)/2*1.08,.15,4.2);
        double la = clamp((aa+hd)/2*.94,.15,4.2);

        Prediction out = new Prediction();

        double[][] grid = new double[9][9];

        double total = 0;
        double best = -1;

        int sx=0,sy=0;

        for(int x=0;x<=8;x++) {

            for(int y=0;y<=8;y++) {

                double v = pois(x,lh) * pois(y,la);

                grid[x][y] = v;
                total += v;

                if(v > best) {
                    best = v;
                    sx = x;
                    sy = y;
                }
            }
        }

        for(int x=0;x<=8;x++) {

            for(int y=0;y<=8;y++) {

                double v = grid[x][y] / total;

                if(x > y) out.home += v;
                else if(x == y) out.draw += v;
                else out.away += v;

                if(x+y >= 3) out.over += v;
            }
        }

        out.under = 1-out.over;

        double[] ps = {
                out.home,out.draw,out.away,out.over,out.under
        };

        String[] names = {
                "فوز " + hn,
                "التعادل",
                "فوز " + an,
                "أكثر من 2.5 هدف",
                "أقل من 2.5 هدف"
        };

        int k = 0;

        for(int i=1;i<ps.length;i++) {
            if(ps[i] > ps[k]) k = i;
        }

        out.probability = ps[k];
        out.pick = names[k];
        out.score = sx + " - " + sy;

        out.detail =
                "تقدير مبني على آخر " + h.n +
                " مباريات لـ" + hn +
                " وآخر " + a.n + " لـ" + an;

        return out;
    }

    private double pois(int k,double l) {

        double p = Math.exp(-l);

        for(int i=1;i<=k;i++) {
            p *= l/i;
        }

        return p;
    }

    private double clamp(double x,double a,double b) {
        return Math.max(a,Math.min(x,b));
    }

    private String pct(double p) {
        return String.format(Locale.US,"%.0f%%",p*100);
    }

    private void render(
            ArrayList<JSONObject> items,
            ArrayList<JSONObject> homes,
            ArrayList<JSONObject> aways,
            ArrayList<Prediction> ps,
            Prediction best,
            int bestIndex,
            int analyzed) {

        list.removeAllViews();

        status.setText(
                "تم جلب " + items.size() + " مباراة.\n" +
                "تم تحليل أول " + analyzed +
                " مباراة لتقليل استهلاك API."
        );

        if(best != null) {

            LinearLayout box = panel();

            box.addView(label(
                    "⭐ أفضل اختيار متاح اليوم",
                    18,GREEN,true
            ));

            box.addView(label(
                    best.pick + "  •  " + pct(best.probability),
                    19,Color.WHITE,true
            ));

            box.addView(label(
                    "النتيجة الأقرب: " + best.score,
                    15,MUTED,false
            ));

            list.addView(box);

        } else {

            LinearLayout box = panel();

            box.addView(label(
                    "لا يوجد اختيار قوي كفاية اليوم",
                    16,Color.WHITE,true
            ));

            box.addView(label(
                    "قد تكون بيانات آخر المباريات غير كافية؛ لا نفرض توقعاً عند ضعف العينة.",
                    13,MUTED,false
            ));

            list.addView(box);
        }

        for(int i=0;i<items.size();i++) {

            JSONObject f = items.get(i);

            JSONObject league = f.optJSONObject("league");
            JSONObject fixture = f.optJSONObject("fixture");

            String leagueName = league == null
                    ? ""
                    : league.optString("name");

            String time = fixture == null
                    ? ""
                    : fixture.optString("date").replace('T',' ');

            JSONObject h = homes.get(i);
            JSONObject a = aways.get(i);

            String hn = h.optString("name","الفريق المضيف");
            String an = a.optString("name","الفريق الضيف");

            LinearLayout card = panel();

            TextView lg = label(
                    leagueName + "  •  " + time,
                    12,MUTED,true
            );

            card.addView(lg);

            LinearLayout teams = row();
            teams.setGravity(Gravity.CENTER);

            ImageView hi = crest();
            ImageView ai = crest();

            loadLogo(h.optString("logo",""),hi);
            loadLogo(a.optString("logo",""),ai);

            LinearLayout homeCol = teamColumn(hi,hn);
            LinearLayout awayCol = teamColumn(ai,an);

            teams.addView(homeCol,new LinearLayout.LayoutParams(0,-2,1));

            TextView vs = label("VS",16,GREEN,true);
            vs.setGravity(Gravity.CENTER);

            teams.addView(vs,new LinearLayout.LayoutParams(dp(40),-2));

            teams.addView(awayCol,new LinearLayout.LayoutParams(0,-2,1));

            card.addView(teams);

            Prediction p = ps.get(i);

            if(p != null) {

                TextView pick = label(
                        "BEST PICK  •  " + p.pick,
                        16,GREEN,true
                );

                card.addView(pick);

                card.addView(label(
                        "فوز المضيف " + pct(p.home) +
                        "   |   تعادل " + pct(p.draw) +
                        "   |   فوز الضيف " + pct(p.away),
                        13,Color.WHITE,false
                ));

                card.addView(label(
                        "أكثر 2.5: " + pct(p.over) +
                        "   |   أقل 2.5: " + pct(p.under),
                        13,Color.WHITE,false
                ));

                card.addView(label(
                        "النتيجة المتوقعة: " + p.score +
                        "   •   احتمال الاختيار: " + pct(p.probability),
                        14,Color.WHITE,true
                ));

                card.addView(label(
                        p.detail,11,MUTED,false
                ));

            } else {

                card.addView(label(
                        i >= analyzed
                                ? "تم عرض المباراة دون تحليل لتقليل استهلاك API."
                                : "التوقع غير متاح: نحتاج عينة مكتملة كافية للفريقين.",
                        13,MUTED,false
                ));
            }

            list.addView(card);
        }
    }

    private LinearLayout panel() {

        LinearLayout l = column();

        l.setPadding(dp(12),dp(10),dp(12),dp(10));
        l.setBackground(shape(PANEL,16,0));

        return l;
    }

    private ImageView crest() {

        ImageView v = new ImageView(this);

        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageResource(android.R.drawable.ic_menu_gallery);

        v.setLayoutParams(
                new LinearLayout.LayoutParams(dp(48),dp(48))
        );

        return v;
    }

    private LinearLayout teamColumn(ImageView logo,String name) {

        LinearLayout c = column();
        c.setGravity(Gravity.CENTER);

        c.addView(logo);

        TextView t = label(name,13,Color.WHITE,true);

        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);

        c.addView(t);

        return c;
    }

    private void loadLogo(String url,ImageView target) {

        if(url == null || url.isEmpty()) return;

        images.execute(() -> {

            try {

                HttpURLConnection c =
                        (HttpURLConnection)new URL(url).openConnection();

                c.setConnectTimeout(7000);
                c.setReadTimeout(7000);
                c.setInstanceFollowRedirects(true);

                InputStream in = c.getInputStream();

                android.graphics.Bitmap bmp =
                        android.graphics.BitmapFactory.decodeStream(in);

                in.close();
                c.disconnect();

                if(bmp != null) {
                    runOnUiThread(() -> target.setImageBitmap(bmp));
                }

            } catch(Exception ignored) {
            }
        });
    }

    @Override
    protected void onDestroy() {

        super.onDestroy();

        worker.shutdownNow();
        images.shutdownNow();
    }
}
