package io.jieh.searchactions;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import java.util.function.Consumer;

/** Search process handoff, restricted to one active user tap. All results run on main. */
final class EudicSaveClient {
    private static final ComponentName SERVICE = new ComponentName("io.jieh.searchactions.maps",
            "io.jieh.searchactions.EudicSaveService");
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger responses = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message response) {
            if (response.what != EudicSaveService.DONE || callback == null || response.arg1 != serial) return;
            String status;
            try { status = response.getData().getString("status", "unknown"); }
            catch (RuntimeException malformed) { status = "unknown"; }
            finish(status);
        }
    });
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!closed && bound && SERVICE.equals(name) && callback != null && !sent) {
                Message message = Message.obtain(null, EudicSaveService.SAVE, serial, 0);
                message.replyTo = responses;
                message.getData().putString("word", selected);
                selected = null;
                sent = true;
                try { new Messenger(binder).send(message); }
                catch (RemoteException | RuntimeException unavailable) { finish("unknown"); }
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) { unavailable(); }
        @Override public void onBindingDied(ComponentName name) { unavailable(); }
        @Override public void onNullBinding(ComponentName name) { unavailable(); }
    };
    private Consumer<String> callback;
    private String selected;
    private boolean sent, bound, closed;
    private int serial;
    private Runnable timeout;

    EudicSaveClient(Activity activity) { context = activity.getApplicationContext(); }

    void save(String input, Consumer<String> result) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(() -> save(input, result)); return; }
        if (closed || result == null) return;
        if (callback != null) { main.post(() -> { if (!closed) result.accept("busy"); }); return; }
        // The actual validation runs in the module service. Bound input before making IPC.
        if (input == null || input.length() > 120) {
            main.post(() -> { if (!closed) result.accept("invalid_word"); }); return;
        }
        callback = result;
        selected = input;
        int request = ++serial;
        timeout = () -> { if (request == serial) unavailable(); };
        main.postDelayed(timeout, 14_000);
        try {
            bound = context.bindService(new Intent(EudicSaveService.ACTION).setComponent(SERVICE),
                    connection, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException denied) { bound = false; }
        if (!bound) main.post(() -> { if (request == serial) finish("error"); });
    }

    void close() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(this::close); return; }
        closed = true;
        callback = null;
        finish("error");
    }

    private void unavailable() { finish(sent ? "unknown" : "error"); }

    private void finish(String value) {
        Consumer<String> current = callback;
        callback = null;
        selected = null;
        sent = false;
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
        if (bound) {
            bound = false;
            try { context.unbindService(connection); } catch (RuntimeException alreadyUnbound) {}
        }
        if (!closed && current != null) current.accept(value);
    }
}

