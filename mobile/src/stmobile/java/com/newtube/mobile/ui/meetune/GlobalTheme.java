package com.newtube.mobile.ui.meetune;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.ColorDrawable;
import android.view.View;

import androidx.core.content.ContextCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.browse.NavBloom;
import com.newtube.mobile.ui.common.Accent;
import com.newtube.mobile.ui.common.AccentCard;
import com.newtube.mobile.ui.common.Glass;
import com.newtube.mobile.ui.common.NavStyle;
import com.newtube.mobile.ui.common.ProgressColor;
import com.newtube.mobile.ui.common.SheetGlass;
import com.newtube.mobile.ui.common.ThemeMode;
import com.newtube.mobile.ui.common.YouTubeMode;

/**
 * Curated global visual themes for Vz Music (Apple Music, YouTube Music Original, Spotify Midnight,
 * Tidal HiFi, Midnight Ocean, Velvet Amethyst, SoundCloud Sunset, Apple Music Light, Vz Music Default).
 * Each theme coordinates accent color, page/player surface tint, theme brightness, card style,
 * Liquid Glass, navigation bar chrome, and Now Playing visual framing across the entire app.
 */
public final class GlobalTheme {
    public static final int DEFAULT = 0;
    public static final int APPLE_MUSIC = 1;
    public static final int APPLE_MUSIC_LIGHT = 2;
    public static final int YOUTUBE_MUSIC = 3;
    public static final int SPOTIFY = 4;
    public static final int TIDAL = 5;
    public static final int MIDNIGHT_OCEAN = 6;
    public static final int VELVET_AMETHYST = 7;
    public static final int SOUNDCLOUD = 8;

    public static final int COUNT = 9;

    /** Surface tint overrides for dark mode pages (0 = Auto follow active global theme). */
    public static final int BG_AUTO = 0;
    public static final int BG_AMOLED = 1;
    public static final int BG_CHARCOAL = 2;
    public static final int BG_MIDNIGHT = 3;
    public static final int BG_PLUM = 4;
    public static final int BG_FOREST = 5;
    public static final int BG_ESPRESSO = 6;

    public static final int[] NAMES = {
            R.string.meetune_gtheme_default,
            R.string.meetune_gtheme_apple,
            R.string.meetune_gtheme_apple_light,
            R.string.meetune_gtheme_ytm,
            R.string.meetune_gtheme_spotify,
            R.string.meetune_gtheme_tidal,
            R.string.meetune_gtheme_ocean,
            R.string.meetune_gtheme_amethyst,
            R.string.meetune_gtheme_soundcloud
    };

    public static final int[] DESCS = {
            R.string.meetune_gtheme_default_desc,
            R.string.meetune_gtheme_apple_desc,
            R.string.meetune_gtheme_apple_light_desc,
            R.string.meetune_gtheme_ytm_desc,
            R.string.meetune_gtheme_spotify_desc,
            R.string.meetune_gtheme_tidal_desc,
            R.string.meetune_gtheme_ocean_desc,
            R.string.meetune_gtheme_amethyst_desc,
            R.string.meetune_gtheme_soundcloud_desc
    };

    /** Signature swatch color shown beside each global theme in the picker. */
    public static final int[] SWATCHES = {
            0xFFFF453A, // Vz Music Default (Ember Red)
            0xFFFA233B, // Apple Music (Crimson)
            0xFFFF3B5C, // Apple Music Light (Rose Crimson)
            0xFFFF0000, // YouTube Music Original (YT Red)
            0xFF1DB954, // Spotify Midnight (Spotify Green)
            0xFF00E5FF, // Tidal HiFi (Cyan)
            0xFF0A84FF, // Midnight Ocean (Ocean Blue)
            0xFFA855F7, // Velvet Amethyst (Purple)
            0xFFFF5500  // SoundCloud Sunset (Orange)
    };

    private static final String KEY_THEME = "global_theme";
    private static final String KEY_BG = "global_bg_tint";

    private GlobalTheme() {
    }

    public static int current(Context context) {
        int v = prefs(context).getInt(KEY_THEME, DEFAULT);
        return v >= 0 && v < COUNT ? v : DEFAULT;
    }

    public static int bgTint(Context context) {
        int v = prefs(context).getInt(KEY_BG, BG_AUTO);
        return v >= 0 && v <= BG_ESPRESSO ? v : BG_AUTO;
    }

    public static void setBgTint(Context context, int tint) {
        prefs(context).edit().putInt(KEY_BG, Math.max(0, Math.min(BG_ESPRESSO, tint))).apply();
    }

