package io.jieh.searchactions;

import android.speech.tts.TextToSpeech;
import java.util.Set;
import java.util.regex.Pattern;

/** The broker accepts one bounded English dictionary headword; nothing else. */
final class SpeechRules {
    private static final Pattern WORD = Pattern.compile("[A-Za-z]+(?:[-'][A-Za-z]+)*");
    private static final int LIMIT = 42;

    private SpeechRules() {}

    static String word(String raw) {
        if (raw == null || raw.length() > LIMIT + 8) return null;
        String normalized = raw.trim().replace('\u2019', '\'');
        return normalized.length() <= LIMIT && WORD.matcher(normalized).matches() ? normalized : null;
    }

    static boolean installedEnglish(String lang, boolean network, Set<String> features) {
        return "en".equalsIgnoreCase(lang) && !network && features != null
                && !features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                && !features.contains(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS);
    }
}
