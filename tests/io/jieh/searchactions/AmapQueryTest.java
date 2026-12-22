package io.jieh.searchactions;

import java.net.URI;

public class AmapQueryTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    public static void main(String[] args) {
        check("重庆大学".equals(AmapQuery.placeText("重庆大学")));
        check("深圳北站".equals(AmapQuery.placeText(" 深圳北站 ")));
        check(AmapQuery.placeText(null) == null);
        check(AmapQuery.placeText("https://example.com") == null);
        check(AmapQuery.placeText("查\n资料") == null);
        check(AmapQuery.placeText("01012345678") == null);
        check(AmapQuery.placeText("地名|另一地点") == null);
        check(AmapQuery.places("重庆大学", "", "") == null);
        String fake = "00000000000000000000000000000000";
        check(AmapQuery.places("重庆大学", fake, "500100&key=bad") == null);
        URI uri = AmapQuery.places("重庆大学 & 校门", fake, "重庆市");
        check(uri != null && "restapi.amap.com".equals(uri.getHost()));
        check(uri.getRawQuery().contains("+%26+") && uri.getRawQuery().contains("page_size=3"));
        System.out.println("11 map request checks passed (no network)");
    }
}
