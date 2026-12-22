package io.jieh.searchactions;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

final class RedNoteAction {
    static final String PACKAGE = "com.xingin.xhs";
    private static final Pattern MIXED_ADDRESS = Pattern.compile(
            "(?i)(?:^|[^a-z0-9_-])(?:[a-z0-9][a-z0-9-]{0,62}\\.)+[a-z]{2,63}(?![a-z0-9_-])");

    static String target(String input) {
        String query = Actions.clean(input);
        if (query.isEmpty()) return null;
        String web = Actions.webUrl(query);
        if (web != null) {
            URI parsed = URI.create(web);
            String host = parsed.getHost().toLowerCase(Locale.ROOT);
            boolean official = host.equals("xiaohongshu.com") || host.equals("www.xiaohongshu.com")
                    || host.equals("xhslink.com") || host.equals("www.xhslink.com");
            return official && "https".equals(parsed.getScheme().toLowerCase(Locale.ROOT))
                    && (parsed.getPort() == -1 || parsed.getPort() == 443) ? web : null;
        }
        // Never forward input that looks like a different URI, a pasted block
        // or a link with accompanying private text. This action is keyword-only.
        if (query.length() > 240 || query.contains("://") || MIXED_ADDRESS.matcher(query).find()) return null;
        for (int i = 0; i < query.length(); ++i) {
            char c = query.charAt(i);
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                    || c == '\u2028' || c == '\u2029') return null;
        }
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20");
            return "xhsdiscover://search/result?keyword=" + encoded;
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private RedNoteAction() {}
}
