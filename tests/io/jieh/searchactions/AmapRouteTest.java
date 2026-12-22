package io.jieh.searchactions;

import android.net.Uri;
import java.util.Objects;

public final class AmapRouteTest {
    private static void eq(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) throw new AssertionError(actual + " != " + expected);
    }

    public static void main(String[] args) {
        String name = "重庆大学&校区,南门";
        Uri nativeUri = AmapRoute.nativeUri("106.47", "29.56", name);
        eq(nativeUri.getScheme(), "amapuri");
        eq(nativeUri.getHost(), "route");
        eq(nativeUri.getPath(), "/plan/");
        eq(nativeUri.getQueryParameter("sourceApplication"), "原生搜索动作");
        eq(nativeUri.getQueryParameter("dname"), name);
        eq(nativeUri.getQueryParameter("dlat"), "29.56");
        eq(nativeUri.getQueryParameter("dlon"), "106.47");
        eq(nativeUri.getQueryParameter("dev"), "0");
        eq(nativeUri.getQueryParameter("t"), "0");
        eq(nativeUri.getQueryParameter("slat"), null);
        eq(nativeUri.getQueryParameter("slon"), null);
        Uri web = AmapRoute.webUri("106.47", "29.56", name);
        eq(web.getScheme(), "https");
        eq(web.getHost(), "uri.amap.com");
        eq(web.getPath(), "/navigation");
        eq(web.getQueryParameter("to"), "106.47,29.56,重庆大学&校区，南门");
        eq(web.getQueryParameter("from"), null);
        eq(web.getQueryParameter("callnative"), "0");
        eq(AmapRoute.nativeUri("181", "29.56", name), null);
        eq(AmapRoute.nativeUri("106.47", "-91", name), null);
        eq(AmapRoute.webUri("106.47", "29.56&slat=0", name), null);
        eq(AmapRoute.webUri("106.47", "29.56", " "), null);
        System.out.println("PASS 21 Amap route URI checks");
    }
}
