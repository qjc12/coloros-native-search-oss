package io.jieh.searchactions;

import android.speech.tts.TextToSpeech;
import java.util.Collections;

public final class SpeechRulesTest {
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check("creep".equals(SpeechRules.word(" creep ")), "normal English headword");
        check("can't".equals(SpeechRules.word("can’t")), "curly apostrophe");
        check("stress-relief".equals(SpeechRules.word("stress-relief")), "hyphenated headword");
        check(SpeechRules.word("https://example.org/") == null, "no URLs");
        check(SpeechRules.word("creep resistance") == null, "no long/freeform requests");
        check(SpeechRules.word("蠕变") == null, "English voice only");
        check(SpeechRules.installedEnglish("en", false, Collections.<String>emptySet()), "offline English");
        check(!SpeechRules.installedEnglish("en", true, Collections.<String>emptySet()), "block network voices");
        check(!SpeechRules.installedEnglish("zh", false, Collections.<String>emptySet()), "wrong language");
        check(!SpeechRules.installedEnglish("en", false, Collections.singleton(
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)), "missing voice data");
        System.out.println("PASS 10 offline speech policy tests");
    }
}
