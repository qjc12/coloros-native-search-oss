package io.jieh.searchactions;

import java.net.URI;
import java.net.URLDecoder;

public final class AmapQueryTest {
    public static void main(String[] args) throws Exception {
        check(AmapQuery.placeText(null) == null && AmapQuery.placeText("  ") == null);
        check("重".equals(AmapQuery.placeText("重")));
        check(AmapQuery.placeText("https://example.com") == null);
        check(AmapQuery.placeText("example.com") == null);
        check(AmapQuery.placeText("重庆|大学") == null);
        check(AmapQuery.placeText("重庆\n大学") == null);
        check(AmapQuery.placeText("1234") == null);
        for (String text : new String[]{"重", "重庆", "重庆大学", "重庆 大学", "A&B + C#校区"}) {
            URI nativeUri = URI.create(AmapQuery.nativeSearch(text));
            check("androidamap".equals(nativeUri.getScheme()) && "poi".equals(nativeUri.getHost()));
            check(text.equals(param(nativeUri, "keywords")) && param(nativeUri, "key") == null);
            check(param(nativeUri, "lat1") == null && param(nativeUri, "lon1") == null);
            URI web = URI.create(AmapQuery.webSearch(text));
            check("https".equals(web.getScheme()) && "uri.amap.com".equals(web.getHost()));
            check("/search".equals(web.getPath()) && text.equals(param(web, "keyword")));
            check("list".equals(param(web, "view")) && param(web, "key") == null);
        }
        check(AmapQuery.nativeSearch(" ") == null && AmapQuery.webSearch(" ") == null);
        System.out.println("PASS live-prefix, keyword escaping, search-only target and no-key checks");
    }

    private static String param(URI uri, String name) throws Exception {
        for (String part : uri.getRawQuery().split("&")) {
            if (part.startsWith(name + "=")) return URLDecoder.decode(part.substring(name.length() + 1), "UTF-8");
        }
        return null;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Amap query contract failed");
    }
}
