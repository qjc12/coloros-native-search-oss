package io.jieh.searchactions;

import java.io.FileInputStream;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.GZIPInputStream;

public final class SpellingLookupTest {
    private static int cases;

    private static Map<String, WordLexicon.Row> words(String... inputs) {
        Map<String, WordLexicon.Row> map = new HashMap<>();
        for (String word : inputs) map.put(word, new WordLexicon.Row(word, "", "测试释义"));
        return map;
    }

    private static void check(String query, String expected, Map<String, WordLexicon.Row> dictionary) {
        String found = SpellingLookup.suggest(query, dictionary);
        if (!Objects.equals(found, expected))
            throw new AssertionError(query + ": expected " + expected + " but got " + found);
        cases++;
    }

    public static void main(String[] args) throws Exception {
        Map<String, WordLexicon.Row> fixture = words("material", "their", "thief", "tier",
                "cider", "rider", "recrystallization", "quick", "required", "jogging", "joking",
                "thermal", "thermyl", "qwerty", "example");
        check("materil", "material", fixture); // insert
        check("materrial", "material", fixture); // delete
        check("moterial", "material", fixture); // substitute
        check("materail", "material", fixture); // swap
        check("MATERAIL", "material", fixture);
        check("material", null, fixture); // existing headword
        check("thier", "their", fixture); // prefer the adjacent swap over less convincing edits
        check("xider", null, fixture); // tied
        check("joging", "jogging", fixture); // repeated-letter typo
        check("thermxl", "thermal", fixture); // narrow materials bias
        check("recrystalliztion", "recrystallization", fixture);
        check("redird", null, fixture); // more than one edit to required
        check("qwert", null, fixture);
        check("httpsgooglecom", null, fixture);
        check("wwwexample", null, fixture);
        check("example.com", null, fixture);
        check("example com", null, fixture);
        check("exa", null, fixture);
        check("钨合金", null, fixture);
        check(null, null, fixture);
        check("aaaaaaaa", null, fixture);

        final int[] calls = {0};
        Map<String, WordLexicon.Row> probe = new AbstractMap<String, WordLexicon.Row>() {
            @Override public boolean isEmpty() { return false; }
            @Override public boolean containsKey(Object key) { calls[0]++; return false; }
            @Override public WordLexicon.Row get(Object key) { calls[0]++; return null; }
            @Override public Set<Entry<String, WordLexicon.Row>> entrySet() {
                throw new AssertionError("Spelling lookup must not enumerate the dictionary");
            }
        };
        check("abcdefghijklmnopqrstuvwxyzabcdefghij", null, probe);
        if (calls[0] <= 0 || calls[0] > 1934)
            throw new AssertionError("Candidate checks outside bound: " + calls[0]);
        cases++;
        check("materil", null, Collections.emptyMap());

        if (args.length == 1) {
            Map<String, WordLexicon.Row> real;
            try (GZIPInputStream in = new GZIPInputStream(new FileInputStream(args[0]))) {
                real = WordLexicon.read(in);
            }
            if (real.size() < 50000)
                throw new AssertionError("Unexpected spelling corpus size: " + real.size());
            check("recrystalliztion", "recrystallization", real);
            check("crsytal", "crystal", real);
            check("segregaton", "segregation", real);
            check("qwert", null, real);
            check("recrystallization", null, real);
        }
        System.out.println("PASS " + cases + " spelling-suggestion cases (bounded candidate probes: " + calls[0] + ")");
    }
}