    /** Returns the resolved page background color for MeeTuneActivity, respecting Light theme and global tint. */
    public static int pageBg(Context context) {
        if (ThemeMode.isLight(context)) {
            return ContextCompat.getColor(context, R.color.mobile_color_background);
        }
        int tint = bgTint(context);
        if (tint != BG_AUTO) {
            return tintColor(tint);
        }
        switch (current(context)) {
            case YOUTUBE_MUSIC: return 0xFF030303;
            case SPOTIFY: return 0xFF121212;
            case MIDNIGHT_OCEAN: return 0xFF07111F;
            case VELVET_AMETHYST: return 0xFF10091A;
            case SOUNDCLOUD: return 0xFF111010;
            default: return 0xFF000000;
        }
    }

    /** Returns the resolved base backdrop color behind Now Playing when Ambient Blur is off. */
    public static int playerBg(Context context) {
        int tint = bgTint(context);
        if (tint != BG_AUTO) {
            return tintPlayerColor(tint);
        }
        switch (current(context)) {
            case APPLE_MUSIC: return 0xFF14090D;
            case APPLE_MUSIC_LIGHT: return 0xFF1A0F14;
            case YOUTUBE_MUSIC: return 0xFF0A0A0A;
            case SPOTIFY: return 0xFF121212;
            case TIDAL: return 0xFF061114;
            case MIDNIGHT_OCEAN: return 0xFF091628;
            case VELVET_AMETHYST: return 0xFF160B24;
            case SOUNDCLOUD: return 0xFF191009;
            default: return 0xFF141414;
        }
    }

    private static int tintColor(int tint) {
        switch (tint) {
            case BG_CHARCOAL: return 0xFF121212;
            case BG_MIDNIGHT: return 0xFF07111F;
            case BG_PLUM: return 0xFF10091A;
            case BG_FOREST: return 0xFF07150E;
            case BG_ESPRESSO: return 0xFF16100B;
            default: return 0xFF000000;
        }
    }

    private static int tintPlayerColor(int tint) {
        switch (tint) {
            case BG_CHARCOAL: return 0xFF161616;
            case BG_MIDNIGHT: return 0xFF0A182B;
            case BG_PLUM: return 0xFF180D26;
            case BG_FOREST: return 0xFF0A1C13;
            case BG_ESPRESSO: return 0xFF1D140E;
            default: return 0xFF0E0E0E;
        }
    }

    /** Applies the active global page background color directly to MeeTuneActivity surfaces & window. */
    public static void applyToActivity(Activity activity) {
        int bg = pageBg(activity);
        if (activity.getWindow() != null) {
            activity.getWindow().setBackgroundDrawable(new ColorDrawable(bg));
            if (!ThemeMode.isLight(activity)) {
                activity.getWindow().setNavigationBarColor(bg);
            }
        }
        for (int id : new int[] {R.id.meetune_root, R.id.meetune_blur, R.id.meetune_cover_source, R.id.meetune_suggestions}) {
            View v = activity.findViewById(id);
            if (v != null) v.setBackgroundColor(bg);
        }
    }

