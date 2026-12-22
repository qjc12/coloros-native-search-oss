package io.jieh.searchactions;

import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.zip.GZIPInputStream;

public final class InflectionLookupTest {
    private static int checks;

    private static void expect(Map<String, WordLexicon.Row> forward, String type, String lemma) {
        checks++;
        String candidate = InflectionLookup.base(type, forward);
        if (!Objects.equals(lemma, candidate))
            throw new AssertionError(type + " expected " + lemma + " got " + candidate);
    }

    private static void entry(Map<String, WordLexicon.Row> forward, String word, String gloss) {
        forward.put(word, new WordLexicon.Row(word, "", gloss));
    }

    public static void main(String[] args) throws Exception {
        Map<String, WordLexicon.Row> forward = new HashMap<>();
        entry(forward, "sinter", "n. 烧结物；vt. 烧结");
        entry(forward, "microcrack", "n. 微裂纹");
        entry(forward, "apply", "vt. 应用");
        entry(forward, "study", "n. 研究；v. 学习");
        entry(forward, "move", "v. 移动");
        entry(forward, "movie", "n. 电影");
        entry(forward, "watch", "n. 手表；v. 观看");
        entry(forward, "bus", "n. 公共汽车");
        entry(forward, "quiz", "n. 测验");
        entry(forward, "hero", "n. 英雄");
        entry(forward, "run", "v. 跑");
        entry(forward, "hop", "v. 跳跃");
        entry(forward, "hope", "v. 希望");
        entry(forward, "sing", "v. 唱");
        entry(forward, "singe", "v. 烧焦");
        entry(forward, "stress", "n. 应力；v. 强调");
        entry(forward, "commit", "vt. 提交");
        entry(forward, "travel", "vi. 旅行");
        entry(forward, "lie", "vi. 躺");
        entry(forward, "ski", "v. 滑雪");
        entry(forward, "creep", "蠕变（材料）；缓慢移动");
        entry(forward, "go", "v. 去");
        entry(forward, "take", "v. 带走");
        entry(forward, "matrix", "n. 基体");
        entry(forward, "lamella", "n. 片层");
        entry(forward, "axis", "n. 轴");
        entry(forward, "red", "adj. 红色的");

        expect(forward, "microcracks", "microcrack");
        expect(forward, "applies", "apply");
        expect(forward, "movies", "movie");
        expect(forward, "watches", "watch");
        expect(forward, "buses", "bus");
        expect(forward, "quizzes", "quiz");
        expect(forward, "heroes", "hero");
        expect(forward, "sintered", "sinter");
        expect(forward, "sintering", "sinter");
        expect(forward, "studied", "study");
        expect(forward, "moved", "move");
        expect(forward, "running", "run");
        expect(forward, "hopping", "hop");
        expect(forward, "hoping", "hope");
        expect(forward, "singing", "sing");
        expect(forward, "stressed", "stress");
        expect(forward, "committed", "commit");
        expect(forward, "travelling", "travel");
        expect(forward, "lying", "lie");
        expect(forward, "skied", "ski");
        expect(forward, "crept", "creep");
        expect(forward, "went", "go");
        expect(forward, "taken", "take");
        expect(forward, "matrices", "matrix");
        expect(forward, "lamellae", "lamella");
        expect(forward, "axes", "axis");
        expect(forward, "reds", null);
        expect(forward, "microcracking", null); // do not turn a noun-only record into a verb
        expect(forward, "qwerties", null);
        expect(forward, "再结晶", null);
        expect(forward, "https://example.org", null);
        expect(forward, "sintered specimens", null);
        expect(forward, "SINTERED", null); // normalization happens before this helper
        expect(forward, null, null);
        expect(null, "sintered", null);
        entry(forward, "sintered", "adj. 烧结的");
        expect(forward, "sintered", null); // an exact hit always wins at the caller
        entry(forward, "matrices", "n. 矩阵；基体（复数）");
        expect(forward, "matrices", null);

        if (args.length != 0) {
            Map<String, WordLexicon.Row> actual;
            try (GZIPInputStream in = new GZIPInputStream(new FileInputStream(args[0]))) {
                actual = WordLexicon.read(in);
            }
            expect(actual, "microsegregations", "microsegregation");
            expect(actual, "sinterabilities", "sinterability");
            expect(actual, "micropillars", "micropillar");
            expect(actual, "nanoindenters", "nanoindenter");
            expect(actual, "sintered", "sinter");
            expect(actual, "quenches", "quench");
            expect(actual, "recrystallizes", "recrystallize");
            expect(actual, "hoping", "hope");
            expect(actual, "geese", "goose");
            expect(actual, "axes", "axis");
            expect(actual, "microalloying", null);
            System.out.println("Verified actual retained dictionary (" + actual.size() + " entries).");
        }
        System.out.println("PASS " + checks + " inflection lookup cases");
    }
}
