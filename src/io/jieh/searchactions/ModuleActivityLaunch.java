package io.jieh.searchactions;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Build;

/** Pass Android's verified package/UID identity to the module screen, not in extras. */
final class ModuleActivityLaunch {
    @SuppressWarnings("deprecation")
    static void startForResult(Activity host, Intent screen, int requestCode) {
        if (Build.VERSION.SDK_INT >= 34) {
            host.startActivityForResult(screen, requestCode,
                    ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
        } else {
            host.startActivityForResult(screen, requestCode);
        }
    }
    private ModuleActivityLaunch() {}
}
