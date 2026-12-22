package io.jieh.searchactions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class ReverseLexiconTest {
    static ByteArrayInputStream data(String text) { return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)); }
    static void eq(Object a, Object b) { if (!java.util.Objects.equals(a,b)) throw new AssertionError(a + " != " + b); }
    public static void main(String[] args) throws Exception {
        eq("蠕变", ReverseLexicon.normalize(" 蠕变 "));
        eq("钼", ReverseLexicon.normalize("钼"));
        eq(null, ReverseLexicon.normalize("Hello"));
        eq(null, ReverseLexicon.normalize("你好，老师"));
        eq(null, ReverseLexicon.normalize("钼5"));
        Map<String, WordLexicon.Row> f = WordLexicon.read(data("creep\tkri:p\t蠕变\nhello\thəˈləʊ\t你好\nsegregation\tipa\t偏析\npartition\t\t偏析\n"));
        Map<String,String[]> r = ReverseLexicon.read(data(
           "蠕变\tcreep\tcreep\tmissing\n你好\thello\n偏析\tsegregation\tpartition\nbad\thello\n"), f);
        eq(3, r.size());
        eq("creep", ReverseLexicon.result("蠕变", r, f).word);
        eq("kri:p", ReverseLexicon.result("蠕变", r, f).phonetic);
        eq("偏析 · 也可：partition", ReverseLexicon.result("偏析", r, f).gloss);
        eq(null, ReverseLexicon.result("未知", r, f));
        System.out.println("PASS 10 Chinese reverse lookup cases");
    }
}