    /** Applies the selected global theme across the entire app (colors, bars, glass, cards & Now Playing). */
    public static void apply(Context context, int theme) {
        int id = theme >= 0 && theme < COUNT ? theme : DEFAULT;
        prefs(context).edit().putInt(KEY_THEME, id).putInt(KEY_BG, BG_AUTO).apply();
        switch (id) {
            case APPLE_MUSIC:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFFFA233B);
                ProgressColor.setVideo(context, ProgressColor.DEFAULT);
                AccentCard.setStyle(context, AccentCard.FROSTED_GLASS);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_GLASS);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.GLASSY);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 1);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 1);
                MeeTune.applyPlayerPreset(context, 1); // Apple Music framed card & tight spacing
                MeeTune.setPlayerButtonSurface(context, 0);
                break;

            case APPLE_MUSIC_LIGHT:
                ThemeMode.set(context, ThemeMode.LIGHT);
                Accent.setCustom(context, 0xFFFA233B);
                ProgressColor.setVideo(context, ProgressColor.DEFAULT);
                AccentCard.setStyle(context, AccentCard.FROSTED_GLASS);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_GLASS);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.GLASSY);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 1);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 1);
                MeeTune.applyPlayerPreset(context, 1);
                MeeTune.setPlayerButtonSurface(context, 0);
                break;

            case YOUTUBE_MUSIC:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFFFF0000);
                ProgressColor.setVideo(context, ProgressColor.DEFAULT);
                AccentCard.setStyle(context, AccentCard.PLAIN);
                Glass.setLiquid(context, false);
                SheetGlass.setStyle(context, SheetGlass.STYLE_AMOLED);
                YouTubeMode.setOn(context, true); // Classic docked top & bottom bars like YouTube Music
                NavStyle.setStyle(context, NavStyle.MEETUBE);
                NavBloom.setMode(context, NavBloom.MODE_WHITE);
                MeeTune.setCoverRadius(context, 0); // Sharp YT Music corners
                MeeTune.setAmbient(context, false);
                MeeTune.resetPlayerLayout(context);
                MeeTune.setPlayerArtStyle(context, 1); // Large crisp square card
                MeeTune.setPlayerArtRadius(context, 0); // Sharp 6dp corners
                MeeTune.setPlayerArtShadow(context, 1);
                MeeTune.setPlayerArtPauseShrink(context, false);
                MeeTune.setPlayerPlayStyle(context, 1); // Solid white circle Play/Pause
                MeeTune.setPlayerButtonSurface(context, 2); // Clean tinted matte buttons
                MeeTune.setPlayerSeekSize(context, 0); // Slim YT Music seekbar
                break;

            case SPOTIFY:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFF1DB954);
                ProgressColor.setVideo(context, 4); // Jade/Green progress
                AccentCard.setStyle(context, AccentCard.MINIMAL);
                Glass.setLiquid(context, false);
                SheetGlass.setStyle(context, SheetGlass.STYLE_AMOLED);
                YouTubeMode.setOn(context, true);
                NavStyle.setStyle(context, NavStyle.MEETUBE);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 1);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 2); // Deep dark scrim
                MeeTune.applyPlayerPreset(context, 1);
                MeeTune.setPlayerArtRadius(context, 0);
                MeeTune.setPlayerArtPauseShrink(context, false);
                MeeTune.setPlayerPlayStyle(context, 1); // Solid white circle Play/Pause
                MeeTune.setPlayerButtonSurface(context, 3); // Minimal bare icons
                MeeTune.setPlayerSeekSize(context, 0);
                break;

            case TIDAL:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFF00E5FF);
                ProgressColor.setVideo(context, 5); // Ocean/Cyan progress
                AccentCard.setStyle(context, AccentCard.LIT_RIM);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_AMOLED);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.GLASSY);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 0);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 2);
                MeeTune.applyPlayerPreset(context, 1);
                MeeTune.setPlayerTitleAlign(context, 1); // Centered studio title
                MeeTune.setPlayerPlayStyle(context, 2); // Frosted glass circle
                MeeTune.setPlayerButtonSurface(context, 1);
                break;

            case MIDNIGHT_OCEAN:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.set(context, 5); // Ocean Blue
                ProgressColor.setVideo(context, 5);
                AccentCard.setStyle(context, AccentCard.DUAL_LIGHT);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_MIST);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.GLASSY);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 2);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 1);
                MeeTune.resetPlayerLayout(context);
                MeeTune.setPlayerArtStyle(context, 0); // Full bleed ocean immersion
                MeeTune.setPlayerButtonSurface(context, 0);
                break;

            case VELVET_AMETHYST:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFFA855F7);
                ProgressColor.setVideo(context, 6); // Amethyst progress
                AccentCard.setStyle(context, AccentCard.ACCENT_MIST);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_GLASS);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.GLASSY);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 2);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 1);
                MeeTune.applyPlayerPreset(context, 1);
                MeeTune.setPlayerArtRadius(context, 2);
                MeeTune.setPlayerPlayStyle(context, 3); // Accent gradient circle
                MeeTune.setPlayerButtonSurface(context, 0);
                break;

            case SOUNDCLOUD:
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.setCustom(context, 0xFFFF5500);
                ProgressColor.setVideo(context, 2); // Sunset orange progress
                AccentCard.setStyle(context, AccentCard.CORNER_EMBER);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_AMOLED);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.MEETUBE);
                NavBloom.setMode(context, NavBloom.MODE_ACCENT);
                MeeTune.setCoverRadius(context, 1);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 2);
                MeeTune.resetPlayerLayout(context);
                MeeTune.setPlayerArtStyle(context, 0);
                MeeTune.setPlayerSeekSize(context, 2); // Bold thick orange bar
                MeeTune.setPlayerPlayStyle(context, 3); // Vibrant orange play button
                MeeTune.setPlayerButtonSurface(context, 0);
                break;

            default: // VZ MUSIC DEFAULT
                ThemeMode.set(context, ThemeMode.DARK);
                Accent.set(context, 0); // Ember Red
                ProgressColor.setVideo(context, ProgressColor.DEFAULT);
                AccentCard.setStyle(context, AccentCard.PLAIN);
                Glass.setLiquid(context, true);
                SheetGlass.setStyle(context, SheetGlass.STYLE_GLASS);
                YouTubeMode.setOn(context, false);
                NavStyle.setStyle(context, NavStyle.MEETUBE);
                NavBloom.setMode(context, NavBloom.MODE_WHITE);
                MeeTune.setCoverRadius(context, 1);
                MeeTune.setAmbient(context, true);
                MeeTune.setPlayerScrim(context, 3);
                MeeTune.resetPlayerLayout(context);
                break;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("meetune", Context.MODE_PRIVATE);
    }
}
