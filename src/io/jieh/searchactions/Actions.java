package io.jieh.searchactions;

import java.net.URI;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.regex.Pattern;

final class Actions {
    private Actions() {}
    private static final Pattern PLAIN_HOST = Pattern.compile(
        "(?i)^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:[a-z]{2,63}|xn--[a-z0-9-]{1,59})(?::[0-9]{1,5})?(?:[/?#].*)?$");

    static String clean(String raw) {
        if (raw == null) return "";
        return raw.trim();
    }

    static String webUrl(String raw) {
        String text = clean(raw);
        if (text.isEmpty() || text.length() > 4096 || text.indexOf('\\') >= 0) return null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT) return null;
        }
        String low = text.toLowerCase(Locale.ROOT);
        if (!low.startsWith("http://") && !low.startsWith("https://")) {
            if (!PLAIN_HOST.matcher(text).matches()) return null;
            text = "https://" + text;
        }
        try {
            URI u = new URI(text);
            if (u.getHost() == null || u.getRawUserInfo() != null || u.getPort() > 65535) return null;
            return u.toASCIIString();
        } catch (Exception e) {
            return null;
        }
    }

    private static String encoded(String raw) {
        String text = clean(raw);
        if (text.length() > 4096) text = text.substring(0, 4096);
        try {
            return URLEncoder.encode(text, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static String templateUrl(String template, String raw) {
        if (template == null) return null;
        String t = template.trim();
        if (t.length() > 2048) return null;
        String placeholder = "{query}";
        int at = t.indexOf(placeholder);
        if (at == -1 || t.indexOf(placeholder, at + placeholder.length()) != -1) return null;
        String low = t.toLowerCase(Locale.ROOT);
        int scheme = low.startsWith("https://") ? 8 : low.startsWith("http://") ? 7 : -1;
        if (scheme < 0) return null;
        int authorityEnd = t.length();
        for (int i = scheme; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '/' || c == '?' || c == '#') { authorityEnd = i; break; }
        }
        if (at < authorityEnd) return null;
        String finalUrl = t.substring(0, at) + encoded(raw) + t.substring(at + placeholder.length());
        return webUrl(finalUrl);
    }

    static String searchUrl(String raw) {
        return "https://www.bing.com/search?q=" + encoded(raw);
    }

    static String translateUrl(String raw) {
        return "https://translate.google.com/?sl=auto&tl=zh-CN&text=" + encoded(raw) + "&op=translate";
    }
}
