package io.jieh.searchactions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

final class WordDetails {
    static final class Row {
        final String chinese, english;
        Row(String chinese, String english) { this.chinese = chinese; this.english = english; }
    }

    static Map<String, Row> read(InputStream input, Map<String, WordLexicon.Row> forward) throws IOException {
        Map<String, Row> entries = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8), 32768)) {
            String line;
            int seen = 0;
            while ((line = reader.readLine()) != null && ++seen <= 50000) {
                if (line.length() > 3600 || line.startsWith("#")) continue;
                int first = line.indexOf('\t');
                int second = first < 0 ? -1 : line.indexOf('\t', first + 1);
                if (second < 0) continue;
                String key = WordLexicon.normalize(line.substring(0, first));
                if (key == null || !forward.containsKey(key) || entries.containsKey(key)) continue;
                String zh = clean(line.substring(first + 1, second));
                String en = clean(line.substring(second + 1));
                if (!zh.isEmpty() || !en.isEmpty()) entries.put(key, new Row(zh, en));
            }
        }
        return Collections.unmodifiableMap(entries);
    }

    private static String clean(String text) {
        return text.replace("\\n", "\n").replace("\\r", "").trim();
    }

    static String format(String key, Row details) {
        String context = materialContext(key);
        StringBuilder b = new StringBuilder();
        if (details != null && !details.chinese.isEmpty()) {
            b.append("更多中文释义\n").append(details.chinese);
        }
        if (details != null && !details.english.isEmpty()) {
            if (b.length() > 0) b.append("\n\n");
            b.append("英文释义\n").append(details.english);
        }
        if (context != null) {
            if (b.length() > 0) b.append("\n\n");
            b.append("材料语境\n").append(context);
        }
        return b.toString();
    }

    private static String materialContext(String key) {
        if ("creep".equals(key)) return "creep resistance：抗蠕变性\nsteady-state creep rate：稳态蠕变速率";
        if ("segregation".equals(key)) return "grain-boundary segregation：晶界偏聚\nsolute segregation：溶质偏聚";
        if ("precipitate".equals(key)) return "precipitate particles：析出颗粒\nprecipitation strengthening：析出强化";
        if ("irradiation".equals(key)) return "ion irradiation：离子辐照\nirradiation hardening：辐照硬化";
        if ("recrystallization".equals(key) || "recrystallisation".equals(key))
            return "static recrystallization：静态再结晶\nrecrystallized grain：再结晶晶粒";
        if ("ductility".equals(key)) return "tensile ductility：拉伸延性";
        if ("fracture".equals(key)) return "fracture toughness：断裂韧性\nintergranular fracture：沿晶断裂";
        return null;
    }

    private WordDetails() {}
}
