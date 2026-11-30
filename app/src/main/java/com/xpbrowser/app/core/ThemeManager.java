package com.xpbrowser.app.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

public final class ThemeManager {
    public static final String DARK = "dark";
    public static final String LIGHT = "light";
    public static final String SYSTEM = "system";

    private ThemeManager() {}

    public static String mode(Context context) {
        return context.getSharedPreferences("xp_settings", Context.MODE_PRIVATE)
                .getString("theme", DARK);
    }

    public static void setMode(Context context, String mode) {
        context.getSharedPreferences("xp_settings", Context.MODE_PRIVATE)
                .edit().putString("theme", mode).apply();
        XpLog.i("Theme", "mode=" + mode);
    }

    public static boolean isLight(Context context) {
        String mode = mode(context);
        if (SYSTEM.equals(mode)) {
            int ui = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return ui != Configuration.UI_MODE_NIGHT_YES;
        }
        return LIGHT.equals(mode);
    }

    public static int bg(Context c) { return isLight(c) ? 0xFFF4F6FA : 0xFF080B12; }
    public static int bar(Context c) { return isLight(c) ? 0xF7FFFFFF : 0xF20B0F16; }
    public static int barButton(Context c) { return isLight(c) ? 0x14000000 : 0x22FFFFFF; }
    public static int barStroke(Context c) { return isLight(c) ? 0x22000000 : 0x33FFFFFF; }
    public static int text(Context c) { return isLight(c) ? 0xFF111827 : 0xFFEAF2FF; }
    public static int subtext(Context c) { return isLight(c) ? 0xFF667085 : 0xFF9AA8BF; }
    public static int field(Context c) { return isLight(c) ? 0x0F000000 : 0x22FFFFFF; }
    public static int accent(Context c) { return 0xFF4DA3FF; }
    public static int errorBg(Context c) { return isLight(c) ? 0xFFF4F6FA : 0xF5080B12; }
    public static String homeTheme(Context c) { return isLight(c) ? "light" : "dark"; }
}
