package com.newtube.mobile.ui.common;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.core.graphics.drawable.IconCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Single standalone Vz Music launcher and brand icon (authentic YouTube Music mark).
 */
public final class AppIcon {
    public static final String DEFAULT = "Default";
    public static final String CLASSIC = DEFAULT;
    public static final String FANTASY = DEFAULT;
    public static final String GLASS_HEART = DEFAULT;
    public static final String RUBY = DEFAULT;
    public static final String PLAY = DEFAULT;
    public static final String PLAY_DARK = DEFAULT;
    public static final String BLAZE = DEFAULT;
    public static final String CHROME = DEFAULT;
    public static final String RED_CRT = DEFAULT;
    public static final String PIXEL_PLAY = DEFAULT;
    public static final String STARRY_NIGHT = DEFAULT;
    public static final String VICE_CITY = DEFAULT;
    public static final String[] BACKGROUNDS = {"", "White", "Red", "Glass"};

    private AppIcon() {
    }

    public static String current(Context context) {
        return DEFAULT;
    }

    public static String background(Context context) {
        return "";
    }

    public static void setBackground(Context context, String background) {
    }

    public static boolean hasBackground(Context context) {
        return false;
    }

    @DrawableRes
    public static int launcherIcon(Context context) {
        return R.mipmap.app_icon;
    }

    @DrawableRes
    public static int launcherIcon(String icon) {
        return R.mipmap.app_icon;
    }

    @DrawableRes
    public static int mark(Context context) {
        return R.drawable.ic_meetune;
    }

    public static IconCompat notificationIcon(Context context) {
        return IconCompat.createWithResource(context.getApplicationContext(), R.drawable.ic_notification_play);
    }

    public static void show(ImageView view, boolean mark) {
        view.setImageResource(mark ? R.drawable.ic_meetune : R.mipmap.app_icon);
    }

    public static void set(Context context, String icon) {
    }

    public static void restart(Activity context) {
    }

    public static void applyPending(Context context) {
    }

    @SuppressWarnings("deprecation")
    public static void syncTask(Activity activity) {
        if (Build.VERSION.SDK_INT >= 28) {
            activity.setTaskDescription(new ActivityManager.TaskDescription(null, R.mipmap.app_icon));
        }
    }

    public static boolean exists(String icon) {
        return DEFAULT.equals(icon);
    }
}
