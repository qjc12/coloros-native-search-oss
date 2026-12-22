package io.jieh.searchactions;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class WordLexiconTest {
    private static void eq(Object a, Object b) {
        if (!java.util.Objects.equals(a,b)) throw new AssertionError("Expected " + a + ", got " + b);
    }
    public static void main(String[] args) throws Exception {
        eq("creep",WordLexicon.normalize(" CREEP "));
        eq("don't",WordLexicon.normalize("Don’t"));
        eq("well-known",WordLexicon.normalize("well-known"));
        eq(null,WordLexicon.normalize("Let's go."));
        eq(null,WordLexicon.normalize("https://example.com/"));
        eq(null,WordLexicon.normalize("中文"));
        eq(null,WordLexicon.normalize("Creep123"));
        String text = "# test\ncreep\tkriːp\t缓慢移动\nresilient\trɪˈzɪliənt\t有韧性的\nmalformed\n";
        Map<String,WordLexicon.Row> m = WordLexicon.read(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        eq("kriːp",m.get("creep").phonetic);
        eq("蠕变（材料）；缓慢移动",m.get("creep").gloss);
        eq("有韧性的",m.get("resilient").gloss);
        eq(null,m.get("malformed"));
        System.out.println("PASS 11 offline dictionary cases");
    }
}
