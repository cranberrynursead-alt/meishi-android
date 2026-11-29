package jp.cranberry.meishi;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** 台帳（Google Apps Script）との通信。通信するので別スレッドで呼ぶ。 */
public class Api {
    /** 名刺台帳システム（GAS）のウェブアプリURL */
    static final String ENDPOINT = "https://script.google.com/macros/s/AKfycbwNKzGJCsD-wg4MIfaJ-EHCfjIEjz1Uf-cZsnlyITRMl0Z6stguFEqtKVn29VW0onSbJQ/exec";

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    /** JSONを送り、結果のJSONを返す。失敗時は {ok:false, error:"…"} を返す。 */
    public static JSONObject post(JSONObject body) {
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(20000);
            con.setReadTimeout(120000);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "text/plain;charset=utf-8");
            OutputStream o = con.getOutputStream();
            o.write(body.toString().getBytes(StandardCharsets.UTF_8));
            o.close();
            int code = con.getResponseCode();
            String txt;
            if (code == 301 || code == 302 || code == 303 || code == 307) {
                String loc = con.getHeaderField("Location");
                con.disconnect();
                HttpURLConnection g = (HttpURLConnection) new URL(loc).openConnection();
                g.setConnectTimeout(20000);
                g.setReadTimeout(120000);
                txt = read(g.getInputStream());
                g.disconnect();
            } else {
                txt = read(con.getInputStream());
                con.disconnect();
            }
            return new JSONObject(txt);
        } catch (Exception e) {
            JSONObject r = new JSONObject();
            try {
                r.put("ok", false);
                r.put("error", "通信できませんでした。電波の良い場所でもう一度お試しください。");
                r.put("net", true);
            } catch (Exception ignored) {
            }
            return r;
        }
    }

    /** インターネットにつながっているか（つながりを確認済みの回線があるか） */
    public static boolean online(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) {
            return true;
        }
    }

    /** 回線がないときの登録を端末内に保存し、回線がつながったら送信する。 */
    public static class Outbox {
        private static final int JOB_ID = 4101;

        private static File dir(Context c, String name) {
            File f = new File(c.getFilesDir(), name);
            if (!f.exists()) f.mkdirs();
            return f;
        }

        public static synchronized void add(Context c, JSONObject body) throws Exception {
            File f = new File(dir(c, "outbox"), System.currentTimeMillis() + ".json");
            FileOutputStream o = new FileOutputStream(f);
            o.write(body.toString().getBytes(StandardCharsets.UTF_8));
            o.close();
            schedule(c);
        }

        public static int count(Context c) {
            String[] l = dir(c, "outbox").list();
            return l == null ? 0 : l.length;
        }

        public static int failedCount(Context c) {
            String[] l = dir(c, "outbox_failed").list();
            return l == null ? 0 : l.length;
        }

        /** 回線がつながったら送信するよう予約する（アプリを閉じていても実行される）。 */
        public static void schedule(Context c) {
            try {
                JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
                JobInfo ji = new JobInfo.Builder(JOB_ID, new ComponentName(c, Api.SendJob.class))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setBackoffCriteria(30000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                        .setPersisted(true)
                        .build();
                js.schedule(ji);
            } catch (Exception ignored) {
            }
        }

        /** 送信待ちを順に送る。{送れた件数, 回線の問題で止まったら1} を返す。 */
        public static synchronized int[] flush(Context c) {
            int sent = 0;
            boolean netFail = false;
            File[] fs = dir(c, "outbox").listFiles();
            if (fs == null) return new int[]{0, 0};
            Arrays.sort(fs);
            for (File f : fs) {
                try {
                    FileInputStream in = new FileInputStream(f);
                    byte[] b = new byte[(int) f.length()];
                    int off = 0, n;
                    while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                    in.close();
                    JSONObject body = new JSONObject(new String(b, StandardCharsets.UTF_8));
                    JSONObject r = Api.post(body);
                    if (r.optBoolean("ok")) {
                        f.delete();
                        sent++;
                    } else if (r.optBoolean("net")) {
                        netFail = true;
                        break;
                    } else {
                        f.renameTo(new File(dir(c, "outbox_failed"), f.getName()));
                    }
                } catch (Exception e) {
                    f.renameTo(new File(dir(c, "outbox_failed"), f.getName()));
                }
            }
            return new int[]{sent, netFail ? 1 : 0};
        }

        /** 送れなかったもの（合言葉違いなど）を送信待ちに戻す。 */
        public static void retryFailed(Context c) {
            File[] fs = dir(c, "outbox_failed").listFiles();
            if (fs == null) return;
            for (File f : fs) f.renameTo(new File(dir(c, "outbox"), f.getName()));
            schedule(c);
        }
    }

    /** 回線がつながったときに、送信待ちの登録を送る。 */
    public static class SendJob extends JobService {
        @Override
        public boolean onStartJob(final JobParameters params) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    int[] r = Outbox.flush(getApplicationContext());
                    jobFinished(params, r[1] == 1 && Outbox.count(getApplicationContext()) > 0);
                }
            }).start();
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            return true;
        }
    }
}
