package jp.cranberry.meishi;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final int REQ_CAM = 21, REQ_PICK = 22, MAX_PX = 1600;
    private static final int INK = 0xFF152033, MUTED = 0xFF5D6A7E, BG = 0xFFF4F1F2, ACCENT = 0xFFB5123D,
            WARN_BG = 0xFFFFF3CD, WARN = 0xFF8A6100, BAD = 0xFFC9342B;
    private static final String[] SCENES = {"営業訪問", "担当者会議", "カンファレンス", "研修・勉強会", "来所", "その他"};
    private static final Map<String, String> FIELDS = new LinkedHashMap<>();
    private static final Map<String, String> JFIELDS = new LinkedHashMap<>();
    private static final Map<String, String> HFIELDS = new LinkedHashMap<>();
    private static final String[] HTYPES = {"選択してください", "介護保険被保険者証", "介護保険負担割合証", "医療保険証", "公費受給者証", "限度額適用認定証", "その他"};

    static {
        JFIELDS.put("patient", "利用者名");
        JFIELDS.put("limit", "自己負担上限月額");
        JFIELDS.put("month", "利用月");
        JFIELDS.put("cumulative", "当月の累積額");
        JFIELDS.put("reached", "上限到達（済／未）");
        JFIELDS.put("reachedDate", "上限到達日");
        JFIELDS.put("ours", "当ステーションの記載");
        JFIELDS.put("details", "明細");
        HFIELDS.put("patient", "利用者名（証の氏名）");
        HFIELDS.put("insurer", "保険者番号・公費負担者番号");
        HFIELDS.put("number", "記号・番号（被保険者番号・受給者番号）");
        HFIELDS.put("ratio", "負担割合");
        HFIELDS.put("level", "要介護度・区分");
        HFIELDS.put("validFrom", "有効開始日");
        HFIELDS.put("validTo", "有効期限");
        HFIELDS.put("other", "その他の記載");
        FIELDS.put("name", "氏名");
        FIELDS.put("kana", "ふりがな");
        FIELDS.put("company", "会社・事業所名");
        FIELDS.put("department", "部署");
        FIELDS.put("title", "役職");
        FIELDS.put("tel", "電話");
        FIELDS.put("mobile", "携帯");
        FIELDS.put("fax", "FAX");
        FIELDS.put("email", "メール");
        FIELDS.put("zip", "郵便番号");
        FIELDS.put("address", "住所");
        FIELDS.put("url", "URL");
    }

    private SharedPreferences prefs;
    private LinearLayout box;
    private ScrollView sv;
    private TextView msg;
    private String imageB64, imageBackB64;
    private Bitmap preview, previewBack, lastBitmap;
    private boolean shootingBack;
    private boolean busy;
    private final Map<String, EditText> edits = new LinkedHashMap<>();
    private EditText memoEdit;
    private CheckBox greetBox;
    private Spinner kindSpinner;
    private Spinner typeSpinner;
    private JSONObject jHidden = new JSONObject();
    private static final String[] KINDS = {"選択してください", "指定難病", "小児慢性", "自立支援医療（精神通院）", "特定疾患"};
    private String lastGreet = "";
    private String patient = "";
    private String jmonth = "";
    private volatile boolean cancelWait;
    private boolean queued;
    /** 戻るボタンの動き：0=ホーム（アプリを閉じる） 1=確認してホームへ 2=そのままホームへ 3=初回設定（アプリを閉じる） */
    private int backMode;
    /** 登録の送信中など、戻るボタンを受け付けない間 */
    private boolean noBack;
    /** 取り違えチェック・前回比較を済ませた利用者名 */
    private String checkedName = "";

    private boolean jogen() {
        return "jogen".equals(prefs.getString("mode", "card"));
    }

    private boolean hoken() {
        return "hoken".equals(prefs.getString("mode", "card"));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("meishi", Context.MODE_PRIVATE);
        sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        box.setPadding(p, p, p, p);
        sv.addView(box, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        if (b != null) {
            patient = b.getString("patient", "");
            jmonth = b.getString("jmonth", "");
        }
        if (prefs.getString("name", "").isEmpty() || prefs.getString("token", "").isEmpty()) showSetup();
        else showHome();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("patient", patient);
        out.putString("jmonth", jmonth);
    }

    @Override
    public void onBackPressed() {
        if (noBack) return;
        if (backMode == 0 || backMode == 3) {
            super.onBackPressed();
            return;
        }
        if (backMode == 2) {
            showHome();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setMessage("最初の画面に戻りますか？\n撮影した画像や入力中の内容は消えます。")
                .setPositiveButton("最初に戻る", (d, w) -> {
                    cancelWait = true;
                    busy = false;
                    showHome();
                })
                .setNegativeButton("このまま続ける", null)
                .show();
    }

    private boolean updateAsked;

    @Override
    protected void onResume() {
        super.onResume();
        if (!updateAsked) checkUpdateDialog();
        sendHello();
        flushOutbox();
    }

    /** 送信待ちがあれば送る */
    private void flushOutbox() {
        if (Api.Outbox.count(this) == 0) return;
        Api.Outbox.schedule(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int[] r = Api.Outbox.flush(getApplicationContext());
                if (r[0] > 0) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            android.widget.Toast.makeText(MainActivity.this, "送信待ちの" + r[0] + "件を登録しました", android.widget.Toast.LENGTH_LONG).show();
                            if (!busy && backMode == 0 && !contacts() && !jogen()) showHome();
                        }
                    });
                }
            }
        }).start();
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private boolean helloSent;

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** 起動したことを台帳の「利用状況」に知らせる（名前・アプリの版・端末のみ）。 */
    private void sendHello() {
        if (helloSent) return;
        final String n = prefs.getString("name", "");
        if (n.isEmpty() || prefs.getString("token", "").isEmpty()) return;
        helloSent = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = base("hello");
                    o.put("name", n);
                    o.put("vn", versionName());
                    o.put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
                    Api.post(o);
                } catch (Exception ignored) {
                }
            }
        }).start();
    }

    /** 新しい版があれば、どの画面にいても更新を案内する（初回設定の画面でも更新できるように）。 */
    private void checkUpdateDialog() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] v = Updater.latest();
                if (v == null) return;
                long code;
                try {
                    code = Long.parseLong(v[0]);
                } catch (Exception e) {
                    return;
                }
                if (code <= Updater.currentCode(MainActivity.this)) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || updateAsked) return;
                        updateAsked = true;
                        new android.app.AlertDialog.Builder(MainActivity.this)
                                .setTitle("新しいバージョンがあります")
                                .setMessage("バージョン " + v[1] + " に更新できます。今すぐ更新しますか？")
                                .setPositiveButton("更新する", new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        updateAsked = false;
                                        Updater.start(MainActivity.this);
                                    }
                                })
                                .setNegativeButton("あとで", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    // ---------- 部品 ----------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView tv(String s, int sp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = dp(top);
        return l;
    }

    private Button btn(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(17);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.WHITE : ACCENT);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(primary ? ACCENT : Color.WHITE);
        if (!primary) g.setStroke(dp(2), ACCENT);
        b.setBackground(g);
        b.setPadding(dp(12), dp(14), dp(12), dp(14));
        return b;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(Color.WHITE);
        c.setBackground(g);
        c.setPadding(dp(14), dp(12), dp(14), dp(14));
        box.addView(c, lp(12));
        return c;
    }

    /** 利用者名の入力欄（過去に登録した利用者名を候補に出す） */
    private EditText patientField() {
        final AutoCompleteTextView e = new AutoCompleteTextView(this);
        e.setText(patient);
        e.setHint("例：佐倉　花子");
        e.setTextSize(17);
        e.setTextColor(INK);
        e.setSingleLine(true);
        e.setThreshold(1);
        String saved = prefs.getString("jnames", "");
        if (!saved.isEmpty()) e.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, saved.split("\n")));
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject r = Api.post(base("jogenNames"));
                    JSONArray a = r.optJSONArray("names");
                    if (a == null) return;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < a.length(); i++) {
                        if (i > 0) sb.append("\n");
                        sb.append(a.optString(i));
                    }
                    final String joined = sb.toString();
                    prefs.edit().putString("jnames", joined).apply();
                    if (joined.isEmpty()) return;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            e.setAdapter(new ArrayAdapter<>(MainActivity.this, android.R.layout.simple_dropdown_item_1line, joined.split("\n")));
                        }
                    });
                } catch (Exception ignored) {
                }
            }
        }).start();
        return e;
    }

    private EditText edit(String value, String hint) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(17);
        e.setTextColor(INK);
        e.setSingleLine(true);
        return e;
    }

    private void label(LinearLayout parent, String s) {
        parent.addView(tv(s, 13, false, MUTED), lp(8));
    }

    private void reset(String title) {
        box.removeAllViews();
        edits.clear();
        backMode = 1;
        box.addView(tv(title, 22, true, INK));
        sv.scrollTo(0, 0);
    }

    private void addMsg() {
        msg = tv("", 15, false, BAD);
        msg.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(msg, lp(12));
    }

    private void say(final String s, final int color) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (msg == null) return;
                msg.setText(s);
                msg.setTextColor(color);
            }
        });
    }

    private JSONObject base(String action) throws Exception {
        JSONObject o = new JSONObject();
        o.put("action", action);
        o.put("token", prefs.getString("token", ""));
        return o;
    }

    // ---------- 初回設定 ----------
    private void showSetup() {
        reset("名刺登録の設定");
        backMode = 3;
        LinearLayout c = card();
        label(c, "あなたの名前（登録者として台帳に記録されます）");
        final EditText name = edit(prefs.getString("name", ""), "例：山野");
        c.addView(name);
        label(c, "合言葉（事務から案内されたもの）");
        final EditText token = edit(prefs.getString("token", ""), "合言葉");
        token.setInputType(InputType.TYPE_CLASS_TEXT); // 日本語の合言葉も入力できるようにする
        c.addView(token);
        final Button ok = btn("保存して始める", true);
        box.addView(ok, lp(16));
        addMsg();
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String n = name.getText().toString().trim();
                final String t = token.getText().toString().trim();
                if (n.isEmpty() || t.isEmpty()) {
                    say("名前と合言葉を入力してください", BAD);
                    return;
                }
                ok.setEnabled(false);
                say("確認しています…", MUTED);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        JSONObject r;
                        try {
                            JSONObject o = new JSONObject();
                            o.put("action", "ping");
                            o.put("token", t);
                            o.put("name", n);
                            o.put("vn", versionName());
                            o.put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
                            r = Api.post(o);
                        } catch (Exception e) {
                            r = new JSONObject();
                        }
                        final boolean good = r.optBoolean("ok");
                        final String err = r.optString("error", "確認できませんでした");
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (good) {
                                    prefs.edit().putString("name", n).putString("token", t).apply();
                                    showHome();
                                } else {
                                    ok.setEnabled(true);
                                    say(err, BAD);
                                }
                            }
                        });
                    }
                }).start();
            }
        });
    }

    // ---------- ホーム ----------
    private boolean contacts() {
        return "contacts".equals(prefs.getString("mode", "card"));
    }

    /** 上部のタブ（上限管理表／保険証等／名刺／連絡先） */
    private void addTabs() {
        final String cur = prefs.getString("mode", "card");
        final String[][] t = {{"jogen", "上限管理表"}, {"hoken", "保険証等"}, {"card", "名刺"}, {"contacts", "連絡先"}};
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < t.length; i++) {
            final String mode = t[i][0];
            Button b = btn(t[i][1], mode.equals(cur));
            b.setTextSize(13);
            b.setPadding(dp(2), b.getPaddingTop(), dp(2), b.getPaddingBottom());
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            l.setMargins(i == 0 ? 0 : dp(3), 0, i == t.length - 1 ? 0 : dp(3), 0);
            tabs.addView(b, l);
            b.setOnClickListener(v -> {
                prefs.edit().putString("mode", mode).apply();
                showHome();
            });
        }
        box.addView(tabs, lp(10));
    }

    // ---------- 連絡先 ----------
    private JSONArray contactList = new JSONArray();

    private void showContacts() {
        reset("連絡先");
        backMode = 0;
        addTabs();
        final EditText q = edit("", "会社名・氏名・地域・電話番号で検索");
        box.addView(q, lp(8));
        final CheckBox mine = new CheckBox(this);
        mine.setText("自分が登録した分だけ");
        mine.setTextSize(14);
        mine.setTextColor(INK);
        box.addView(mine, lp(2));
        final TextView status = tv("", 13, false, MUTED);
        box.addView(status, lp(4));
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list, lp(4));
        addMsg();
        try {
            String cached = prefs.getString("contacts", "");
            if (!cached.isEmpty()) contactList = new JSONArray(cached);
        } catch (Exception ignored) {
        }
        final Runnable render = () -> renderContacts(list, q.getText().toString(), mine.isChecked(), status);
        q.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void onTextChanged(CharSequence a, int b, int c, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                render.run();
            }
        });
        mine.setOnCheckedChangeListener((v, c) -> render.run());
        render.run();
        new Thread(() -> {
            try {
                JSONObject r = Api.post(base("contacts"));
                final JSONArray a = r.optJSONArray("list");
                if (a != null) {
                    String at = new java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.JAPAN).format(new java.util.Date());
                    prefs.edit().putString("contacts", a.toString()).putString("contactsAt", at).apply();
                    runOnUiThread(() -> {
                        contactList = a;
                        render.run();
                    });
                    return;
                }
            } catch (Exception ignored) {
            }
            say("最新の一覧を取得できませんでした（スマホに保存済みの一覧を表示しています）", WARN);
        }).start();
    }

    private static String norm(String s) {
        return s == null ? "" : s.replaceAll("[\\s　\\-－ー‐()（）]", "").toLowerCase();
    }

    private void renderContacts(LinearLayout list, String query, boolean mineOnly, TextView status) {
        list.removeAllViews();
        String[] words = query.trim().isEmpty() ? new String[0] : query.trim().split("[\\s　]+");
        String me = prefs.getString("name", "");
        int hit = 0;
        // 同じ会社・事業所の名刺は1枚のカードにまとめる
        java.util.LinkedHashMap<String, java.util.ArrayList<JSONObject>> groups = new java.util.LinkedHashMap<>();
        for (int i = 0; i < contactList.length(); i++) {
            JSONObject c = contactList.optJSONObject(i);
            if (c == null) continue;
            if (mineOnly && !c.optString("by").equals(me)) continue;
            String all = norm(c.optString("n") + c.optString("k") + c.optString("c") + c.optString("dp") + c.optString("t")
                    + c.optString("tel") + c.optString("mb") + c.optString("ad") + c.optString("m") + c.optString("by"));
            boolean ok = true;
            for (String w : words) if (!all.contains(norm(w))) { ok = false; break; }
            if (!ok) continue;
            hit++;
            String key = norm(c.optString("c"));
            if (key.isEmpty()) key = "#" + i;
            java.util.ArrayList<JSONObject> g = groups.get(key);
            if (g == null) {
                g = new java.util.ArrayList<>();
                groups.put(key, g);
            }
            g.add(c);
        }
        int shown = 0;
        for (java.util.ArrayList<JSONObject> g : groups.values()) {
            if (shown >= 50) break;
            shown++;
            list.addView(contactCard(g), lp(10));
        }
        String at = prefs.getString("contactsAt", "");
        status.setText(hit + "件・" + groups.size() + "事業所" + (groups.size() > 50 ? "（先頭50事業所を表示。検索語を足して絞り込んでください）" : "")
                + (at.isEmpty() ? "" : "　一覧の更新：" + at));
    }

    private View contactCard(java.util.ArrayList<JSONObject> group) {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(12));
        g.setColor(Color.WHITE);
        v.setBackground(g);
        v.setPadding(dp(14), dp(10), dp(14), dp(12));
        String comp = group.get(0).optString("c");
        if (!comp.isEmpty()) v.addView(tv(comp + (group.size() > 1 ? "（" + group.size() + "名）" : ""), 17, true, INK));
        java.util.HashSet<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < group.size(); i++) {
            JSONObject c = group.get(i);
            if (i > 0) {
                View line = new View(this);
                line.setBackgroundColor(0xFFE6E0E2);
                LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                ll.topMargin = dp(12);
                ll.bottomMargin = dp(8);
                v.addView(line, ll);
            }
            String who = (c.optString("n") + "　" + c.optString("dp") + "　" + c.optString("t")).trim().replaceAll("　+", "　");
            if (!who.isEmpty()) v.addView(tv(who, 15, group.size() > 1, INK));
            addAction(v, "電話", c.optString("tel"), "tel", seen);
            addAction(v, "携帯", c.optString("mb"), "tel", seen);
            if (!c.optString("fx").isEmpty() && seen.add("fax:" + norm(c.optString("fx")))) v.addView(tv("FAX　" + c.optString("fx"), 14, false, MUTED), lp(4));
            addAction(v, "メール", c.optString("em"), "mail", seen);
            String ad = (c.optString("zp").isEmpty() ? "" : "〒" + c.optString("zp") + " ") + c.optString("ad");
            addAction(v, "住所", ad.trim(), "map", seen);
            if (!c.optString("m").isEmpty()) v.addView(tv("メモ：" + c.optString("m"), 13, false, MUTED), lp(6));
            v.addView(tv("登録：" + c.optString("by") + "　" + c.optString("d") + (c.optString("sc").isEmpty() ? "" : "（" + c.optString("sc") + "）"), 12, false, MUTED), lp(6));
        }
        return v;
    }

    /** 電話・メール・住所のボタン行。同じカード内で同じ番号・住所は1回だけ出す。 */
    private void addAction(LinearLayout v, String label, final String value, final String kind, java.util.Set<String> seen) {
        if (value == null || value.trim().isEmpty()) return;
        if (!seen.add(kind + ":" + norm(value))) return;
        String icon = "tel".equals(kind) ? "📞" : "mail".equals(kind) ? "✉️" : "🗺️";
        String hint = "tel".equals(kind) ? "電話する ›" : "mail".equals(kind) ? "メールを書く ›" : "地図・ナビ ›";
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(0xFFFBEFF2);
        bg.setStroke(dp(1), 0xFFEBC3CE);
        row.setBackground(bg);
        TextView ic = tv(icon, 22, false, INK);
        row.addView(ic, new LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.addView(tv(label, 12, false, MUTED));
        mid.addView(tv(value, 16, true, INK));
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView h = tv(hint, 13, true, ACCENT);
        h.setPadding(dp(6), 0, 0, 0);
        row.addView(h);
        row.setOnClickListener(x -> {
            try {
                Intent it;
                if ("tel".equals(kind)) it = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + value.replaceAll("[^0-9+]", "")));
                else if ("mail".equals(kind)) it = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + value.trim()));
                else it = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(value.replaceAll("^〒[0-9\\-]+\\s*", ""))));
                startActivity(it);
            } catch (Exception e) {
                say("開けるアプリが見つかりません", BAD);
            }
        });
        v.addView(row, lp(6));
    }

    private void showHome() {
        if (contacts()) {
            showContacts();
            return;
        }
        final boolean jg = jogen();
        final boolean hk = hoken();
        reset(jg ? "上限管理表の登録" : hk ? "保険証等の登録" : "名刺登録");
        backMode = 0;
        addTabs();
        imageB64 = null;
        preview = null;
        imageBackB64 = null;
        previewBack = null;
        shootingBack = false;
        LinearLayout c = card();
        c.addView(tv("登録者：" + prefs.getString("name", ""), 16, true, INK));
        TextView change = tv("名前・合言葉を変更する", 14, false, ACCENT);
        change.setPadding(0, dp(6), 0, 0);
        change.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        c.addView(change);
        TextView swap = tv("使用者を変更する（このスマホを別のスタッフが使うとき）", 14, false, ACCENT);
        swap.setPadding(0, dp(8), 0, 0);
        swap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChangeUser();
            }
        });
        c.addView(swap);
        final EditText pe = jg ? patientField() : null;
        final String[] months = new String[8];
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.add(java.util.Calendar.MONTH, 1);
        for (int i = 0; i < 8; i++) {
            months[i] = cal.get(java.util.Calendar.YEAR) + "年" + (cal.get(java.util.Calendar.MONTH) + 1) + "月";
            cal.add(java.util.Calendar.MONTH, -1);
        }
        final Spinner ms = jg ? new Spinner(this) : null;
        if (jg) {
            label(c, "利用者名（必須）");
            c.addView(pe);
            label(c, "利用月");
            ms.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, months));
            int mi = java.util.Arrays.asList(months).indexOf(jmonth);
            ms.setSelection(mi >= 0 ? mi : 1);
            c.addView(ms);
        }
        if (!jg && !hk) label(c, "取得場面");
        final Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SCENES);
        sp.setAdapter(ad);
        int last = prefs.getInt("scene", 0);
        if (last >= 0 && last < SCENES.length) sp.setSelection(last);
        sp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                prefs.edit().putInt("scene", pos).apply();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        if (!jg && !hk) c.addView(sp);

        Button cam = btn(jg ? "上限管理表を撮影する" : hk ? "保険証等を撮影する" : "名刺を撮影する", true);
        cam.setTextSize(20);
        box.addView(cam, lp(20));
        cam.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (jg && !takePatient(pe, ms)) return;
                openCamera();
            }
        });
        Button pick = btn("撮影済みの画像から選ぶ", false);
        box.addView(pick, lp(12));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (jg && !takePatient(pe, ms)) return;
                Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                it.setType("image/*");
                try {
                    startActivityForResult(it, REQ_PICK);
                } catch (Exception e) {
                    say("画像を選ぶアプリが見つかりません", BAD);
                }
            }
        });
        box.addView(tv(jg ? "当月の記載があるページを、明るい場所で真上から、文字がはっきり読めるように撮ってください。"
                : hk ? "介護保険証・負担割合証・医療保険証・公費受給者証・限度額認定証などを1枚ずつ登録します。机に置いて真上から、光が反射しないように撮ってください。利用者名は証から読み取ります。"
                : "名刺は明るい場所で、机に置いて真上から撮るときれいに読み取れます。", 14, false, MUTED), lp(14));
        int wait = Api.Outbox.count(this), ng = Api.Outbox.failedCount(this);
        if (wait > 0) box.addView(tv("送信待ち " + wait + "件（回線がつながると自動で登録します）", 15, true, WARN), lp(14));
        if (ng > 0) {
            TextView f = tv("登録できなかったもの " + ng + "件　→ ここを押して再送", 15, true, BAD);
            f.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Api.Outbox.retryFailed(MainActivity.this);
                    flushOutbox();
                    showHome();
                }
            });
            box.addView(f, lp(10));
        }
        addMsg();
    }

    /** 使用者の変更：登録者の名前を空にして入れ直してもらう（合言葉はそのまま） */
    private void showChangeUser() {
        reset("使用者の変更");
        backMode = 2;
        final String cur = prefs.getString("name", "");
        LinearLayout c = card();
        c.addView(tv("現在の使用者：" + cur, 17, true, INK));
        c.addView(tv("このスマホを別のスタッフが使うときに変更してください。変更すると登録者の名前を入れ直します（合言葉はそのまま使えます）。", 15, false, INK));
        int wait = Api.Outbox.count(this), ng = Api.Outbox.failedCount(this);
        if (wait > 0 || ng > 0) {
            StringBuilder sb = new StringBuilder();
            if (wait > 0) sb.append("送信待ちが ").append(wait).append("件 あります。");
            if (ng > 0) sb.append("登録できなかったものが ").append(ng).append("件 あります。");
            sb.append("\nこれらは前の使用者（").append(cur).append("）の名前のまま送られます。回線がつながる場所で送信が終わってから変更するのがおすすめです。");
            TextView w = tv(sb.toString(), 15, true, BAD);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(8));
            g.setColor(WARN_BG);
            w.setBackground(g);
            w.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.addView(w, lp(12));
        }
        Button ok = btn("変更して名前を入れ直す", true);
        box.addView(ok, lp(16));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().remove("name").apply();
                showSetup();
            }
        });
        Button cancel = btn("やめる", false);
        box.addView(cancel, lp(10));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
            }
        });
        addMsg();
    }

    private boolean takePatient(EditText pe, Spinner ms) {
        String p = pe == null ? "" : pe.getText().toString().trim();
        if (p.isEmpty()) {
            say("先に利用者名を入力してください", BAD);
            return false;
        }
        patient = p;
        jmonth = ms == null || ms.getSelectedItem() == null ? "" : ms.getSelectedItem().toString();
        return true;
    }

    private void openCamera() {
        Uri u = PhotoProvider.uri();
        File f = PhotoProvider.file(this);
        if (f.exists()) f.delete();
        Intent it = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        it.putExtra(MediaStore.EXTRA_OUTPUT, u);
        it.setClipData(ClipData.newRawUri("", u));
        it.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(it, REQ_CAM);
        } catch (Exception e) {
            say("カメラを起動できませんでした", BAD);
        }
    }

    private void checkUpdate() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] v = Updater.latest();
                if (v == null) return;
                long code;
                try {
                    code = Long.parseLong(v[0]);
                } catch (Exception e) {
                    return;
                }
                if (code <= Updater.currentCode(MainActivity.this)) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (imageB64 != null) return;
                        LinearLayout c = card();
                        c.addView(tv("新しいバージョン " + v[1] + " があります", 15, true, INK));
                        Button u = btn("更新する", true);
                        c.addView(u, lp(8));
                        u.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                Updater.start(MainActivity.this);
                            }
                        });
                    }
                });
            }
        }).start();
    }

    // ---------- 撮影結果 ----------
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK) {
            if (shootingBack) shootingBack = false;
            return;
        }
        if (msg == null) showHome();
        try {
            byte[] raw;
            if (req == REQ_CAM) {
                File f = PhotoProvider.file(this);
                if (f.exists() && f.length() > 0) {
                    raw = readAll(new FileInputStream(f));
                } else if (data != null && data.getExtras() != null && data.getExtras().get("data") instanceof Bitmap) {
                    // 保存先を無視して縮小画像だけを返すカメラアプリ向け
                    ByteArrayOutputStream t = new ByteArrayOutputStream();
                    ((Bitmap) data.getExtras().get("data")).compress(Bitmap.CompressFormat.JPEG, 95, t);
                    raw = t.toByteArray();
                } else {
                    say("撮影画像を受け取れませんでした。「撮影済みの画像から選ぶ」をお試しください。", BAD);
                    return;
                }
            } else if (req == REQ_PICK && data != null && data.getData() != null) {
                raw = readAll(getContentResolver().openInputStream(data.getData()));
            } else {
                return;
            }
            prepare(raw);
        } catch (Exception e) {
            say("画像を読み込めませんでした。もう一度撮影してください。", BAD);
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    /** 撮影・選択した画像を受け取る。表面なら裏面の撮影を案内し、裏面なら読み取りに送る。 */
    private void prepare(byte[] raw) throws Exception {
        if (jogen() && patient.isEmpty()) {
            showHome();
            say("利用者名を入力してから、もう一度撮影してください", BAD);
            return;
        }
        String b64 = encode(raw);
        if (shootingBack && imageB64 == null) shootingBack = false;
        if (shootingBack) {
            shootingBack = false;
            imageBackB64 = b64;
            previewBack = lastBitmap;
            extract();
        } else {
            imageB64 = b64;
            preview = lastBitmap;
            imageBackB64 = null;
            previewBack = null;
            showSideChoice();
        }
    }

    /** 縮小・向き補正してJPEGのbase64にする。 */
    private String encode(byte[] raw) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
        int s = 1;
        final int maxPx = jogen() || hoken() ? 2200 : MAX_PX;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= maxPx) s *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = s;
        Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length, o2);
        if (bm == null) throw new Exception("decode");
        int rot = 0;
        try {
            ExifInterface ex = new ExifInterface(new ByteArrayInputStream(raw));
            int ori = ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (ori == ExifInterface.ORIENTATION_ROTATE_90) rot = 90;
            else if (ori == ExifInterface.ORIENTATION_ROTATE_180) rot = 180;
            else if (ori == ExifInterface.ORIENTATION_ROTATE_270) rot = 270;
        } catch (Exception ignored) {
        }
        float sc = Math.min(1f, (float) maxPx / Math.max(bm.getWidth(), bm.getHeight()));
        Matrix m = new Matrix();
        m.postScale(sc, sc);
        if (rot != 0) m.postRotate(rot);
        Bitmap out = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
        ByteArrayOutputStream jo = new ByteArrayOutputStream();
        out.compress(Bitmap.CompressFormat.JPEG, 85, jo);
        lastBitmap = out;
        return Base64.encodeToString(jo.toByteArray(), Base64.NO_WRAP);
    }

    // ---------- 裏面の確認 ----------
    private void showSideChoice() {
        final boolean jg = jogen();
        reset(jg ? "続きのページはありますか？" : "裏面はありますか？");
        box.addView(tv(jg ? "受給者番号などが載っている面と当月の記載がある面が別のときは、もう1枚撮影してください。"
                : hoken() ? "裏面に記載（住所変更・認定内容・有効期限の延長など）がある証は、裏面も撮影してください。"
                : "裏面に情報（英語表記・携帯番号・別の住所など）がある名刺は、裏面も撮影してください。", 14, false, MUTED), lp(6));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(preview);
        iv.setAdjustViewBounds(true);
        box.addView(iv, lp(10));
        Button back = btn(jg ? "もう1枚撮影する" : "裏面も撮影する", true);
        box.addView(back, lp(16));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shootingBack = true;
                openCamera();
            }
        });
        Button pickBack = btn(jg ? "もう1枚を撮影済みの画像から選ぶ" : "裏面を撮影済みの画像から選ぶ", false);
        box.addView(pickBack, lp(10));
        pickBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shootingBack = true;
                Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                it.setType("image/*");
                try {
                    startActivityForResult(it, REQ_PICK);
                } catch (Exception e) {
                    shootingBack = false;
                    say("画像を選ぶアプリが見つかりません", BAD);
                }
            }
        });
        Button frontOnly = btn(jg ? "この1枚で読み取る" : "表面だけで読み取る", false);
        box.addView(frontOnly, lp(10));
        frontOnly.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                extract();
            }
        });
        addMsg();
    }

    private void extract() {
        if (busy) return;
        busy = true;
        reset("読み取り中");
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(preview);
        iv.setAdjustViewBounds(true);
        box.addView(iv, lp(12));
        addBackPreview();
        addMsg();
        Button stop = btn("やめて最初に戻る", false);
        box.addView(stop, lp(12));
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelWait = true;
                busy = false;
                showHome();
            }
        });
        cancelWait = false;
        final String reading = jogen() ? "上限管理表を読み取っています（20秒ほどかかります）" : hoken() ? "保険証等を読み取っています（15秒ほどかかります）" : "名刺を読み取っています（10秒ほどかかります）";
        say(reading, MUTED);
        new Thread(new Runnable() {
            @Override
            public void run() {
                JSONObject r;
                try {
                    JSONObject o = base(jogen() ? "jogenExtract" : hoken() ? "hokenExtract" : "extract");
                    o.put("patient", patient);
                    o.put("month", jmonth);
                    o.put("image", imageB64);
                    if (imageBackB64 != null) o.put("imageBack", imageBackB64);
                    o.put("mime", "image/jpeg");
                    while (true) {
                        if (cancelWait) return;
                        if (!Api.online(MainActivity.this)) {
                            say("回線がつながっていません。つながると自動で読み取りを再開します。", WARN);
                            sleepQuiet(3000);
                            continue;
                        }
                        say(reading, MUTED);
                        r = Api.post(o);
                        if (r.optBoolean("net")) {
                            say("回線が不安定です。つながり次第、自動でやり直します。", WARN);
                            sleepQuiet(5000);
                            continue;
                        }
                        break;
                    }
                } catch (Exception e) {
                    r = new JSONObject();
                }
                if (cancelWait) return;
                final JSONObject res = r;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (res.optBoolean("ok")) {
                            JSONObject dd = res.optJSONObject("data");
                            if (jogen() && dd != null && dd.optBoolean("noEntry")) showNoEntry(dd);
                            else showConfirm(dd);
                        } else {
                            failed(res.optString("error", "読み取りに失敗しました"), true);
                        }
                    }
                });
            }
        }).start();
    }

    private void failed(String error, final boolean retryExtract) {
        say(error, BAD);
        Button again = btn("もう一度試す", true);
        box.addView(again, lp(12));
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (retryExtract) extract();
                else save();
            }
        });
        Button back = btn("最初に戻る", false);
        box.addView(back, lp(10));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
            }
        });
    }

    private void addBackPreview() {
        if (previewBack == null) return;
        box.addView(tv(jogen() ? "2枚目" : "裏面", 13, false, MUTED), lp(8));
        ImageView ib = new ImageView(this);
        ib.setImageBitmap(previewBack);
        ib.setAdjustViewBounds(true);
        box.addView(ib, lp(4));
    }

    /** 選んだ利用月の記載がない管理票：記入してから撮り直すよう促す */
    private void showNoEntry(final JSONObject d) {
        reset("記載がありません");
        TextView w = tv(jmonth + "分の記載が見つかりませんでした。\n管理票に" + jmonth + "分（年・月、日付、医療機関名、金額など）を記入してから、撮り直してください。", 16, true, BAD);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(8));
        g.setColor(WARN_BG);
        w.setBackground(g);
        w.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(w, lp(10));
        if (preview != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(preview);
            iv.setAdjustViewBounds(true);
            box.addView(iv, lp(12));
        }
        Button again = btn("記入したので撮り直す", true);
        again.setTextSize(19);
        box.addView(again, lp(16));
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                imageBackB64 = null;
                previewBack = null;
                shootingBack = false;
                openCamera();
            }
        });
        Button pick = btn("撮影済みの画像から選び直す", false);
        box.addView(pick, lp(10));
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                imageBackB64 = null;
                previewBack = null;
                shootingBack = false;
                Intent it = new Intent(Intent.ACTION_GET_CONTENT);
                it.setType("image/*");
                try {
                    startActivityForResult(it, REQ_PICK);
                } catch (Exception e) {
                    say("画像を選ぶアプリが見つかりません", BAD);
                }
            }
        });
        TextView go = tv("記載はあるので、このまま進む", 14, false, ACCENT);
        go.setPadding(0, dp(14), 0, dp(4));
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConfirm(d);
            }
        });
        box.addView(go, lp(6));
        Button back = btn("最初に戻る", false);
        box.addView(back, lp(10));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
            }
        });
        addMsg();
    }

    // ---------- 確認・修正 ----------
    private void showConfirm(JSONObject d) {
        if (d == null) d = new JSONObject();
        reset("内容の確認");
        box.addView(tv("読み取り結果を確認し、違うところは直してから登録してください。", 14, false, MUTED), lp(6));
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(preview);
        iv.setAdjustViewBounds(true);
        box.addView(iv, lp(10));
        addBackPreview();

        final boolean jg = jogen();
        if (jg && d.optString("patient", "").isEmpty()) {
            try { d.put("patient", patient); } catch (Exception ignored) { }
        }
        if (jg && !jmonth.isEmpty()) {
            try { d.put("month", jmonth); } catch (Exception ignored) { }
        }
        checkedName = d.optString("patient", "");
        jHidden = new JSONObject();
        if (jg) {
            try {
                jHidden.put("holder", d.optString("holder", ""));
                jHidden.put("futansha", d.optString("futansha", ""));
                jHidden.put("jukyusha", d.optString("jukyusha", ""));
            } catch (Exception ignored) { }
            JSONArray al = d.optJSONArray("alerts");
            if (al != null && al.length() > 0) {
                StringBuilder sb = new StringBuilder("利用者の取り違えにご注意ください");
                for (int i = 0; i < al.length(); i++) sb.append("\n・").append(al.optString(i));
                TextView w = tv(sb.toString(), 15, true, BAD);
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(8));
                g.setColor(WARN_BG);
                w.setBackground(g);
                w.setPadding(dp(10), dp(8), dp(10), dp(8));
                box.addView(w, lp(10));
            } else if (!d.optString("jukyusha", "").isEmpty() && d.optBoolean("matched")) {
                box.addView(tv("受給者番号が前回の登録と一致しました（" + d.optString("patient") + "様）", 14, true, 0xFF1E6B3A), lp(10));
            }
        }
        final boolean hk = hoken();
        if (hk) {
            JSONArray al = d.optJSONArray("alerts");
            if (al != null && al.length() > 0) {
                StringBuilder sb = new StringBuilder("前回の登録から変わっている点があります（変更を確認して登録してください）");
                for (int i = 0; i < al.length(); i++) sb.append("\n・").append(al.optString(i));
                TextView w = tv(sb.toString(), 15, true, BAD);
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(8));
                g.setColor(WARN_BG);
                w.setBackground(g);
                w.setPadding(dp(10), dp(8), dp(10), dp(8));
                box.addView(w, lp(10));
            }
        }
        JSONArray dup = d.optJSONArray("duplicates");
        if (dup != null && dup.length() > 0) {
            StringBuilder sb = new StringBuilder(jg ? "同じ利用者・同じ月の登録があります（最新の記載なら、そのまま登録してください）" : hk ? "同じ利用者・同じ種類・同じ有効期限の証が登録済みです" : "登録済みの可能性があります");
            for (int i = 0; i < dup.length(); i++) {
                JSONObject h = dup.optJSONObject(i);
                if (h == null) continue;
                sb.append("\n").append(h.optString("row")).append("行目 ").append(h.optString("name"))
                        .append("（").append(h.optString("company")).append("）登録者：").append(h.optString("by"));
            }
            TextView w = tv(sb.toString(), 14, false, WARN);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(8));
            g.setColor(WARN_BG);
            w.setBackground(g);
            w.setPadding(dp(10), dp(8), dp(10), dp(8));
            box.addView(w, lp(10));
        }

        LinearLayout c = card();
        kindSpinner = null;
        typeSpinner = null;
        for (Map.Entry<String, String> f : (jg ? JFIELDS : hk ? HFIELDS : FIELDS).entrySet()) {
            label(c, f.getValue());
            EditText e = edit(d.optString(f.getKey(), ""), "");
            if (f.getKey().equals("details")) {
                e.setSingleLine(false);
                e.setMinLines(3);
            }
            if (f.getKey().equals("email")) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            if (f.getKey().equals("tel") || f.getKey().equals("mobile") || f.getKey().equals("fax")) e.setInputType(InputType.TYPE_CLASS_PHONE);
            c.addView(e);
            edits.put(f.getKey(), e);
            if (jg && f.getKey().equals("patient")) {
                label(c, "種別");
                kindSpinner = new Spinner(this);
                kindSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, KINDS));
                int ki = java.util.Arrays.asList(KINDS).indexOf(d.optString("kind", ""));
                kindSpinner.setSelection(ki > 0 ? ki : 0);
                c.addView(kindSpinner);
            }
            if (hk && f.getKey().equals("patient")) {
                label(c, "証の種類");
                typeSpinner = new Spinner(this);
                typeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, HTYPES));
                int ti = java.util.Arrays.asList(HTYPES).indexOf(d.optString("htype", ""));
                typeSpinner.setSelection(ti > 0 ? ti : 0);
                c.addView(typeSpinner);
            }
        }
        label(c, jg ? "メモ" : "メモ（どこで会ったか、要件など）");
        memoEdit = edit("", "");
        memoEdit.setSingleLine(false);
        memoEdit.setMinLines(2);
        c.addView(memoEdit);
        greetBox = null;
        if (!jg && !hk) {
            greetBox = new CheckBox(this);
            greetBox.setChecked(true);
            greetBox.setText("挨拶メール（最新の空き状況つき）を送る　※メールアドレスがある場合のみ");
            greetBox.setTextSize(15);
            greetBox.setTextColor(INK);
            if (prefs.getString("name", "").contains("早瀬")) c.addView(greetBox, lp(10));
        }

        Button ok = btn("この内容で登録", true);
        box.addView(ok, lp(16));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
        Button retake = btn("撮り直す", false);
        box.addView(retake, lp(10));
        retake.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
                openCamera();
            }
        });
        addMsg();
    }

    private JSONObject pending;

    private void save() {
        if (busy) return;
        try {
            if (!edits.isEmpty()) {
                JSONObject d = new JSONObject();
                for (Map.Entry<String, EditText> e : edits.entrySet()) d.put(e.getKey(), e.getValue().getText().toString().trim());
                d.put("memo", memoEdit == null ? "" : memoEdit.getText().toString().trim());
                d.put("greet", greetBox != null && greetBox.isChecked());
                d.put("registrant", prefs.getString("name", ""));
                int sc = prefs.getInt("scene", 0);
                d.put("scene", SCENES[sc >= 0 && sc < SCENES.length ? sc : 0]);
                if (jogen()) {
                    if (d.optString("patient").isEmpty()) {
                        say("利用者名を入力してください", BAD);
                        return;
                    }
                    if (kindSpinner == null || kindSpinner.getSelectedItemPosition() <= 0) {
                        say("種別を選んでください", BAD);
                        return;
                    }
                    d.put("kind", kindSpinner.getSelectedItem().toString());
                    d.put("holder", jHidden.optString("holder", ""));
                    d.put("futansha", jHidden.optString("futansha", ""));
                    d.put("jukyusha", jHidden.optString("jukyusha", ""));
                } else if (hoken()) {
                    if (d.optString("patient").isEmpty()) {
                        say("利用者名を入力してください", BAD);
                        return;
                    }
                    if (typeSpinner == null || typeSpinner.getSelectedItemPosition() <= 0) {
                        say("証の種類を選んでください", BAD);
                        return;
                    }
                    d.put("htype", typeSpinner.getSelectedItem().toString());
                } else if (d.optString("name").isEmpty() && d.optString("company").isEmpty()) {
                    say("氏名か会社名のどちらかは入力してください", BAD);
                    return;
                }
                d.put("rid", java.util.UUID.randomUUID().toString());
                pending = d;
                if ((jogen() || hoken()) && !norm(d.optString("patient")).equals(norm(checkedName)) && Api.online(this)) {
                    recheck(d);
                    return;
                }
            }
            if (pending == null) return;
        } catch (Exception e) {
            return;
        }
        busy = true;
        noBack = true;
        reset("登録中");
        addMsg();
        say("台帳に登録しています…", MUTED);
        new Thread(new Runnable() {
            @Override
            public void run() {
                JSONObject r;
                boolean q = false;
                try {
                    JSONObject o = base(jogen() ? "jogenSave" : hoken() ? "hokenSave" : "save");
                    o.put("data", pending);
                    o.put("rid", pending.optString("rid"));
                    o.put("image", imageB64);
                    if (imageBackB64 != null) o.put("imageBack", imageBackB64);
                    o.put("mime", "image/jpeg");
                    r = Api.online(MainActivity.this) ? Api.post(o) : null;
                    if (r == null || r.optBoolean("net")) {
                        Api.Outbox.add(getApplicationContext(), o);
                        q = true;
                        r = new JSONObject().put("ok", true);
                    }
                } catch (Exception e) {
                    r = new JSONObject();
                }
                final JSONObject res = r;
                final boolean wasQueued = q;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        noBack = false;
                        queued = wasQueued;
                        lastGreet = res.optString("greet", "");
                        if (res.optBoolean("ok")) showDone(pending);
                        else failed(res.optString("error", "登録に失敗しました"), false);
                    }
                });
            }
        }).start();
    }

    /** 確認画面で利用者名を直したとき、その名前で取り違えチェック・前回比較をやり直す */
    private void recheck(final JSONObject d) {
        busy = true;
        noBack = true;
        say("利用者名の変更を確認しています…", MUTED);
        new Thread(() -> {
            JSONObject r;
            try {
                JSONObject o = base(jogen() ? "jogenCheck" : "hokenCheck");
                o.put("data", d);
                r = Api.post(o);
            } catch (Exception e) {
                r = new JSONObject();
            }
            final JSONArray al = r.optBoolean("ok") ? r.optJSONArray("alerts") : null;
            runOnUiThread(() -> {
                busy = false;
                noBack = false;
                checkedName = d.optString("patient");
                if (al == null || al.length() == 0) {
                    save();
                    return;
                }
                say("", MUTED);
                StringBuilder sb = new StringBuilder("利用者名を「" + d.optString("patient") + "」に変更しました。次の点を確認してください。\n");
                for (int i = 0; i < al.length(); i++) sb.append("\n・").append(al.optString(i));
                new android.app.AlertDialog.Builder(MainActivity.this)
                        .setTitle("登録前の確認")
                        .setMessage(sb.toString())
                        .setPositiveButton("このまま登録する", (x, w) -> save())
                        .setNegativeButton("戻って直す", null)
                        .show();
            });
        }).start();
    }

    private void showDone(JSONObject d) {
        String who = d == null ? "" : jogen() ? (d.optString("patient") + "様　" + d.optString("month")).trim()
                : hoken() ? (d.optString("patient") + "様　" + d.optString("htype")).trim()
                : (d.optString("company") + "　" + d.optString("name")).trim();
        pending = null;
        final boolean q = queued;
        queued = false;
        final boolean jgDone = jogen();
        if (jgDone) patient = ""; // 次の利用者に前の名前を引き継がない
        reset(q ? "送信待ちにしました" : "登録しました");
        backMode = 2;
        box.addView(tv(who, 17, false, INK), lp(10));
        final String gm = lastGreet;
        lastGreet = "";
        if (!gm.isEmpty()) box.addView(tv("挨拶メール：" + gm, 15, true, gm.startsWith("送信しました") ? 0xFF1E6B3A : WARN), lp(10));
        else if (q && d != null && d.optBoolean("greet")) box.addView(tv("挨拶メールは登録と同時に送られます", 14, false, MUTED), lp(10));
        if (q) {
            box.addView(tv(jogen() || hoken() ? "回線が不安定なため、スマホ内に保存しました。回線がつながると自動で登録します（アプリを閉じても大丈夫です）。原本は利用者様にお返しください。"
                    : "回線が不安定なため、スマホ内に保存しました。回線がつながると自動で登録します（アプリを閉じても大丈夫です）。登録が終わるまで名刺は捨てずに保管してください。", 15, true, WARN), lp(10));
        } else if (hoken()) {
            box.addView(tv("保険証・受給者証などは利用者様の原本です。撮影後は必ずお返しください。", 15, true, WARN), lp(10));
        } else if (!jogen()) {
            TextView w = tv("台帳と画像の保存が完了しました。この名刺は廃棄してかまいません（破いて捨ててください）。", 15, true, 0xFF1E6B3A);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(8));
            g.setColor(0xFFE6F4EA);
            w.setBackground(g);
            w.setPadding(dp(10), dp(8), dp(10), dp(8));
            box.addView(w, lp(10));
        } else {
            box.addView(tv("上限管理表は利用者様の原本です。撮影後は必ずお返しください。", 15, true, WARN), lp(10));
        }
        if (jogen()) {
            TextView pl = tv("返却前に、管理票の当月分のページに「医療機関・薬局の皆さまへ」のプレート（ラミネート）を挟んでください\n（当月分の上限額を確認済みであることを他の医療機関に知らせ、追記・修正したときに連絡をもらうためです）", 16, true, WARN);
            GradientDrawable pg = new GradientDrawable();
            pg.setCornerRadius(dp(8));
            pg.setColor(WARN_BG);
            pg.setStroke(dp(2), 0xFFE0A800);
            pl.setBackground(pg);
            pl.setPadding(dp(12), dp(10), dp(12), dp(10));
            box.addView(pl, lp(12));
        }
        Button next = btn(jgDone ? "次の利用者を登録する（利用者名の入力へ）" : "続けて撮影する", true);
        box.addView(next, lp(20));
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
                if (!jgDone) openCamera();
            }
        });
        Button home = btn("終わる", false);
        box.addView(home, lp(10));
        home.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showHome();
            }
        });
        addMsg();
    }
}
