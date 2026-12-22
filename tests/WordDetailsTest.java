package io.jieh.searchactions;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class WordDetailsTest {
    private static ByteArrayInputStream in(String s) { return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)); }
    private static void expect(boolean passed) { if (!passed) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        Map<String, WordLexicon.Row> f = WordLexicon.read(in("creep\tkri:p\t蠕变\nexample\teks\t示例\n"));
        Map<String, WordDetails.Row> d = WordDetails.read(in(
          "creep\t缓慢移动\\n蠕变\tmove slowly\\ndeform over time\n"
          + "example\t示例\t\noutside\t测试\ttest\n"), f);
        expect(d.size() == 2);
        expect(!d.containsKey("outside"));
        expect(d.get("creep").chinese.equals("缓慢移动\n蠕变"));
        expect(d.get("creep").english.contains("\ndeform"));
        expect(WordDetails.format("creep", d.get("creep")).contains("抗蠕变性"));
        expect(!WordDetails.format("example", d.get("example")).contains("英文释义"));
        expect(WordDetails.format("unknown", null).isEmpty());
        System.out.println("PASS 7 word detail checks");
    }
}
