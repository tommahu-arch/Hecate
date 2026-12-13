package com.google.android.material.color;

import android.os.Build;

import androidx.annotation.RequiresApi;

/**
 * Material 1.9.0 gives no {@link ColorResourcesOverride} on released versions of Android 14 and
 * later: it relies on BuildCompat.isAtLeastU(), which only knows the previews. This goes to the
 * implementation it uses from Android 11, which is visible to this package only.
 * To remove once Material is upgraded.
 */
public final class ColorOverrideCompat {

    private ColorOverrideCompat() {}

    @RequiresApi(Build.VERSION_CODES.R)
    public static ColorResourcesOverride getInstance() {
        return ResourcesLoaderColorResourcesOverride.getInstance();
    }
}
