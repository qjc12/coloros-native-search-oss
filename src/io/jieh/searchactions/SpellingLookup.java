package io.jieh.searchactions;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline one-edit dictionary suggestions, for missing English headwords only.
 *
 * This is not a general query corrector. It does not change the search box,
 * consult the network, read the dictionary corpus linearly, or make a second edit.
 */
final class SpellingLookup {
    private static final int MIN = 5;
    private static final int MAX = 36; // At most 1,934 direct map reads including the exact check.
    private static final int NORMAL = 10, REPEATED = 20, SWAP = 30;
    private static final String[] KEY_ROWS = {
        "qwertyuiop", "asdfghjkl", "zxcvbnm", "poiuytrewq", "lkjhgfdsa", "mnbvcxz"
    };
    // Limited tie-breaks, not a general claim about corpus frequency.
    private static final Set<String> MATERIAL = words(
            "alloy", "alloying", "anneal", "annealing", "carbide", "creep", "crystal",
            "crystalline", "deformation", "dislocation", "ductility", "diffusion",
            "embrittlement", "fracture", "grain", "irradiation", "metallurgy", "microstructure",
            "molybdenum", "precipitate", "precipitation", "quench", "quenching",
            "recrystallisation", "recrystallization", "segregation", "thermal",
            "toughness", "zirconium");
    private static final Set<String> COMMON = words(
            "because", "between", "browser", "change", "example", "first", "friend",
            "important", "information", "knowledge", "language", "learn", "learning",
            "little", "number", "other", "people", "problem", "receive", "right",
            "search", "something", "their", "these", "through", "translate", "understand",
            "useful", "which", "working", "world", "would");

    private SpellingLookup() {}

    static String suggest(String key, Map<String, WordLexicon.Row> forward) {
        if (forward == null || forward.isEmpty() || key == null || key.length() < MIN || key.length() > MAX)
            return null;
        String query = asciiWord(key);
        if (query == null || forward.containsKey(query)) return null;

        Map<String, Integer> candidates = new HashMap<>();
        char[] base = query.toCharArray();
        char[] added = new char[base.length + 1];
        for (int i = 0; i < base.length; i++) {
            char current = base[i];
            String left = query.substring(0, i), right = query.substring(i + 1);
            boolean repeated = i > 0 && base[i - 1] == current
                    || i + 1 < base.length && base[i + 1] == current;
            // Removing either copy in a run has the same result.
            if (i == 0 || base[i - 1] != current)
                check(forward, candidates, left + right, repeated ? REPEATED : NORMAL);

            if (i + 1 < base.length && current != base[i + 1]) {
                char next = base[i + 1];
                base[i] = next;
                base[i + 1] = current;
                check(forward, candidates, new String(base), SWAP);
                base[i + 1] = next;
            }
            for (char replacement = 'a'; replacement <= 'z'; replacement++) {
                if (replacement == current) continue;
                base[i] = replacement;
                check(forward, candidates, new String(base), NORMAL);
            }
            base[i] = current;
        }

        for (int i = 0; i <= base.length; i++) {
            System.arraycopy(base, 0, added, 0, i);
            System.arraycopy(base, i, added, i + 1, base.length - i);
            for (char insertion = 'a'; insertion <= 'z'; insertion++) {
                // If an insert makes a repeated run, the first index in that run is enough.
                if (i > 0 && base[i - 1] == insertion) continue;
                added[i] = insertion;
                boolean repeated = i < base.length && base[i] == insertion;
                check(forward, candidates, new String(added), repeated ? REPEATED : NORMAL);
            }
        }
        String best = null;
        int bestScore = 0;
        boolean ambiguous = false;
        for (Map.Entry<String, Integer> match : candidates.entrySet()) {
            int score = match.getValue();
            if (score > bestScore) {
                bestScore = score;
                best = match.getKey();
                ambiguous = false;
            } else if (score == bestScore) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : best;
    }

    private static void check(Map<String, WordLexicon.Row> forward, Map<String, Integer> candidates,
                              String candidate, int likelihood) {
        WordLexicon.Row row = forward.get(candidate);
        if (row == null || row.gloss == null || row.gloss.isEmpty() || looksLikeKeyboard(candidate)) return;
        int rating = likelihood + (MATERIAL.contains(candidate) ? 3 : COMMON.contains(candidate) ? 1 : 0);
        Integer prior = candidates.get(candidate);
        if (prior == null || rating > prior) candidates.put(candidate, rating);
    }

    private static String asciiWord(String input) {
        boolean vowel = false;
        char previous = 0;
        int run = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c >= 'A' && c <= 'Z') c = (char)(c + ('a' - 'A'));
            if (c < 'a' || c > 'z') return null;
            if (c == previous) {
                if (++run >= 4) return null;
            } else {
                run = 1;
                previous = c;
            }
            if (c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u' || c == 'y') vowel = true;
        }
        if (!vowel) return null;
        String lower = input.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http") || lower.startsWith("www") || looksLikeKeyboard(lower)) return null;
        return lower;
    }

    private static boolean looksLikeKeyboard(String word) {
        if (word.length() >= MIN) {
            for (String row : KEY_ROWS) if (row.contains(word)) return true;
        }
        return word.startsWith("qwert") || word.startsWith("asdfg") || word.startsWith("zxcvb");
    }

    private static Set<String> words(String... values) {
        return Collections.unmodifiableSet(new HashSet<>(Arrays.asList(values)));
    }
}
