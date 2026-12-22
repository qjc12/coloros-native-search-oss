package io.jieh.searchactions;

import android.os.Bundle;
import java.util.ArrayList;

/** Local fixture test. Run using an Android runtime (not the stub-only SDK android.jar). */
public final class AmapDecodeTest {
    public static void main(String[] args) {
        status("{\"status\":\"0\",\"info\":\"service rejected request\"}", "error");
        status("{\"status\":1,\"count\":0}", "empty");
        status("{\"status\":\"1\",\"pois\":[]}", "empty");
        status("not json", "error");
        status("{\"status\":1,\"pois\":{}}", "error");
        Bundle response = AmapService.decode("{\"status\":1,\"pois\":["
                + "{\"name\":\"重庆大学\",\"address\":\"重庆市沙坪坝区\",\"location\":\"106.45,29.56\"},"
                + "{\"name\":\"missing coordinates\",\"address\":[],\"location\":\"999,29.56\"},"
                + "{\"name\":\"third\",\"location\":\"-106.45,-29.56\"},"
                + "{\"name\":\"must not be returned\",\"location\":\"106.45,29.56\"}]}");
        ArrayList<String> fields = response.getStringArrayList("fields");
        if (!"ok".equals(response.getString("status")) || fields == null || fields.size() != 12
            || !"重庆大学".equals(fields.get(0)) || !"106.45".equals(fields.get(2))
            || !"29.56".equals(fields.get(3)) || !fields.get(5).isEmpty()
            || !fields.get(6).isEmpty() || !fields.get(7).isEmpty()
            || !"-106.45".equals(fields.get(10)) || !"-29.56".equals(fields.get(11)))
            throw new AssertionError("unexpected fields from POI payload");
        System.out.println("6 synthetic Amap response checks passed (no network)");
    }

    private static void status(String body, String expected) {
        if (!expected.equals(AmapService.decode(body).getString("status"))) throw new AssertionError(expected);
    }
}

