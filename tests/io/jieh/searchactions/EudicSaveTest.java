package io.jieh.searchactions;

/** Synthetic protocol fixtures; no credential, network, or Android device needed. */
public final class EudicSaveTest {
    public static void main(String[] args) {
        expect("creep", EudicSaveService.word(" creep "));
        expect("can't", EudicSaveService.word("can’t"));
        expect("solid-state", EudicSaveService.word("solid-state"));
        expect(null, EudicSaveService.word("solid state"));
        expect(null, EudicSaveService.word("https://example.invalid"));
        expect(null, EudicSaveService.word("回火"));
        expect(null, EudicSaveService.word("foo\nbar"));
        expect("NIS dummy-token", EudicSaveService.authorization(" NIS dummy-token\n"));
        expect(null, EudicSaveService.authorization("dummy-token"));
        expect(null, EudicSaveService.authorization("NIS NIS dummy-token"));
        expect(null, EudicSaveService.authorization("NIS dummy\r\nHeader: x"));
        expect("ok", EudicSaveService.outcome(201, "{\"message\":\"单词添加成功\"}"));
        expect("unknown", EudicSaveService.outcome(201, "{\"message\":\"failed\"}"));
        expect("unknown", EudicSaveService.outcome(201, "<html>unexpected</html>"));
        expect("unknown", EudicSaveService.outcome(200, "{\"message\":\"单词添加成功\"}"));
        expect("unknown", EudicSaveService.outcome(503, ""));
        expect("unauthorized", EudicSaveService.outcome(401, ""));
        expect("rate_limited", EudicSaveService.outcome(403, ""));
        expect("rate_limited", EudicSaveService.outcome(429, ""));
        expect("error", EudicSaveService.outcome(400, ""));
        System.out.println("20 Eudic save protocol fixtures passed (offline)");
    }

    private static void expect(String wanted, String actual) {
        if (wanted == null ? actual != null : !wanted.equals(actual))
            throw new AssertionError("Unexpected fixture result");
    }
}

