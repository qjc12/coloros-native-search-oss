package io.jieh.searchactions;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded fallback for common English word forms not already in the dictionary. */
final class InflectionLookup {
    private static final int NOUN = 1, VERB = 2;
    private static final int MAX_CANDIDATES = 5;
    private static final Pattern POS = Pattern.compile(
            "(?:^|[;；\\n])\\s*(?:\\[[^\\]]{1,16}\\]\\s*)?"
            + "(n|noun|v|vi|vt|verb|a|adj|ad|adv|r|s|prep|pron|conj|"
            + "interj|int|aux|num|abbr|pl|art|det)\\.\\s*", Pattern.CASE_INSENSITIVE);
    private static final Map<String, Form> IRREGULAR = irregular();

    private InflectionLookup() {}

    /**
     * Return a dictionary lemma for an absent normalized English key, or null.
     * An exact entry is never replaced, even if it could also be an inflection.
     */
    static String base(String key, Map<String, WordLexicon.Row> forward) {
        if (key == null || forward == null || key.length() > 42) return null;
        String word = WordLexicon.normalize(key);
        if (word == null || !word.equals(key) || forward.containsKey(word)) return null;

        Form irreg = IRREGULAR.get(word);
        if (irreg != null && compatible(forward.get(irreg.lemma), irreg.pos) != 0) return irreg.lemma;
        int n = word.length();
        if (n < 4) return null;
        Candidates choice;
        if (word.endsWith("'s")) {
            choice = new Candidates(forward, NOUN);
            choice.add(word.substring(0, n - 2));
        } else if (word.endsWith("ing") && n > 4) {
            String stem = word.substring(0, n - 3);
            choice = new Candidates(forward, VERB);
            if (isSilentEContext(stem)) choice.add(stem + "e");
            choice.add(stem);
            choice.add(undouble(stem));
            choice.add(stem + "e");
        } else if (word.endsWith("ed")) {
            choice = new Candidates(forward, VERB);
            if (word.endsWith("ied")) choice.add(word.substring(0, n - 3) + "y");
            choice.add(word.substring(0, n - 1)); // agreed → agree
            String stem = word.substring(0, n - 2);
            choice.add(stem);
            choice.add(undouble(stem));
        } else if (word.endsWith("s") && !word.endsWith("ss")) {
            choice = new Candidates(forward, NOUN | VERB);
            String simple = word.substring(0, n - 1);
            if (word.endsWith("ies")) choice.add(word.substring(0, n - 3) + "y");
            if (word.endsWith("es") && n > 4) {
                String stem = word.substring(0, n - 2);
                if (stem.endsWith("ch") || stem.endsWith("sh") || stem.endsWith("ss")
                        || stem.endsWith("x") || stem.endsWith("z")) choice.add(stem);
                if (stem.endsWith("zz")) choice.add(undouble(stem));
                choice.add(simple);
                if (stem.endsWith("o") || stem.endsWith("s")) choice.add(stem);
            } else {
                choice.add(simple);
            }
        } else {
            return null;
        }
        return choice.best();
    }

    private static String undouble(String stem) {
        int n = stem.length();
        if (n < 4) return null;
        char last = stem.charAt(n - 1);
        return last == stem.charAt(n - 2) && consonant(last) ? stem.substring(0, n - 1) : null;
    }

    /** In CVC spelling, the undoubled -ing form is often from a silent-e verb. */
    private static boolean isSilentEContext(String stem) {
        int n = stem.length();
        if (n < 3) return false;
        char last = stem.charAt(n - 1);
        return consonant(last) && last != 'w' && last != 'x' && last != 'y'
                && "aeiou".indexOf(stem.charAt(n - 2)) >= 0 && consonant(stem.charAt(n - 3));
    }

    private static boolean consonant(char c) {
        return c >= 'a' && c <= 'z' && "aeiou".indexOf(c) < 0;
    }

    /** 2 = a matching explicit part of speech; 1 = unlabelled; 0 = incompatible. */
    private static int compatible(WordLexicon.Row row, int expected) {
        if (row == null || row.gloss == null || row.gloss.isEmpty()) return 0;
        String gloss = row.gloss.length() > 512 ? row.gloss.substring(0, 512) : row.gloss;
        Matcher matcher = POS.matcher(gloss);
        boolean any = false;
        while (matcher.find()) {
            any = true;
            String part = matcher.group(1).toLowerCase(java.util.Locale.ROOT);
            if ((expected & NOUN) != 0 && ("n".equals(part) || "noun".equals(part)
                    || "abbr".equals(part))) return 2;
            if ((expected & VERB) != 0 && ("v".equals(part) || "vi".equals(part)
                    || "vt".equals(part) || "verb".equals(part))) return 2;
        }
        return any ? 0 : 1;
    }

