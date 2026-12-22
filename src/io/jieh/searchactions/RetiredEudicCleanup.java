package io.jieh.searchactions;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import java.security.KeyStore;

/** Remove only this module's local data from the retired Eudic account feature. */
public final class RetiredEudicCleanup extends BroadcastReceiver {
    private static final String APP = "io.jieh.searchactions";
    private static final String ALIAS = APP + ".eudic_token_v1";
    private static boolean cleaned;

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        run(context, goAsync());
    }

    static void schedule(Context context) { run(context, null); }

    private static void run(Context context, PendingResult pending) {
        if (context == null || !APP.equals(context.getPackageName())) {
            if (pending != null) pending.finish();
            return;
        }
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        final Context owner = app;
        new Thread(() -> {
            try { clean(owner); }
            finally { if (pending != null) pending.finish(); }
        }, "search-actions-cleanup").start();
    }

    private static synchronized void clean(Context context) {
        if (cleaned) return;
        boolean credential = remove(context, "eudic_connection", "auth_v1");
        boolean group = remove(context, "eudic_ui", "recent_book_id");
        try {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS);
            cleaned = credential && group;
        } catch (Exception ignored) {
            // Retry on the next module launch. Never read or log retired credentials.
        }
    }

    private static boolean remove(Context context, String file, String key) {
        try {
            return context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().remove(key).commit();
        } catch (RuntimeException ignored) { return false; }
    }
}
