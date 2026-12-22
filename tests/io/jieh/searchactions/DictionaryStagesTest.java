package io.jieh.searchactions;

import java.io.FileInputStream;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPInputStream;

public final class DictionaryStagesTest {
    private static void eq(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) throws Exception {
        Map<String, WordLexicon.Row> english;
        Map<String, String[]> reverse;
        Map<String, WordDetails.Row> details;
        long start = System.nanoTime();
        try (GZIPInputStream gzip = new GZIPInputStream(new FileInputStream("assets/offline_words.tsv.gz"))) {
            english = WordLexicon.read(gzip);
        }
        long en = System.nanoTime();
        try (GZIPInputStream gzip = new GZIPInputStream(new FileInputStream("assets/reverse_words.tsv.gz"))) {
            reverse = ReverseLexicon.read(gzip, english);
        }
        long zh = System.nanoTime();
        try (GZIPInputStream gzip = new GZIPInputStream(new FileInputStream("assets/word_details.tsv.gz"))) {
            details = WordDetails.read(gzip, english);
        }
        long full = System.nanoTime();
        OfflineDictionary.DictionaryData old = new OfflineDictionary.DictionaryData(english, reverse, details);
        OfflineDictionary.DictionaryData warmEnglish = new OfflineDictionary.DictionaryData(
                english, Collections.emptyMap(), Collections.emptyMap());
        OfflineDictionary.DictionaryData warmReverse = new OfflineDictionary.DictionaryData(
                english, reverse, Collections.emptyMap());
        String[] keys = {"creep", "fracture", "precipitates", "recrystalliztion", "应力", "蠕变", "再结晶"};
        for (String key : keys) {
            boolean isReverse = ReverseLexicon.normalize(key) != null;
            OfflineDictionary.Entry legacy = old.get(key);
            if (legacy == null) throw new AssertionError("Bad test fixture: " + key);
            OfflineDictionary.Entry overview = (isReverse ? warmReverse : warmEnglish).get(key, true, false);
            eq(overview.word, legacy.word);
            eq(overview.phonetic, legacy.phonetic);
            eq(overview.gloss, legacy.gloss);
            eq(overview.match, legacy.match);
            eq(overview.alternatives, legacy.alternatives);
            eq(overview.detail, "");
            eq(warmEnglish.withDetails(overview, isReverse, details).detail, legacy.detail);
        }
        eq(warmEnglish.get("不存在的条目", false, false), null);
        System.out.printf("PASS %d real-asset staged dictionary checks; desktop parsing ms (base/reverse/detail): %.1f / %.1f / %.1f%n",
                keys.length * 7 + 1, (en-start)/1e6, (zh-en)/1e6, (full-zh)/1e6);
    }
}
