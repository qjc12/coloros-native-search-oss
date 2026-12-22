package io.jieh.searchactions;

public class ActionsTest {
    private static void eq(Object expected,Object actual) {
        if (!java.util.Objects.equals(expected, actual))
            throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    public static void main(String[] args) {
        eq("https://example.com/", Actions.webUrl(" https://example.com/ "));
        eq("https://example.com/abc", Actions.webUrl("example.com/abc"));
        eq(null, Actions.webUrl("How do I get there?"));
        eq(null, Actions.webUrl("http://example.com:65536"));
        eq(null, Actions.webUrl("https://example.com @other.net"));
        eq(null, Actions.webUrl("https://example.com@other.net"));
        eq(null, Actions.webUrl("javascript:alert(1)"));
        eq(null, Actions.webUrl("https://example.com/\\bad"));
        eq(null, Actions.webUrl("https://example.com/\u202e"));
        eq("https://www.bing.com/search?q=%E9%92%BC%20%26%20Re", Actions.searchUrl("钼 & Re"));
        eq("https://translate.google.com/?sl=auto&tl=zh-CN&text=Can%20we%20go%3F&op=translate", Actions.translateUrl("Can we go?"));
        System.out.println("ActionsTest: 11 checks passed");
    }
}
