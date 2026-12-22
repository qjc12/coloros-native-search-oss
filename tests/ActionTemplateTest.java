package io.jieh.searchactions;
public final class ActionTemplateTest {
    private static void eq(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError("Expected: " + expected + ", got " + actual);
    }
    public static void main(String[] args) {
        eq("https://www.baidu.com/s?wd=%E9%92%BC%20%26%20Re", Actions.templateUrl("https://www.baidu.com/s?wd={query}", "钼 & Re"));
        eq("https://example.org/find/a%2Fb%3F%23", Actions.templateUrl("https://example.org/find/{query}", "a/b?#"));
        eq(null, Actions.templateUrl("https://{query}.example.org/", "good"));
        eq(null, Actions.templateUrl("javascript:alert({query})", "1"));
        eq(null, Actions.templateUrl("https://example.org/?a={query}&b={query}", "test"));
        eq(null, Actions.templateUrl("https://example.org/?a=static", "test"));
        eq(null, Actions.templateUrl("https://user:password@example.org?q={query}", "test"));
        eq(null, Actions.templateUrl("https://example.org/q=bad spacing{query}", "test"));
        eq("http://127.0.0.1:8000/dict?q=Mo", Actions.templateUrl("http://127.0.0.1:8000/dict?q={query}", "Mo"));
        System.out.println("PASS 9 configurable-template cases");
    }
}
