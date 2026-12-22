package io.jieh.searchactions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class WordLexicon {
    private static final Pattern WORD = Pattern.compile("[A-Za-z]+(?:['-][A-Za-z]+)*");
    private static final Map<String, String> MATERIAL_GLOSSES;
    static {
        Map<String, String> items = new HashMap<>();
        items.put("creep", "蠕变（材料）；缓慢移动");
        items.put("segregation", "偏聚、偏析（材料）；分离");
        items.put("recrystallization", "再结晶");
        items.put("recrystallisation", "再结晶");
        items.put("irradiation", "辐照；照射");
        items.put("precipitate", "析出物（名词）；析出（动词）；沉淀");
        items.put("ductility", "延性；延展性");
        items.put("embrittlement", "脆化");
        items.put("dislocation", "位错（晶体）；脱位");
        items.put("toughness", "韧性；坚韧");
        items.put("quenching", "淬火；骤冷");
        items.put("annealing", "退火");
        MATERIAL_GLOSSES = Collections.unmodifiableMap(items);
    }

    static String normalize(String raw) {
        if (raw == null) return null;
        String word = raw.trim().replace('\u2019', '\'');
        if (word.length() == 0 || word.length() > 42 || !WORD.matcher(word).matches()) return null;
        return word.toLowerCase(Locale.ROOT);
    }

    static final class Row {
        final String word, phonetic, gloss;
        Row(String word, String phonetic, String gloss) {
            this.word = word; this.phonetic = phonetic; this.gloss = gloss;
        }
    }

    static Map<String, Row> read(InputStream data) throws IOException {
        Map<String, Row> result = new HashMap<>(42000);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(data, StandardCharsets.UTF_8), 32768)) {
            String line;
            int scanned = 0;
            while ((line = reader.readLine()) != null && ++scanned <= 65000) {
                if (line.startsWith("#") || line.length() > 1200) continue;
                if (line.startsWith("\ufeff")) line = line.substring(1);
                int a = line.indexOf('\t');
                int b = a < 0 ? -1 : line.indexOf('\t', a + 1);
                if (a <= 0 || b < 0) continue;
                String word = normalize(line.substring(0, a));
                if (word == null) continue;
                String phonetic = line.substring(a + 1, b).trim();
                String gloss = line.substring(b + 1).trim();
                if (gloss.isEmpty() || result.containsKey(word)) continue;
                result.put(word, new Row(word, phonetic, gloss));
            }
        }
        for (Map.Entry<String,String> e : MATERIAL_GLOSSES.entrySet()) {
            Row upstream = result.get(e.getKey());
            result.put(e.getKey(), new Row(e.getKey(), upstream == null ? "" : upstream.phonetic, e.getValue()));
        }
        return Collections.unmodifiableMap(result);
    }

    private WordLexicon() {}
}
