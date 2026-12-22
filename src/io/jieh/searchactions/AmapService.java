package io.jieh.searchactions;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Bundle;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Network and credentials belong only to the standalone module process. */
public final class AmapService extends Service {
    static final String ACTION = "io.jieh.searchactions.maps.AMAP";
    static final String HOST = "com.heytap.quicksearchbox";
    static final int SEARCH = 1, DONE = 2;
    private static final int MAX_BODY = 64 * 1024;
    private static final int TIMEOUT = 3500;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1));
    private long lastAdmitted;
    private final Messenger incoming = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message message) {
            if (message.what != SEARCH || !allowed(message.sendingUid) || message.replyTo == null) return;
            Messenger reply = message.replyTo;
            int serial = message.arg1;
            final String query;
            try { query = AmapQuery.placeText(message.getData().getString("query")); }
            catch (RuntimeException malformed) { send(reply, serial, result("error")); return; }
            long now = SystemClock.elapsedRealtime();
            if (query == null || (lastAdmitted != 0 && now - lastAdmitted < 600)) {
                send(reply, serial, result("error")); return;
            }
            try {
                worker.execute(() -> send(reply, serial, lookup(query)));
                lastAdmitted = now;
            } catch (RejectedExecutionException busy) { send(reply, serial, result("error")); }
        }
    });

    @Override public IBinder onBind(Intent intent) {
        return intent != null && ACTION.equals(intent.getAction()) ? incoming.getBinder() : null;
    }

    @Override public void onDestroy() {
        worker.shutdownNow();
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

    private Bundle lookup(String query) {
        HttpsURLConnection conn = null;
        try {
            SharedPreferences prefs = getSharedPreferences("amap_private", MODE_PRIVATE);
            String key = prefs.getString("key", "").trim();
            if (key.isEmpty()) return result("missing_key");
            URI endpoint = AmapQuery.places(query, key, prefs.getString("region", ""));
            if (endpoint == null) return result("error");
            conn = (HttpsURLConnection) endpoint.toURL().openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(TIMEOUT);
            conn.setReadTimeout(TIMEOUT);
            conn.setRequestProperty("Accept", "application/json");
            long deadline = SystemClock.elapsedRealtime() + 2L * TIMEOUT;
            if (conn.getResponseCode() != 200 || conn.getContentLengthLong() > MAX_BODY)
                return result("error");
            try (InputStream input = conn.getInputStream();
                    ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                while (true) {
                    if (Thread.currentThread().isInterrupted()
                            || SystemClock.elapsedRealtime() >= deadline) return result("error");
                    int n = input.read(chunk);
                    if (n < 0) break;
                    if (body.size() + n > MAX_BODY) return result("error");
                    body.write(chunk, 0, n);
                }
                return decode(new String(body.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // Never log the URL, API response, key, or user text.
            return result("error");
        } finally { if (conn != null) conn.disconnect(); }
    }

    static Bundle decode(String body) {
        try {
            JSONObject json = new JSONObject(body);
            if (!"1".equals(json.optString("status"))) return result("error");
            JSONArray pois = json.optJSONArray("pois");
            if (pois == null) return "0".equals(json.optString("count")) ? result("empty") : result("error");
            ArrayList<String> fields = new ArrayList<>();
            for (int i = 0; i < pois.length() && fields.size() < 12; i++) {
                JSONObject entry = pois.optJSONObject(i);
                if (entry == null) continue;
                String name = displayText(entry.opt("name"), 96);
                if (name.isEmpty()) continue;
                String address = displayText(entry.opt("address"), 140);
                String coordinates = displayText(entry.opt("location"), 50);
                String[] pair = coordinates.split(",", -1);
                fields.add(name);
                fields.add(address);
                boolean valid = pair.length == 2 && coordinate(pair[0], 180) && coordinate(pair[1], 90);
                fields.add(valid ? pair[0] : "");
                fields.add(valid ? pair[1] : "");
            }
            Bundle result = result(fields.isEmpty() ? "empty" : "ok");
            result.putStringArrayList("fields", fields);
            return result;
        } catch (Exception malformed) { return result("error"); }
    }

    private static String displayText(Object value, int max) {
        if (!(value instanceof String)) return "";
        String text = ((String) value).replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", " ").trim();
        if (text.codePointCount(0, text.length()) > max) return text.substring(0, text.offsetByCodePoints(0, max));
        return text;
    }

    private static boolean coordinate(String raw, int limit) {
        if (!raw.matches("-?[0-9]{1,3}(?:\\.[0-9]{1,12})?")) return false;
        return Math.abs(Double.parseDouble(raw)) <= limit;
    }

    private static Bundle result(String status) {
        Bundle data = new Bundle();
        data.putString("status", status);
        return data;
    }

    private static void send(Messenger reply, int serial, Bundle data) {
        Message done = Message.obtain(null, DONE, serial, 0);
        done.setData(data);
        try { reply.send(done); } catch (RemoteException | RuntimeException ignored) {}
    }
}

