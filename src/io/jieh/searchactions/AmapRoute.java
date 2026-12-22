package io.jieh.searchactions;

import android.net.Uri;

/** Official route previews for GCJ-02 POIs. Origin is resolved by Amap. */
final class AmapRoute {
    private AmapRoute() {}

    static boolean validDestination(String lon, String lat, String name) {
        return coordinate(lon, 180) && coordinate(lat, 90) && name != null && !name.trim().isEmpty();
    }

    private static boolean coordinate(String value, int max) {
        return value != null && value.matches("-?[0-9]{1,3}(\\.[0-9]{1,12})?")
                && Math.abs(Double.parseDouble(value)) <= max;
    }

    // https://lbs.amap.com/api/amap-mobile/guide/android/route
    static Uri nativeUri(String lon, String lat, String name) {
        if (!validDestination(lon, lat, name)) return null;
        return new Uri.Builder().scheme("amapuri").authority("route").path("/plan/")
                .appendQueryParameter("sourceApplication", "原生搜索动作")
                .appendQueryParameter("dlon", lon)
                .appendQueryParameter("dlat", lat)
                .appendQueryParameter("dname", name)
                .appendQueryParameter("dev", "0")
                .appendQueryParameter("t", "0")
                .appendQueryParameter("m", "0").build();
    }

    // https://lbs.amap.com/api/uri-api/guide/travel/route
    static Uri webUri(String lon, String lat, String name) {
        if (!validDestination(lon, lat, name)) return null;
        return new Uri.Builder().scheme("https").authority("uri.amap.com").appendPath("navigation")
                .appendQueryParameter("to", lon + "," + lat + "," + name.replace(',', '，'))
                .appendQueryParameter("src", "SearchActions")
                .appendQueryParameter("coordinate", "gaode")
                .appendQueryParameter("mode", "car")
                .appendQueryParameter("callnative", "0").build();
    }
}
