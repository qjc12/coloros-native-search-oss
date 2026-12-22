package io.jieh.searchactions;

import java.net.URLEncoder;
import java.io.UnsupportedEncodingException;

/** Pure request construction. This class does not send, store, or log search text. */
final class AmapQuery {
    private AmapQuery() {}

    static String placeText(String input) {
        if (input == null || input.length() > 120) return null;
        String text = input.trim();
        int n = text.codePointCount(0, text.length());
        if (n < 1 || n > 48) return null;
        if (Actions.webUrl(text) != null || text.contains("://") || text.contains("@") || text.contains("|")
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

    // https://lbs.amap.com/api/amap-mobile/guide/android/search
    static String nativeSearch(String input) {
        String q = placeText(input);
        return q == null ? null : "androidamap://poi?sourceApplication=SearchActions&keywords="
                + encode(q) + "&dev=0";
    }

    // https://lbs.amap.com/api/uri-api/guide/search/search
    static String webSearch(String input) {
        String q = placeText(input);
        return q == null ? null : "https://uri.amap.com/search?keyword="
                + encode(q) + "&view=list&src=SearchActions&callnative=0";
    }

    private static String encode(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }
}
