package io.jieh.searchactions;

import java.io.FileInputStream;
import java.util.Collections;
import java.util.Map;
import java.util.zip.GZIPInputStream;

public final class DictionaryRepairIntegrationTest {
    private static void require(OfflineDictionary.Entry got, String word, int match) {
        if (got == null || got.match != match || !word.equals(got.word))
            throw new AssertionError("expected " + word + "/" + match + "; actual "
                    + (got == null ? "none" : got.word + "/" + got.match));
    }

    public static void main(String[] args) throws Exception {
        Map<String, WordLexicon.Row> forward =
                WordLexicon.read(new GZIPInputStream(new FileInputStream("assets/offline_words.tsv.gz")));
        Map<String, String[]> reverse = ReverseLexicon.read(
                new GZIPInputStream(new FileInputStream("assets/reverse_words.tsv.gz")), forward);
        OfflineDictionary.DictionaryData data =
                new OfflineDictionary.DictionaryData(forward, reverse, Collections.emptyMap());
        require(data.get("precipitate"), "precipitate", OfflineDictionary.Entry.EXACT);
        require(data.get("precipitates"), "precipitate", OfflineDictionary.Entry.INFLECTION);
        require(data.get("recrystalliztion"), "recrystallization", OfflineDictionary.Entry.SUGGESTION);
        require(data.get("gfift"), "gift", OfflineDictionary.Entry.SUGGESTION);
        require(data.get("微裂纹"), "microcrack", OfflineDictionary.Entry.EXACT);
        if (data.get("recrystalliztion", false) != null || data.get("微裂呅") != null
                || data.get("xyqjxrz") != null) throw new AssertionError("no speculative result");
        System.out.println("PASS 8 live-asset dictionary resolution cases");
    }
}
