package io.jieh.searchactions;

import android.os.IBinder;

final class SpeechWire {
    static final String MODULE = "io.jieh.searchactions.maps";
    static final String HOST = "com.heytap.quicksearchbox";
    static final String SERVICE = "io.jieh.searchactions.OfflineSpeechService";
    static final String ACTION = MODULE + ".action.OFFLINE_SPEECH";
    static final String FALLBACK = "io.jieh.searchactions.OfflineSpeechActivity";
    static final String FALLBACK_ACTION = MODULE + ".action.SHOW_OFFLINE_SPEECH";
    static final String HEADWORD = MODULE + ".extra.HEADWORD";
    static final int REQUEST_SHEET = 0x63a1;
    static final String DESCRIPTOR = MODULE + ".IOfflineSpeech";
    static final int SPEAK = IBinder.FIRST_CALL_TRANSACTION;
    static final int STOP = IBinder.FIRST_CALL_TRANSACTION + 1;
    static final int STARTED = 1, DONE = 2, UNAVAILABLE = 3, FAILED = 4, CONNECTION = 5, TIMEOUT = 6;

    private SpeechWire() {}
}
