package io.jieh.searchactions;

public final class RailHomeTest {
    private static final String FALLBACK = "https://www.bing.com/translator?text={query}";
    public static void main(String[] args) {
        String[][] cases = {
            {FALLBACK, "https://www.bing.com/translator"},
            {"https://example.org/translate?source=auto&text={query}#anchor", "https://example.org/translate"},
            {"https://example.org/lookup/{query}/more?source=local", "https://example.org/lookup/"},
            {"https://example.org/prefix-{query}", "https://example.org/"},
            {"https://example.org:7443/?q={query}", "https://example.org:7443/"},
            {"https://{query}.example.org/", "https://www.bing.com/translator"},
            {"file:///paste/{query}", "https://www.bing.com/translator"}
        };
        for (String[] test : cases) {
            if (!test[1].equals(RailHome.translation(test[0], FALLBACK))) throw new AssertionError(test[0]);
        }
        if (!RailHome.RED_NOTE.equals("xhsdiscover://home")) throw new AssertionError("home without query");
        System.out.println("PASS 8 blank-input launch route cases");
    }
}
