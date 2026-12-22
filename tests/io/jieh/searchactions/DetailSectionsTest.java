package io.jieh.searchactions;

import java.util.List;

public final class DetailSectionsTest {
    public static void main(String[] args) {
        if (!DetailSections.split("", "").isEmpty()) throw new AssertionError("empty sections");
        List<DetailSections.Section> s = DetailSections.split(
                "主要译法\n蠕变\n\n更多中文释义\nn. 蠕变\nvi. 缓慢移动\n\n英文释义\nmove slowly\n\n材料语境\ncreep resistance：抗蠕变性", "蠕变");
        if (s.size() != 3 || !s.get(0).label.equals("中文释义")
                || !s.get(0).value.equals("n. 蠕变\nvi. 缓慢移动")
                || !s.get(1).label.equals("英文释义") || !s.get(2).label.equals("材料语境"))
            throw new AssertionError("named sections or overview duplicate");
        if (!DetailSections.split("plain text", "").get(0).value.equals("plain text"))
            throw new AssertionError("unstructured detail is kept");
        if (DetailSections.split("英文释义\na\n\n材料语境\na", "").size() != 1)
            throw new AssertionError("no repeated blocks");
        String inline = DetailSections.inline("主要译法\n蠕变\n\n英文释义\nmove\nslowly", "蠕变", "");
        if (!"英文释义：move slowly".equals(inline))
            throw new AssertionError("inline skips repeated overview and folds whitespace");
        if (!"另一个候选".equals(DetailSections.inline("", "", "另一个候选")))
            throw new AssertionError("inline can use alternatives without a detailed entry");
        if (!"暂无更多释义".equals(DetailSections.inline("", "", "")))
            throw new AssertionError("inline empty fallback");
        StringBuilder supplementary = new StringBuilder();
        for (int i = 0; i < 280; i++) supplementary.appendCodePoint(0x1F4D6);
        String longText = DetailSections.inline(supplementary.toString(), "", "");
        if (longText.codePointCount(0, longText.length()) != 220 || !longText.endsWith("…"))
            throw new AssertionError("inline cap preserves code point boundaries");
        System.out.println("PASS dictionary detail sections");
    }
}