    private static final class Candidates {
        final Map<String, WordLexicon.Row> dictionary;
        final int expected;
        final String[] seen = new String[MAX_CANDIDATES];
        String explicit;
        String unlabelled;
        int length;

        Candidates(Map<String, WordLexicon.Row> dictionary, int expected) {
            this.dictionary = dictionary;
            this.expected = expected;
        }

        void add(String candidate) {
            if (candidate == null || candidate.length() < 3 || explicit != null
                    || length >= MAX_CANDIDATES) return;
            for (int i = 0; i < length; i++) if (candidate.equals(seen[i])) return;
            seen[length++] = candidate;
            int trusted = compatible(dictionary.get(candidate), expected);
            if (trusted == 2) explicit = candidate;
            else if (trusted == 1 && unlabelled == null) unlabelled = candidate;
        }

        String best() { return explicit != null ? explicit : unlabelled; }
    }

    private static final class Form {
        final String lemma;
        final int pos;
        Form(String lemma, int pos) { this.lemma = lemma; this.pos = pos; }
    }

    private static Map<String, Form> irregular() {
        Map<String, Form> out = new HashMap<>();
        // Conventional irregular forms, not a general stemmer. Exact entries
        // (e.g. saw = an implement) always remain ahead of this lookup.
        String nouns = "man:men woman:women child:children mouse:mice goose:geese"
                + " tooth:teeth foot:feet person:people ox:oxen louse:lice die:dice"
                + " analysis:analyses axis:axes basis:bases crisis:crises thesis:theses"
                + " parenthesis:parentheses hypothesis:hypotheses synthesis:syntheses"
                + " criterion:criteria phenomenon:phenomena matrix:matrices index:indices"
                + " appendix:appendices vertex:vertices cortex:cortices"
                + " datum:data medium:media spectrum:spectra stratum:strata"
                + " bacterium:bacteria curriculum:curricula memorandum:memoranda"
                + " maximum:maxima minimum:minima ovum:ova genus:genera corpus:corpora"
                + " nucleus:nuclei stimulus:stimuli radius:radii fungus:fungi"
                + " cactus:cacti syllabus:syllabi alumnus:alumni"
                + " formula:formulae antenna:antennae larva:larvae vertebra:vertebrae"
                + " lamella:lamellae alga:algae";
        String verbs = "be:am,is,are,was,were,been,being have:has,had,having"
                + " do:does,did,done,doing go:goes,went,gone"
                + " come:came overcome:overcame become:became"
                + " make:made see:saw,seen give:gave,given take:took,taken"
                + " get:got,gotten know:knew,known think:thought"
                + " run:ran begin:began,begun drink:drank,drunk sing:sang,sung"
                + " ring:rang,rung swim:swam,swum sink:sank,sunk"
                + " choose:chose,chosen break:broke,broken speak:spoke,spoken"
                + " write:wrote,written drive:drove,driven ride:rode,ridden"
                + " fall:fell,fallen rise:rose,risen eat:ate,eaten fly:flew,flown"
                + " shake:shook,shaken wake:woke,woken freeze:froze,frozen"
                + " grow:grew,grown draw:drew,drawn throw:threw,thrown blow:blew,blown"
                + " wear:wore,worn tear:tore,torn steal:stole,stolen"
                + " catch:caught teach:taught buy:bought bring:brought fight:fought seek:sought"
                + " hear:heard feel:felt leave:left keep:kept meet:met build:built"
                + " send:sent spend:spent sleep:slept lose:lost stand:stood"
                + " understand:understood hold:held pay:paid mean:meant lead:led"
                + " find:found tell:told sell:sold say:said lend:lent bend:bent"
                + " bite:bit,bitten hide:hid,hidden forget:forgot,forgotten"
                + " creep:crept sweep:swept weep:wept leap:leapt dream:dreamt"
                + " learn:learnt burn:burnt deal:dealt"
                + " lie:lay,lain,lying die:dying tie:tying ski:skied,skiing"
                + " undergo:underwent,undergone redo:redid,redone,redoing";
        forms(out, nouns, NOUN);
        forms(out, verbs, VERB);
        return Collections.unmodifiableMap(out);
    }

    private static void forms(Map<String, Form> out, String source, int pos) {
        for (String pair : source.split(" ")) {
            int split = pair.indexOf(':');
            Form form = new Form(pair.substring(0, split), pos);
            for (String variant : pair.substring(split + 1).split(",")) out.put(variant, form);
        }
    }
}
