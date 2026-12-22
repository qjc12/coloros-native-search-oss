package io.jieh.searchactions;
public final class NativeCardAppearanceTest {
    public static void main(String[] args) {
        if (!NativeCardAppearance.lightInk(0xffe0e2e4) ||
                !NativeCardAppearance.lightInk(0xccd9dce0) ||
                NativeCardAppearance.lightInk(0xff202e3a) ||
                NativeCardAppearance.lightInk(0xff465666))
            throw new AssertionError("native glass foreground");
        System.out.println("PASS 4 native card foreground cases");
    }
}
