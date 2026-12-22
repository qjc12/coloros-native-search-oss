package io.jieh.searchactions;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** Main-thread search-screen client. Never receives, reads, or stores the module's API key. */
final class AmapClient {
    private static final String MODULE = "io.jieh.searchactions.maps";
    private static final ComponentName SERVICE = new ComponentName(MODULE, "io.jieh.searchactions.AmapService");
    private static final int DEADLINE = 18_000;

    static final class Place {
        final String name, address, longitude, latitude;
        Place(String name, String address, String longitude, String latitude) {
            this.name = name; this.address = address; this.longitude = longitude; this.latitude = latitude;
        }
    }

    static final class Result {
        final String status;
        final List<Place> places;
        Result(String status, List<Place> places) {
            this.status = status; this.places = Collections.unmodifiableList(new ArrayList<>(places));
        }
    }

    private static final Result ERROR = new Result("error", Collections.emptyList());
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger responses = new Messenger(new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message response) {
            if (response.what == AmapService.DONE && callback != null && response.arg1 == serial)
                deliver(unpack(response));
        }
    });
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound || closed || !SERVICE.equals(name)) return;
            broker = new Messenger(binder);
            send();
        }
        @Override public void onServiceDisconnected(ComponentName name) {
            broker = null;
            deliver(ERROR);
        }
        @Override public void onNullBinding(ComponentName name) { failedConnection(); }
        @Override public void onBindingDied(ComponentName name) { failedConnection(); }
    };

    private Messenger broker;
    private Consumer<Result> callback;
    private Runnable deadline;
    private String pending;
    private int serial;
    private boolean bound, closed;

    AmapClient(Activity activity) {
        context = activity.getApplicationContext();
    }

    void search(String query, Consumer<Result> consumer) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> search(query, consumer));
            return;
        }
        cancel();
        if (closed || consumer == null) return;
        callback = consumer;
        pending = AmapQuery.placeText(query);
        final int request = serial;
        if (pending == null) {
            main.post(() -> { if (request == serial) deliver(ERROR); });
            return;
        }
        deadline = () -> {
            if (request == serial && callback != null) {
                if (broker == null) unbind();
                deliver(ERROR);
            }
        };
        main.postDelayed(deadline, DEADLINE);
        if (broker != null) { send(); return; }
        if (bound) return;
        try {
            bound = context.bindService(new Intent(AmapService.ACTION).setComponent(SERVICE),
                    connection, Context.BIND_AUTO_CREATE);
        } catch (RuntimeException disconnected) { bound = false; }
        if (!bound) main.post(() -> { if (request == serial) deliver(ERROR); });
    }

    /** Drops prior callback/queued input; a request already dispatched to Amap is not recalled. */
    void cancel() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(this::cancel); return; }
        ++serial;
        pending = null;
        callback = null;
        if (deadline != null) main.removeCallbacks(deadline);
        deadline = null;
    }

    void close() {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(this::close); return; }
        closed = true;
        cancel();
        unbind();
    }

    private void failedConnection() {
        unbind();
        deliver(ERROR);
    }

    private void unbind() {
        broker = null;
        if (!bound) return;
        bound = false;
        try { context.unbindService(connection); } catch (RuntimeException alreadyUnbound) {}
    }

    private void send() {
        if (callback == null || pending == null || broker == null) return;
        Message request = Message.obtain(null, AmapService.SEARCH, serial, 0);
        request.replyTo = responses;
        Bundle data = new Bundle();
        data.putString("query", pending);
        pending = null;
        request.setData(data);
        try { broker.send(request); }
        catch (RemoteException | RuntimeException disconnected) {
            unbind();
            final int failed = serial;
            main.post(() -> { if (failed == serial) deliver(ERROR); });
        }
    }

    private void deliver(Result result) {
        Consumer<Result> current = callback;
        cancel();
        if (current != null) current.accept(result);
    }

    private static Result unpack(Message message) {
        try {
            Bundle data = message.getData();
            String status = data.getString("status", "error");
            if ("empty".equals(status) || "missing_key".equals(status))
                return new Result(status, Collections.emptyList());
            if (!"ok".equals(status)) return ERROR;
            ArrayList<String> fields = data.getStringArrayList("fields");
            if (fields == null || fields.isEmpty() || fields.size() > 12 || fields.size() % 4 != 0) return ERROR;
            ArrayList<Place> places = new ArrayList<>();
            for (int i = 0; i < fields.size(); i += 4) {
                places.add(new Place(fields.get(i), fields.get(i+1), fields.get(i+2), fields.get(i+3)));
            }
            return new Result("ok", places);
        } catch (RuntimeException malformed) { return ERROR; }
    }
}

