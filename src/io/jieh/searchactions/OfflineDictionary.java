package io.jieh.searchactions;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Map;
import java.util.function.Consumer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class OfflineDictionary {
    private static final String ASSET = "offline_words.tsv.gz";
    private static final String REVERSE = "reverse_words.tsv.gz";
    private static final String DETAILS = "word_details.tsv.gz";
    private static final String MODULE = "io.jieh.searchactions.maps";
    private static final Object LOCK = new Object();
    private static volatile String apkPath;
    private static volatile DictionaryData loaded;
    // Each index is built once, by its own bounded worker, only if used.
    private static volatile DictionaryData reverseLoaded;
    private static volatile Map<String, WordDetails.Row> detailsLoaded;
    private static final ArrayList<Pending> pending = new ArrayList<>();
    private static boolean loading;

    static final class Entry {
        static final int EXACT = 0, INFLECTION = 1, SUGGESTION = 2;
        final String word, phonetic, gloss, detail, alternatives;
        final int match;
        Entry(WordLexicon.Row r, String detail, String alternatives, int match) {
            word = r.word;
            phonetic = r.phonetic;
            gloss = r.gloss;
            this.detail = detail;
            this.alternatives = alternatives;
            this.match = match;
        }
    }

    static final class DictionaryData {
        final Map<String, WordLexicon.Row> forward;
        final Map<String, String[]> reverse;
        final Map<String, WordDetails.Row> details;
        DictionaryData(Map<String, WordLexicon.Row> forward, Map<String, String[]> reverse,
                       Map<String, WordDetails.Row> details) {
            this.forward = forward; this.reverse = reverse; this.details = details;
        }
        Entry get(String key) {
            return get(key, true);
        }
        Entry get(String key, boolean tryFallback) {
            return get(key, tryFallback, true);
        }
        Entry get(String key, boolean tryFallback, boolean includeDetail) {
            boolean isReverse = ReverseLexicon.normalize(key) != null;
            WordLexicon.Row row = isReverse ? ReverseLexicon.result(key, reverse, forward) : forward.get(key);
            int match = Entry.EXACT;
            if (row == null && tryFallback && !isReverse && !forward.isEmpty()) {
                String base = InflectionLookup.base(key, forward);
                if (base != null) {
                    row = forward.get(base);
                    match = Entry.INFLECTION;
                }
                if (row == null) {
                    String guessed = SpellingLookup.suggest(key, forward);
                    if (guessed != null) {
                        row = forward.get(guessed);
                        match = Entry.SUGGESTION;
                    }
                }
            }
            if (row == null) return null;
            StringBuilder alternatives = new StringBuilder();
            String[] candidates = isReverse ? reverse.get(key) : null;
            if (candidates != null) for (int i = 1; i < candidates.length; i++) {
                WordLexicon.Row alt = forward.get(candidates[i]);
                if (alt == null) continue;
                if (alternatives.length() > 0) alternatives.append("\n");
                alternatives.append(alt.word);
                if (!alt.phonetic.isEmpty()) alternatives.append("  ").append(alt.phonetic);
                alternatives.append("：").append(alt.gloss);
            }
            Entry overview = new Entry(row, "", alternatives.toString(), match);
            return includeDetail ? withDetails(overview, isReverse, details) : overview;
        }

        Entry withDetails(Entry overview, boolean isReverse, Map<String, WordDetails.Row> data) {
            String detail = WordDetails.format(overview.word, data.get(overview.word));
            if (isReverse) {
                WordLexicon.Row main = forward.get(overview.word);
                if (main != null && !main.gloss.isEmpty() && !main.gloss.equals(overview.gloss))
                    detail = "主要译法\n" + main.gloss + (detail.isEmpty() ? "" : "\n\n" + detail);
            }
            return new Entry(new WordLexicon.Row(overview.word, overview.phonetic, overview.gloss),
                    detail, overview.alternatives, overview.match);
        }
    }

    private static final class Pending {
        final String key;
        final Consumer<Entry> callback;
        Pending(String key, Consumer<Entry> callback) { this.key = key; this.callback = callback; }
    }

    private OfflineDictionary() {}
    static String normalize(String q) {
        String en = WordLexicon.normalize(q);
        return en == null ? ReverseLexicon.normalize(q) : en;
    }
    static void setApkPath(String path) { apkPath = path; }

    static void lookup(Activity a, String q, Consumer<Entry> onResult) {
        if (onResult == null) return;
        String word = normalize(q);
        if (word == null || a == null) { deliver(onResult, null); return; }
        Context app = a.getApplicationContext();
        DictionaryData present = loaded;
        if (present != null) { lookupLoaded(app, present, word, onResult); return; }
        synchronized (LOCK) {
            if (loaded != null) { lookupLoaded(app, loaded, word, onResult); return; }
            // Keep only a bounded set of transient callbacks during the first load.
            if (pending.size() >= 8) pending.remove(0);
            pending.add(new Pending(word, onResult));
            if (loading) return;
            loading = true;
        }
        Thread reader = new Thread(() -> load(app), "fk-word-reader");
        reader.setDaemon(true);
        reader.start();
    }

    private static ThreadPoolExecutor worker(String name) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(2), job -> {
                    Thread t = new Thread(job, name);
                    t.setDaemon(true);
                    return t;
                }, new ThreadPoolExecutor.DiscardOldestPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private static final class RepairQueue {
        static final ThreadPoolExecutor WORK = worker("fk-word-repair");
    }

    private static final class ReverseQueue {
        static final ThreadPoolExecutor WORK = worker("fk-word-reverse");
    }

    private static final class DetailQueue {
        static final ThreadPoolExecutor WORK = worker("fk-word-detail");
    }

    private static void lookupLoaded(Context context, DictionaryData data,
                                     String key, Consumer<Entry> callback) {
        if (ReverseLexicon.normalize(key) != null) {
            DictionaryData reverse = reverseLoaded;
            if (reverse != null) {
                deliver(callback, reverse.get(key, false, false));
            } else {
                ReverseQueue.WORK.execute(() -> {
                    if (reverseLoaded == null) reverseLoaded = readReverse(context, data.forward);
                    deliver(callback, reverseLoaded.get(key, false, false));
                });
            }
            return;
        }
        Entry exact = data.get(key, false, false);
        if (exact != null) {
            deliver(callback, exact);
            return;
        }
        // Only misses need a fallback; never block the host input thread.
        RepairQueue.WORK.execute(() -> deliver(callback, data.get(key, true, false)));
    }

    static void lookupDetails(Activity activity, String key, Entry overview, Consumer<Entry> callback) {
        DictionaryData present = loaded;
        if (activity == null || present == null || overview == null) return;
        Context context = activity.getApplicationContext();
        boolean reverse = ReverseLexicon.normalize(key) != null;
        DetailQueue.WORK.execute(() -> {
            if (detailsLoaded == null) detailsLoaded = readDetails(context, present.forward);
            deliver(callback, present.withDetails(overview, reverse, detailsLoaded));
        });
    }

    private static void load(Context context) {
        Map<String, WordLexicon.Row> entries = Collections.emptyMap();
        try (InputStream raw = openAsset(context, ASSET);
             GZIPInputStream gzip = new GZIPInputStream(new BufferedInputStream(raw), 32768)) {
            entries = WordLexicon.read(gzip);
            SearchHook.log("离线词库已加载，条目=" + entries.size());
        } catch (Exception failed) {
            SearchHook.log("离线词库不可用：" + failed.getClass().getSimpleName());
        }
        DictionaryData first = new DictionaryData(entries, Collections.emptyMap(), Collections.emptyMap());
        synchronized (LOCK) {
            // Queue older cold-start requests before publishing the warm path.
            // A newer keystroke must not be displaced by replay of an older request.
            for (Pending item : pending) lookupLoaded(context, first, item.key, item.callback);
            pending.clear();
            loaded = first;
            loading = false;
        }
    }

    private static DictionaryData readReverse(Context context, Map<String, WordLexicon.Row> forward) {
        Map<String, String[]> reverse = Collections.emptyMap();
        try (InputStream raw = openAsset(context, REVERSE);
             GZIPInputStream gzip = new GZIPInputStream(new BufferedInputStream(raw), 32768)) {
            reverse = ReverseLexicon.read(gzip, forward);
            SearchHook.log("中文反查索引已加载，条目=" + reverse.size());
        } catch (Exception failed) {
            SearchHook.log("中文反查词库不可用：" + failed.getClass().getSimpleName());
        }
        return new DictionaryData(forward, reverse, Collections.emptyMap());
    }

    private static Map<String, WordDetails.Row> readDetails(Context context, Map<String, WordLexicon.Row> forward) {
        try (InputStream raw = openAsset(context, DETAILS);
             GZIPInputStream gzip = new GZIPInputStream(new BufferedInputStream(raw), 32768)) {
            return WordDetails.read(gzip, forward);
        } catch (Exception failed) {
            SearchHook.log("词条详情不可用，保留简明模式");
            return Collections.emptyMap();
        }
    }

    private static InputStream openAsset(Context context, String asset) throws IOException {
        // LSPosed tells the module its own APK path; only the fixed dictionary entry is read.
        String path = apkPath;
        if (path != null) {
            ZipFile created = null;
            try {
                created = new ZipFile(path);
                ZipEntry entry = created.getEntry("assets/" + asset);
                if (entry == null) throw new IOException("Dictionary asset missing");
                final ZipFile zip = created;
                InputStream local = zip.getInputStream(entry);
                return new FilterInputStream(local) {
                    @Override public void close() throws IOException {
                        try { super.close(); } finally { zip.close(); }
                    }
                };
            } catch (Exception failure) {
                if (created != null) try { created.close(); } catch (IOException ignored) {}
            }
        }
        ClassLoader loader = OfflineDictionary.class.getClassLoader();
        if (loader != null) {
            InputStream source = loader.getResourceAsStream("assets/" + asset);
            if (source != null) return source;
        }
        try {
            return context.createPackageContext(MODULE, 0).getAssets().open(asset);
        } catch (Exception e) {
            throw new IOException("No module dictionary asset", e);
        }
    }

    private static final class Dispatch {
        // Keep Handler creation out of zygote initialization.
        static final Handler MAIN = new Handler(Looper.getMainLooper());
    }

    private static void deliver(Consumer<Entry> callback, Entry result) {
        Dispatch.MAIN.post(() -> callback.accept(result));
    }
}
