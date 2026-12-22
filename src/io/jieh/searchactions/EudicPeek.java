package io.jieh.searchactions;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

/** Explicit user action; dispatch only to a known English Eudic installation. */
final class EudicPeek {
    private static final String[] DESTINATIONS = {"com.eusoft.eudic", "com.qianyan.eudic"};

    static boolean open(Activity a, String headword) {
        String word = WordLexicon.normalize(headword);
        if (a == null || a.isFinishing() || a.isDestroyed() || word == null) return false;
        Uri uri = new Uri.Builder().scheme("eudic").authority("peek").appendPath(word).build();
        for (String name : DESTINATIONS) {
            // Start directly: package visibility can hide otherwise launchable activities
            // from resolveActivity() on Android 11 and newer.
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(name));
                return true;
            } catch (ActivityNotFoundException | SecurityException ignored) {
                // Missing/unsupported variant: try the other official distribution.
            }
        }
        return false;
    }

    private EudicPeek() {}
}
