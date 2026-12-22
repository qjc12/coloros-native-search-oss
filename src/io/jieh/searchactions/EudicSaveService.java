package io.jieh.searchactions;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Saves only the explicitly selected headword; the host never sees the authorization. */
public final class EudicSaveService extends Service {
    static final String ACTION = "io.jieh.searchactions.maps.EUDIC_SAVE";
    static final int SAVE = 1, DONE = 2;
    private static final String HOST = "com.heytap.quicksearchbox";
    // Official single-add operation: https://my.eudic.net/doc/api_study.md §1.8.
    private static final String ENDPOINT = "https://api.frdic.com/api/open/v1/studylist/word";
    private static final int TIMEOUT = 4000, MAX_RESPONSE = 4096;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new SynchronousQueue<>());
    private final Messenger incoming = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message message) {
            if (message.what != SAVE || !allowed(message.sendingUid) || message.replyTo == null) return;
            Messenger reply = message.replyTo;
            int serial = message.arg1;
            final String selected;
            try { selected = word(message.getData().getString("word")); }
            catch (RuntimeException malformed) { send(reply, serial, "invalid_word"); return; }
            if (selected == null) { send(reply, serial, "invalid_word"); return; }
            try { worker.execute(() -> send(reply, serial, submit(selected))); }
            catch (RejectedExecutionException busy) { send(reply, serial, "busy"); }
        }
    });

    @Override public IBinder onBind(Intent intent) {
        return intent != null && ACTION.equals(intent.getAction()) ? incoming.getBinder() : null;
    }

    @Override public void onDestroy() {
        // No queued work. Let a user-confirmed in-flight request finish without retry.
        worker.shutdown();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private boolean allowed(int uid) {
        if (uid == Process.myUid()) return true;
        try {
            PackageInfo p = getPackageManager().getPackageInfo(HOST, 0);
            ApplicationInfo app = p.applicationInfo;
            return app != null && app.uid == uid && p.sharedUserId == null
                    && (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Exception unknown) { return false; }
    }

    static String word(String raw) {
        if (raw == null || raw.length() > 120) return null;
        String selected = raw.trim().replace('’', '\'');
        return selected.length() <= 60 && selected.matches("[A-Za-z]+(?:['-][A-Za-z]+)*")
                ? selected : null;
    }

    static String authorization(String raw) {
        if (raw == null || raw.length() > 4100) return null;
        String auth = raw.trim();
        return auth.matches("NIS [!-~]{1,4096}") ? auth : null;
    }

    private String submit(String word) {
        HttpsURLConnection conn = null;
        boolean couldHaveWritten = false;
        try {
            String raw = getSharedPreferences("eudic_book", MODE_PRIVATE).getString("token", "");
            if (raw == null || raw.trim().isEmpty()) return "missing_token";
            String auth = authorization(raw);
            if (auth == null) return "invalid_config";
            byte[] payload = new JSONObject().put("language", "en").put("word", word)
                    .toString().getBytes(StandardCharsets.UTF_8);
            conn = (HttpsURLConnection) new URL(ENDPOINT).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", auth);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setFixedLengthStreamingMode(payload.length);
            conn.setDoOutput(true);
            long deadline = SystemClock.elapsedRealtime() + 2L * TIMEOUT;
            try (OutputStream output = conn.getOutputStream()) {
                couldHaveWritten = true;
                output.write(payload);
            }
            int status = conn.getResponseCode();
            if (status != 201) return outcome(status, "");
            if (conn.getContentLengthLong() > MAX_RESPONSE) return "unknown";
            try (InputStream input = conn.getInputStream();
                    ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[1024];
                while (true) {
                    if (SystemClock.elapsedRealtime() >= deadline) return "unknown";
                    int n = input.read(chunk);
                    if (n < 0) break;
                    if (body.size() + n > MAX_RESPONSE) return "unknown";
                    body.write(chunk, 0, n);
                }
                return outcome(status, new String(body.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // Do not log or expose selected words, authorization, or response fields.
            return couldHaveWritten ? "unknown" : "error";
        } finally { if (conn != null) conn.disconnect(); }
    }

    static String outcome(int code, String body) {
        if (code == 401) return "unauthorized";
        if (code == 403 || code == 429) return "rate_limited";
        if (code >= 400 && code < 500) return "error";
        if (code == 201) {
            try {
                if ("单词添加成功".equals(new JSONObject(body).opt("message"))) return "ok";
            } catch (Exception malformed) {}
        }
        return "unknown";
    }

    private static void send(Messenger reply, int serial, String status) {
        Message done = Message.obtain(null, DONE, serial, 0);
        done.getData().putString("status", status);
        try { reply.send(done); } catch (RemoteException | RuntimeException ignored) {}
    }
}

