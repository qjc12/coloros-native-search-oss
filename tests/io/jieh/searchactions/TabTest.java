package io.jieh.searchactions;
import java.util.Collections;
public class TabTest {
    public static void main(String[] args) {
        if (!TabFilter.keep("local", "local", true, Collections.singleton("local"))) throw new AssertionError("local protected");
        if (TabFilter.keep("web", "local", false, Collections.singleton("web"))) throw new AssertionError("named filter");
        if (TabFilter.keep("videos", "local", true, Collections.<String>emptySet())) throw new AssertionError("local only");
        if (!TabFilter.keep("web", "local", false, Collections.<String>emptySet())) throw new AssertionError("stock default");
        System.out.println("PASS 4 tab-policy cases");
    }
}
