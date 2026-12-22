package io.jieh.searchactions;

import java.net.URI;
import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;

/** Pure request construction. This class does not send, store, or log search text. */
final class AmapQuery {
    private AmapQuery() {}

    static String placeText(String input) {
        if (input == null || input.length() > 120) return null;
        String text = input.trim();
        int n = text.codePointCount(0, text.length());
        if (n < 2 || n > 48) return null;
        if (text.contains("://") || text.contains("@") || text.contains("|")
                || text.startsWith("www.")) return null;
        boolean hasLetter = false;
        for (int i = 0; i < text.length();) {
            int c = text.codePointAt(i);
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                    || Character.getType(c) == Character.SURROGATE) return null;
            if (Character.isLetter(c)) hasLetter = true;
            i += Character.charCount(c);
        }
        return hasLetter ? text : null;
    }

    static URI places(String text, String key, String region) {
        String q = placeText(text);
        if (q == null || key == null || !key.matches("[A-Za-z0-9]{16,128}")) return null;
        String area = region == null ? "" : region.trim();
        if (!area.matches("[\\p{IsHan}0-9]{0,12}")) return null;
        return URI.create("https://restapi.amap.com/v5/place/text?keywords=" + encode(q)
                + "&page_size=3&page_num=1"
                + (area.isEmpty() ? "" : "&region=" + encode(area))
                + "&key=" + encode(key));
    }

    private static String encode(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
