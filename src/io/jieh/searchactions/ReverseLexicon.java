package io.jieh.searchactions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.regex.Pattern;

final class ReverseLexicon {
    private static final Pattern TERM = Pattern.compile("\\p{IsHan}{1,12}");

    static String normalize(String raw) {
        String text = raw == null ? "" : raw.trim();
        return TERM.matcher(text).matches() ? text : null;
    }

    static Map<String, String[]> read(InputStream data, Map<String, WordLexicon.Row> forward) throws IOException {
        Map<String, String[]> rows = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(data, StandardCharsets.UTF_8), 32768)) {
            String line;
            int scanned = 0;
            while ((line = reader.readLine()) != null && ++scanned <= 125000) {
                if (line.length() > 300 || line.startsWith("#")) continue;
                String[] cols = line.split("\t", -1);
                if (cols.length < 2 || cols.length > 4) continue;
                String key = normalize(cols[0]);
                if (key == null || rows.containsKey(key)) continue;
                LinkedHashSet<String> terms = new LinkedHashSet<>(3);
                for (int i=1; i<cols.length; i++) {
                    String english = WordLexicon.normalize(cols[i]);
                    if (english != null && forward.containsKey(english)) terms.add(english);
                }
                if (!terms.isEmpty()) rows.put(key, terms.toArray(new String[0]));
            }
        }
        return Collections.unmodifiableMap(rows);
    }

    static WordLexicon.Row result(String query, Map<String, String[]> reverse, Map<String, WordLexicon.Row> forward) {
        String[] candidates = reverse.get(query);
        if (candidates == null || candidates.length == 0) return null;
        WordLexicon.Row first = forward.get(candidates[0]);
        if (first == null) return null;
        StringBuilder sub = new StringBuilder(query);
        for (int i=1; i<candidates.length; i++)
            sub.append(i == 1 ? " · 也可：" : "、").append(candidates[i]);
        return new WordLexicon.Row(first.word, first.phonetic, sub.toString());
    }

    private ReverseLexicon() {}
}
