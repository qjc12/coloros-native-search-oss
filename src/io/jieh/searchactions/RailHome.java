package io.jieh.searchactions;

import java.net.URI;
import java.util.Locale;

/** No launch route here contains the search box or an empty search request. */
final class RailHome {
    static final String RED_NOTE = "xhsdiscover://home";
    private static final String MARKER = "NativeSearchActionsQueryPlaceholder";
    private RailHome() {}

    static String translation(String template, String defaultTemplate) {
        String page = servicePage(template);
        return page == null ? servicePage(defaultTemplate) : page;
    }

    private static String servicePage(String template) {
        String valid = Actions.templateUrl(template, MARKER);
        if (valid == null) return null;
        URI uri = URI.create(valid);
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        int marker = path.indexOf(MARKER);
        if (marker >= 0) path = path.substring(0, path.lastIndexOf('/', marker) + 1);
        return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority()
                + (path.isEmpty() ? "/" : path);
    }
}
