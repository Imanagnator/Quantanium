package com.quantanium.browser.ui;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Small shared UI helpers: deterministic tile colors, compound-drawable tinting, date labels. */
public final class UiUtils {
    private static final int[] TILE_COLORS = {
            0xFF6C4DFF, 0xFF19C2D8, 0xFF2DBE6C, 0xFFF5A524, 0xFFE5484D,
            0xFF5B8DEF, 0xFF9C6FFF, 0xFF2BA84A, 0xFFD2691E, 0xFF00838F
    };

    private UiUtils() { }

    public static int colorFor(String key) {
        int h = (key == null || key.isEmpty() ? "quantanium" : key).hashCode();
        return TILE_COLORS[Math.abs(h) % TILE_COLORS.length];
    }

    public static void tintCompound(TextView v, int color) {
        for (Drawable d : v.getCompoundDrawables()) {
            if (d != null) d.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
        }
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static int dpOf(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static String dayLabel(long ts) {
        return new SimpleDateFormat("EEEE, d MMM yyyy", Locale.getDefault()).format(new Date(ts));
    }

    public static String timeLabel(long ts) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts));
    }
}
