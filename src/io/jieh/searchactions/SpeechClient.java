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
import android.os.Parcel;
import android.os.RemoteException;
import android.widget.Toast;
import java.util.function.IntConsumer;

/** Lifecycle is the details dialog: construct on open and close from onDismiss. */
final class SpeechClient implements AutoCloseable {
    private final Activity owner;
    private final IntConsumer uiStatus;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger callback = new Messenger(new Handler(Looper.getMainLooper(), this::status));
    private final Runnable timeout = this::timedOut;
    private IBinder broker;
    private String queued;
    private boolean bound, closed, waiting;
    private int serial;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            if (closed || !bound) return;
            broker = service;
            flush();
        }

        @Override public void onServiceDisconnected(ComponentName name) { connectionLost(); }
        @Override public void onBindingDied(ComponentName name) { connectionLost(); }
        @Override public void onNullBinding(ComponentName name) { connectionLost(); }
    };

    SpeechClient(Activity owner) { this(owner, null); }

    SpeechClient(Activity owner, IntConsumer status) {
        this.owner = owner;
        this.uiStatus = status;
    }

    void speak(String raw) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> speak(raw));
            return;
        }
        if (closed || owner.isFinishing() || owner.isDestroyed()) return;
        String word = SpeechRules.word(raw);
        if (word == null) {
            notice("这个词条不支持离线朗读");
            return;
        }
        queued = word;
        serial++;
        waiting = true;
        main.removeCallbacks(timeout);
        main.postDelayed(timeout, 10000);
        if (broker != null) {
            flush();
            return;
        }
        if (bound) return;
        Intent link = new Intent(SpeechWire.ACTION)
                .setComponent(new ComponentName(SpeechWire.MODULE, SpeechWire.SERVICE));
        try {
            bound = owner.bindService(link, connection, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException denied) {
            bound = false;
        }
        if (!bound) connectionLost();
    }

    private void flush() {
        String fresh = queued;
        if (fresh == null || broker == null || closed) return;
        if (send(broker, SpeechWire.SPEAK, fresh)) queued = null;
        else connectionLost();
    }

    private boolean send(IBinder to, int action, String word) {
        Parcel packet = Parcel.obtain();
        try {
            packet.writeInterfaceToken(SpeechWire.DESCRIPTOR);
            packet.writeStrongBinder(callback.getBinder());
            if (action == SpeechWire.SPEAK) {
                packet.writeInt(serial);
                packet.writeString(word);
            }
            return to.transact(action, packet, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException | RuntimeException e) {
            return false;
        } finally {
            packet.recycle();
        }
    }

    private boolean status(Message response) {
        if (closed || response.arg1 != serial) return true;
        main.removeCallbacks(timeout);
        waiting = false;
        report(response.what);
        return true;
    }

    private void connectionLost() {
        boolean report = waiting;
        // Only try another path when no pronunciation request reached the service.
        String unsent = queued;
        waiting = false;
        queued = null;
        main.removeCallbacks(timeout);
        disconnect();
        if (report && !closed && !launchFallback(unsent)) report(SpeechWire.CONNECTION);
    }

    private void timedOut() {
        if (closed || !waiting) return;
        waiting = false;
        String unsent = queued;
        queued = null;
        // Invalidate even a late callback from this timed-out request.
        serial++;
        if (broker != null) send(broker, SpeechWire.STOP, null);
        disconnect();
        if (!launchFallback(unsent)) report(SpeechWire.TIMEOUT);
    }

    private boolean launchFallback(String unsentWord) {
        // This foreground path is intentional and only happens after the user pressed pronunciation.
        // Never recursively launch it when already running in our own module-owned sheet.
        if (unsentWord == null || closed || owner.isFinishing() || owner.isDestroyed()
                || !SpeechWire.HOST.equals(owner.getPackageName())) return false;
        Intent screen = new Intent(SpeechWire.FALLBACK_ACTION)
                .setComponent(new ComponentName(SpeechWire.MODULE, SpeechWire.FALLBACK))
                .putExtra(SpeechWire.HEADWORD, unsentWord);
        try {
            ModuleActivityLaunch.startForResult(owner, screen, SpeechWire.REQUEST_SHEET);
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private void report(int event) {
        if (uiStatus != null) {
            uiStatus.accept(event);
            return;
        }
        switch (event) {
            case SpeechWire.UNAVAILABLE: notice("未找到已安装的离线英语语音"); break;
            case SpeechWire.FAILED: notice("离线朗读失败，请检查系统语音设置"); break;
            case SpeechWire.CONNECTION: notice("无法连接离线朗读服务"); break;
            case SpeechWire.TIMEOUT: notice("离线语音启动超时"); break;
            default: break;
        }
    }

    private void disconnect() {
        broker = null;
        if (bound) {
            bound = false;
            try { owner.unbindService(connection); } catch (RuntimeException ignored) {}
        }
    }

    private void notice(String text) {
        if (!closed && !owner.isFinishing() && !owner.isDestroyed())
            Toast.makeText(owner, text, Toast.LENGTH_SHORT).show();
    }

    @Override public void close() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::close);
            return;
        }
        if (closed) return;
        closed = true;
        waiting = false;
        queued = null;
        main.removeCallbacks(timeout);
        if (broker != null) send(broker, SpeechWire.STOP, null);
        disconnect();
    }
}
