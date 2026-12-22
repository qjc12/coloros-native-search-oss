package io.jieh.searchactions;

import android.speech.tts.TextToSpeech;
import java.util.Collections;

public final class PronunciationRulesTest {
    private static int checks;
    private static void assertTrue(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
        checks++;
    }

    public static void main(String[] ignored) {
        assertTrue("creep".equals(SpeechRules.word("  creep  ")), "normal English word");
        assertTrue("mother-in-law".equals(SpeechRules.word("mother-in-law")), "hyphenated headword");
        assertTrue("don't".equals(SpeechRules.word("don\u2019t")), "typographic apostrophe");
        assertTrue(SpeechRules.word("hello world") == null, "reject arbitrary sentence");
        assertTrue(SpeechRules.word("https://test.example/") == null, "reject URL");
        assertTrue(SpeechRules.word("蠕变") == null, "only returned English headword is readable");
        assertTrue(SpeechRules.word("C4") == null, "reject digits");
        assertTrue(SpeechRules.word("abcdefghijklmnopqrstuvwxyzabcdefghijklmnopq") == null, "bounded length");
        assertTrue(SpeechRules.installedEnglish("en", false, Collections.emptySet()), "installed local English accepted");
        assertTrue(!SpeechRules.installedEnglish("zh", false, Collections.emptySet()), "wrong language rejected");
        assertTrue(!SpeechRules.installedEnglish("en", true, Collections.emptySet()), "network voice rejected");
        assertTrue(!SpeechRules.installedEnglish("en", false, null), "unknown install status rejected");
        assertTrue(!SpeechRules.installedEnglish("en", false, Collections.singleton(
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)), "install-on-select voice rejected");
        assertTrue(!SpeechRules.installedEnglish("en", false, Collections.singleton(
                TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS)), "network-feature voice rejected");
        System.out.println("PASS " + checks + " offline pronunciation admission checks");
    }
}
