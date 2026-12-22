package io.jieh.searchactions;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turn the known lexical section markers into headings without altering their text. */
final class DetailSections {
    private static final Pattern HEADING = Pattern.compile(
            "(?m)^(主要译法|更多中文释义|英文释义|材料语境)\\n");
    static final class Section {
        final String label, value;
        Section(String label, String value) { this.label = label; this.value = value; }
    }

    static List<Section> split(String detail, String overview) {
        List<Section> parts = new ArrayList<>(4);
        Matcher headings = HEADING.matcher(detail);
        int bodyStart = 0;
        String label = "详细释义";
        while (headings.find()) {
            append(parts, label, detail.substring(bodyStart, headings.start()), overview);
            label = "更多中文释义".equals(headings.group(1)) ? "中文释义" : headings.group(1);
            bodyStart = headings.end();
        }
        append(parts, label, detail.substring(bodyStart), overview);
        return parts;
    }

    /** Limit the inline card so the rest of the native results remain reachable. */
    static String inline(String detail, String overview, String alternatives) {
        List<Section> parts = split(detail, overview);
        StringBuilder out = new StringBuilder(220);
        for (Section part : parts) {
            if (out.length() >= 196) break;
            if (out.length() > 0) out.append('\n');
            out.append(part.label).append('：')
                    .append(part.value.replaceAll("[\\s\\u00a0]+", " ").trim());
        }
        if (out.length() == 0 && !alternatives.isEmpty() && !alternatives.equals(overview))
            out.append(alternatives.replaceAll("[\\s\\u00a0]+", " ").trim());
        if (out.length() == 0) out.append(overview.isEmpty() ? "暂无更多释义" : overview);
        String text = out.toString();
        return text.codePointCount(0, text.length()) <= 220 ? text
                : text.substring(0, text.offsetByCodePoints(0, 219)) + "…";
    }

    private static void append(List<Section> parts, String label, String raw, String overview) {
        String value = raw.trim();
        if (value.isEmpty() || value.equals(overview)) return;
        for (Section existing : parts) if (existing.value.equals(value)) return;
        parts.add(new Section(label, value));
    }

    private DetailSections() {}
}
