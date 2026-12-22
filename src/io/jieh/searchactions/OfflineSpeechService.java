package io.jieh.searchactions;

import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.media.AudioAttributes;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The module owns the Android TTS connection so that its package visibility declaration
 * is applied. No network capability, setup intent, arbitrary text, or audio-file IPC.
 */
public final class OfflineSpeechService extends Service {
    private static final int MAX_ENGINES = 3;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> remainingEngines = new ArrayDeque<>();
    private final Set<String> seen = new HashSet<>();
    private TextToSpeech tts;
    private Runnable engineDeadline;
    private boolean initializing, listedEngines, destroyed;
    private int engineGeneration, utteranceSequence;
    private long lastRequest;
    private Job active;

    private final Binder broker = new Binder() {
        { attachInterface(null, SpeechWire.DESCRIPTOR); }

        @Override protected boolean onTransact(int operation, Parcel parcel, Parcel response, int flags)
                throws RemoteException {
            if (operation != SpeechWire.SPEAK && operation != SpeechWire.STOP)
                return super.onTransact(operation, parcel, response, flags);

            if (!allowedCaller(Binder.getCallingUid())) return true;
            try {
                parcel.enforceInterface(SpeechWire.DESCRIPTOR);
                IBinder reply = parcel.readStrongBinder();
                if (reply == null) return true;
                if (operation == SpeechWire.STOP) {
                    if (parcel.dataAvail() == 0) main.post(() -> stopFor(reply));
                } else {
                    int serial = parcel.readInt();
                    String word = SpeechRules.word(parcel.readString());
                    if (word != null && parcel.dataAvail() == 0)
                        main.post(() -> request(new Job(reply, serial, word)));
                }
            } catch (RuntimeException ignored) {
                // Ignore malformed and untrusted one-way transactions.
            }
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) {
        return intent != null && SpeechWire.ACTION.equals(intent.getAction()) ? broker : null;
    }

    @Override public boolean onUnbind(Intent intent) {
        release();
        return false;
    }

    @Override public void onDestroy() {
        destroyed = true;
        release();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private boolean allowedCaller(int uid) {
        if (uid == Process.myUid()) return true;
        try {
            PackageInfo host = getPackageManager().getPackageInfo(SpeechWire.HOST, 0);
            ApplicationInfo app = host.applicationInfo;
            // Do not trust a client-provided package name or a system-wide/shared UID.
            return app != null && app.uid == uid && host.sharedUserId == null
                    && (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Exception unknown) {
            return false;
        }
    }

    private final class Job {
        final IBinder client;
        final Messenger callback;
        final int serial;
        final String word;
        final IBinder.DeathRecipient death;
        String utteranceId;

        Job(IBinder client, int serial, String word) {
            this.client = client;
            this.callback = new Messenger(client);
            this.serial = serial;
            this.word = word;
            this.death = () -> main.post(() -> {
                if (active == this) stopFor(client);
            });
        }
    }

    private void request(Job next) {
        if (destroyed) return;
        long now = SystemClock.elapsedRealtime();
        if (lastRequest > 0 && now - lastRequest < 180L) {
            // The foreground UI normally rate-limits taps; replacing is safe even if it does not.
            if (active != null && !next.client.equals(active.client)) {
                status(next, SpeechWire.FAILED);
                return;
            }
        }
        lastRequest = now;
        forgetActive();
        stopAudio();
        active = next;
        try {
            next.client.linkToDeath(next.death, 0);
        } catch (RemoteException gone) {
            active = null;
            return;
        }
        if (initializing) return;
        if (tts != null) {
            pronounceOrTryAnother();
        } else {
            resetCandidates();
            startEngine(null);
        }
    }

    private void startEngine(String name) {
        if (active == null || destroyed) return;
        if (name != null) seen.add(name);
        int generation = ++engineGeneration;
        initializing = true;
        try {
            TextToSpeech.OnInitListener callback = status -> main.post(() -> initialized(generation, status));
            tts = name == null ? new TextToSpeech(this, callback) : new TextToSpeech(this, callback, name);
            engineDeadline = () -> initialized(generation, TextToSpeech.ERROR);
            main.postDelayed(engineDeadline, 2600L);
        } catch (RuntimeException unavailable) {
            tts = null;
            initialized(generation, TextToSpeech.ERROR);
        }
    }

    private void initialized(int generation, int readiness) {
        if (generation != engineGeneration || !initializing || destroyed) return;
        initializing = false;
        if (engineDeadline != null) main.removeCallbacks(engineDeadline);
        engineDeadline = null;
        if (active == null) {
            shutEngine();
            return;
        }
        if (!listedEngines && tts != null) discoverEngines();
        if (tts == null || readiness != TextToSpeech.SUCCESS) {
            nextEngine();
            return;
        }
        try {
            tts.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { deliver(generation, id, SpeechWire.STARTED); }
                @Override public void onDone(String id) { deliver(generation, id, SpeechWire.DONE); }
                @Override public void onError(String id) { deliver(generation, id, SpeechWire.FAILED); }
                @Override public void onError(String id, int errorCode) {
                    deliver(generation, id, SpeechWire.FAILED);
                }
            });
        } catch (RuntimeException brokenEngine) {
            nextEngine();
            return;
        }
        pronounceOrTryAnother();
    }

    private void discoverEngines() {
        listedEngines = true;
        try {
            String defaultEngine = tts.getDefaultEngine();
            if (defaultEngine != null) seen.add(defaultEngine);
            for (TextToSpeech.EngineInfo candidate : tts.getEngines()) {
                if (candidate != null && candidate.name != null && !candidate.name.isEmpty()
                        && !seen.contains(candidate.name) && !remainingEngines.contains(candidate.name)) {
                    remainingEngines.addLast(candidate.name);
                    if (remainingEngines.size() >= MAX_ENGINES - 1) break;
                }
            }
        } catch (RuntimeException ignored) {}
    }

    private void nextEngine() {
        shutEngine();
        String next = remainingEngines.pollFirst();
        if (active == null) return;
        if (next == null) {
            finish(SpeechWire.UNAVAILABLE);
            return;
        }
        startEngine(next);
    }

    private boolean isInstalledOffline(Voice voice) {
        Locale language = voice == null ? null : voice.getLocale();
        return language != null && voice.getName() != null && !voice.getName().isEmpty()
                && SpeechRules.installedEnglish(language.getLanguage(),
                        voice.isNetworkConnectionRequired(), voice.getFeatures());
    }

    private static int preference(Voice voice) {
        Locale locale = voice.getLocale();
        if (Locale.US.equals(locale)) return 0;
        if (Locale.UK.equals(locale)) return 1;
        return 2;
    }

    private void pronounceOrTryAnother() {
        Job job = active;
        if (tts == null || job == null) return;
        try {
            // Never set an unknown/default language (which can install voice data).
            // Enumerate, strictly filter, set the chosen voice, and verify it before speaking.
            Voice current = tts.getVoice();
            boolean selected = false;
            if (isInstalledOffline(current) && tts.setVoice(current) == TextToSpeech.SUCCESS) {
                Voice effective = tts.getVoice();
                selected = isInstalledOffline(effective) && current.getName().equals(effective.getName());
            }
            if (!selected) {
                Set<Voice> found = tts.getVoices();
                ArrayList<Voice> available = new ArrayList<>();
                if (found != null) for (Voice voice : found) if (isInstalledOffline(voice)) available.add(voice);
                available.sort(Comparator.comparingInt(OfflineSpeechService::preference)
                        .thenComparing(Voice::getQuality, Comparator.reverseOrder())
                        .thenComparing(Voice::getName));
                for (Voice voice : available) {
                    if (tts.setVoice(voice) != TextToSpeech.SUCCESS) continue;
                    Voice effective = tts.getVoice();
                    if (isInstalledOffline(effective) && voice.getName().equals(effective.getName())) {
                        selected = true;
                        break;
                    }
                }
            }
            if (!selected) {
                nextEngine();
                return;
            }
            job.utteranceId = "offline-word-" + (++utteranceSequence);
            if (tts.speak(job.word, TextToSpeech.QUEUE_FLUSH, null, job.utteranceId) != TextToSpeech.SUCCESS)
                finish(SpeechWire.FAILED);
        } catch (RuntimeException brokenEngine) {
            finish(SpeechWire.FAILED);
        }
    }

    private void deliver(int generation, String utterance, int event) {
        main.post(() -> {
            Job job = active;
            if (job == null || generation != engineGeneration || utterance == null || !utterance.equals(job.utteranceId)) return;
            if (event == SpeechWire.STARTED) status(job, event);
            else finish(event);
        });
    }

    private void finish(int event) {
        Job job = active;
        forgetActive();
        if (job != null) status(job, event);
    }

    private void status(Job job, int outcome) {
        try {
            job.callback.send(Message.obtain(null, outcome, job.serial, 0));
        } catch (RemoteException ignored) {}
    }

    private void stopFor(IBinder owner) {
        if (active != null && owner.equals(active.client)) {
            forgetActive();
            stopAudio();
        }
    }

    private void forgetActive() {
        Job previous = active;
        active = null;
        if (previous != null) {
            try { previous.client.unlinkToDeath(previous.death, 0); } catch (RuntimeException ignored) {}
        }
    }

    private void stopAudio() {
        if (tts != null && !initializing) {
            try { tts.stop(); } catch (RuntimeException ignored) {}
        }
    }

    private void shutEngine() {
        engineGeneration++;
        if (engineDeadline != null) main.removeCallbacks(engineDeadline);
        engineDeadline = null;
        stopAudio();
        if (tts != null) {
            try { tts.shutdown(); } catch (RuntimeException ignored) {}
        }
        tts = null;
        initializing = false;
    }

    private void resetCandidates() {
        remainingEngines.clear();
        seen.clear();
        listedEngines = false;
    }

    private void release() {
        forgetActive();
        shutEngine();
        resetCandidates();
    }
}
