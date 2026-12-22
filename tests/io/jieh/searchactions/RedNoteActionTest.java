package io.jieh.searchactions;
public final class RedNoteActionTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(RedNoteAction.target("材料 测试").equals("xhsdiscover://search/result?keyword=%E6%9D%90%E6%96%99%20%E6%B5%8B%E8%AF%95"), "Chinese keyword");
        check(RedNoteAction.target("A+B & C").endsWith("A%2BB%20%26%20C"), "safe encoding");
        check("https://xhslink.com/a/abc".equals(RedNoteAction.target("xhslink.com/a/abc")), "official share links");
        check("https://www.xiaohongshu.com/explore/abc".equals(RedNoteAction.target("https://www.xiaohongshu.com/explore/abc")), "official note links");
        check(RedNoteAction.target("https://xiaohongshu.com.example.org/my") == null, "no hostname spoof");
        check(RedNoteAction.target("https://example.org/session?token=x") == null, "do not forward other web links");
        check(RedNoteAction.target("xhsdiscover://post/") == null, "do not forward arbitrary native schemes");
        check(RedNoteAction.target("a\nb") == null && RedNoteAction.target("") == null, "reject pasted multiline and blank");
        check(RedNoteAction.target("文档 example.org/abc?access=xyz") == null, "do not forward a pasted address with prose");
        check(RedNoteAction.target("内容「xhslink.com/abc」") == null, "mixed official link is not a search keyword");
        check(RedNoteAction.target("研究 Mo-5Re 1.5 mm") != null, "decimal in a normal keyword");
        check(RedNoteAction.target("search\u2028pasted") == null, "unicode line break");
        System.out.println("PASS 12 Xiaohongshu handoff cases");
    }
}
