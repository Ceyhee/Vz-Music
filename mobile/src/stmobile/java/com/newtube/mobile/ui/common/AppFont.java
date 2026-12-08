package com.newtube.mobile.ui.common;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;

import androidx.annotation.Nullable;

/**
 * Locked to the device's default system font across Vz Music.
 */
public final class AppFont {
    public static final String SYSTEM = "system";
    public static final String GOOGLE_SANS = "google_sans";
    public static final String MINECRAFT = "minecraft";
    public static final String VAZIRMATN = "vazirmatn";
    public static final String CUSTOM = "custom";

    private static final Typeface SANS_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private AppFont() {
    }

    public static boolean isSupported() {
        return false;
    }

    public static String current(Context context) {
        return SYSTEM;
    }

    public static void set(Context context, String font) {
    }

    @Nullable
    public static String customName(Context context) {
        return null;
    }

    public static void applyTo(Context context, Resources.Theme theme) {
    }

    public static Typeface regular(Context context) {
        return Typeface.DEFAULT;
    }

    public static Typeface medium(Context context) {
        return SANS_MEDIUM;
    }

    public static Typeface bold(Context context) {
        return Typeface.DEFAULT_BOLD;
    }
}
