package app.tvagent;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * iPhone 17 / iOS 26 "Liquid Glass" design system for TV Agent + Native AI Hub.
 * Supports dynamic Auto / Dark Obsidian / Light Frosted Glass palettes,
 * translucent glass capsules with specular hairline borders, and tactile spring feedback.
 */
public class Theme {
    public static boolean DARK = true;

    public static int BG            = 0xFF080A0F;
    public static int SURFACE       = 0xEE12161E;
    public static int SURFACE2      = 0xE0181D26;
    public static int GLASS_ELEV    = 0xF012161E;
    public static int BORDER        = 0x22FFFFFF;
    public static int BORDER_SUBTLE = 0x14FFFFFF;
    public static int TEXT          = 0xFFF4F7FB;
    public static int MUTED         = 0xFF94A3B8;
    public static int ACCENT        = 0xFF0A84FF;
    public static int ACCENT_SOFT   = 0x260A84FF;
    public static int SUCCESS       = 0xFF30D158;
    public static int WARN          = 0xFFFFD60A;
    public static int DANGER        = 0xFFFF453A;
    public static int RIPPLE        = 0x20FFFFFF;

    /** Applies Minimal Zenith dark or clean Frosted light palette based on App.themeMode ("auto" | "dark" | "light"). */
    public static void applyTheme(Context c) {
        boolean isDark = true;
        if ("light".equals(App.themeMode)) {
            isDark = false;
        } else if ("auto".equals(App.themeMode) && c != null) {
            int mask = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            isDark = (mask == Configuration.UI_MODE_NIGHT_YES);
        }
        DARK = isDark;
        if (isDark) {
            BG            = 0xFF080A0F;
            SURFACE       = 0xEE12161E;
            SURFACE2      = 0xE0181D26;
            GLASS_ELEV    = 0xF012161E;
            BORDER        = 0x22FFFFFF;
            BORDER_SUBTLE = 0x14FFFFFF;
            TEXT          = 0xFFF4F7FB;
            MUTED         = 0xFF94A3B8;
            ACCENT        = 0xFF0A84FF;
            ACCENT_SOFT   = 0x260A84FF;
            SUCCESS       = 0xFF30D158;
            WARN          = 0xFFFFD60A;
            DANGER        = 0xFFFF453A;
            RIPPLE        = 0x20FFFFFF;
        } else {
            BG            = 0xFFF2F5FB;
            SURFACE       = 0xEEFFFFFF;
            SURFACE2      = 0xDDF0F4FA;
            GLASS_ELEV    = 0xF2FFFFFF;
            BORDER        = 0x240F172A;
            BORDER_SUBTLE = 0x140F172A;
            TEXT          = 0xFF0F172A;
            MUTED         = 0xFF64748B;
            ACCENT        = 0xFF007AFF;
            ACCENT_SOFT   = 0x1A007AFF;
            SUCCESS       = 0xFF28CD41;
            WARN          = 0xFFFF9F0A;
            DANGER        = 0xFFFF3B30;
            RIPPLE        = 0x14000000;
        }
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable fill(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusDp <= 0 ? 0 : dp(c, radiusDp));
        return d;
    }

    /** Minimal Zenith card with hairline border. */
    public static GradientDrawable card(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable d = fill(fill, radiusDp, c);
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, 0.7f)), stroke);
        return d;
    }

    /** Matte Minimal Zenith glass capsule for floating dock and top bar. */
    public static Drawable glassCapsule(Context c, float radiusDp) {
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                DARK ? new int[]{ 0xF0141923, 0xEC0E121A } : new int[]{ 0xF5FFFFFF, 0xE8F1F5FA });
        base.setCornerRadius(dp(c, radiusDp));
        base.setStroke(Math.max(1, dp(c, 0.8f)), DARK ? 0x22FFFFFF : 0x400F172A);
        return base;
    }

    public static Drawable pressable(Drawable content) {
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(RIPPLE), content, null);
    }

    /** Attaches subtle iOS spring press-scale feedback (96% scale in 90ms). */
    public static void springTouch(final View v) {
        if (v == null) return;
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.96f).scaleY(0.96f).alpha(0.86f).setDuration(90).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start();
            }
            return false;
        });
    }

    public static void pad(View v, int l, int t, int r, int b) {
        v.setPadding(l, t, r, b);
    }

    public static TextView text(Context c, String s, int color, float spDp) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, spDp);
        return t;
    }

    /** Clean section heading inside sheets/dialogs. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s, MUTED, 11.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 6));
        return t;
    }

    /** Compact Zenith icon button (38dp) with spring press feedback. */
    public static ImageView iconBtn(Context c, int iconRes, String desc, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(iconRes);
        v.setColorFilter(TEXT);
        v.setContentDescription(desc);
        v.setClickable(true);
        v.setFocusable(true);
        v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int s = dp(c, 38);
        pad(v, dp(c, 9), dp(c, 9), dp(c, 9), dp(c, 9));
        v.setBackground(pressable(fill(0, 19, c)));
        v.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        springTouch(v);
        if (l != null) v.setOnClickListener(l);
        return v;
    }

    /** Small status indicator inside Dynamic Island / bars. */
    public static TextView chip(Context c, String label, int fg, int bg) {
        TextView t = text(c, label, fg, 10.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        pad(t, dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4));
        t.setBackground(card(bg, BORDER_SUBTLE, 12, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(c, 5);
        t.setLayoutParams(lp);
        return t;
    }

    /** Clickable capsule chip for contextual toolbars and selection strips. */
    public static TextView chip(Context c, String label, int fg, int bg, View.OnClickListener l) {
        TextView t = chip(c, label, fg, bg);
        t.setClickable(true);
        t.setFocusable(true);
        t.setBackground(pressable(card(bg, BORDER_SUBTLE, 12, c)));
        springTouch(t);
        if (l != null) t.setOnClickListener(l);
        return t;
    }

    /** Interactive iOS-style grouped tile row with squircle icon badge. */
    public static LinearLayout tile(Context c, int iconRes, String title, String sub,
                                    int iconColor, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        pad(row, dp(c, 12), dp(c, 11), dp(c, 12), dp(c, 11));
        row.setBackground(pressable(card(SURFACE2, BORDER_SUBTLE, 16, c)));
        springTouch(row);

        LinearLayout icBox = new LinearLayout(c);
        icBox.setGravity(Gravity.CENTER);
        int box = dp(c, 34);
        icBox.setBackground(fill((iconColor & 0x00FFFFFF) | 0x22000000, 10, c));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(box, box);
        blp.rightMargin = dp(c, 12);
        icBox.setLayoutParams(blp);

        ImageView ic = new ImageView(c);
        ic.setImageResource(iconRes);
        ic.setColorFilter(iconColor);
        ic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icBox.addView(ic, new LinearLayout.LayoutParams(dp(c, 18), dp(c, 18)));
        row.addView(icBox);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title, TEXT, 14f);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = text(c, sub, MUTED, 11f);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t2);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (l != null) row.setOnClickListener(l);
        return row;
    }

    /** Interactive iOS-style grouped tile row with a trailing per-section settings gear button. */
    public static LinearLayout tileWithGear(Context c, int iconRes, String title, String sub,
                                            int iconColor, View.OnClickListener l,
                                            View.OnClickListener gearClick) {
        LinearLayout row = tile(c, iconRes, title, sub, iconColor, l);
        if (gearClick != null) {
            ImageView gear = new ImageView(c);
            gear.setImageResource(R.drawable.ic_sliders);
            gear.setColorFilter(MUTED);
            gear.setContentDescription(L10n.tr("settings"));
            gear.setClickable(true);
            gear.setFocusable(true);
            gear.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            pad(gear, dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
            gear.setBackground(pressable(fill(SURFACE, 15, c)));
            springTouch(gear);
            gear.setOnClickListener(gearClick);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(c, 32), dp(c, 32));
            glp.leftMargin = dp(c, 8);
            row.addView(gear, glp);
        }
        return row;
    }

    /** Centered iOS sheet grab handle. */
    public static View grabber(Context c) {
        View g = new View(c);
        g.setBackground(fill(BORDER, 3, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 38), dp(c, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(c, 4);
        lp.bottomMargin = dp(c, 8);
        g.setLayoutParams(lp);
        return g;
    }

    /** Liquid Glass sheet host container with rounded corners, grabber, and elevation. */
    public static LinearLayout sheet(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(glassCapsule(c, 26));
        if (Build.VERSION.SDK_INT >= 21) l.setElevation(dp(c, 16));
        pad(l, dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 14));
        l.addView(grabber(c));
        return l;
    }

    /** Sheet header strip: icon + bold title + circular close button. */
    public static LinearLayout header(Context c, String title, int iconRes, View.OnClickListener close) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(c, 10), dp(c, 4), dp(c, 4), dp(c, 10));
        if (iconRes != 0) {
            ImageView i = new ImageView(c);
            i.setImageResource(iconRes);
            i.setColorFilter(ACCENT);
            int b = dp(c, 22);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(b, b);
            p.rightMargin = dp(c, 10);
            i.setLayoutParams(p);
            h.addView(i);
        }
        TextView t = text(c, title, TEXT, 16f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setSingleLine(true);
        h.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (close != null) {
            ImageView x = new ImageView(c);
            x.setImageResource(R.drawable.ic_close);
            x.setColorFilter(MUTED);
            x.setClickable(true);
            x.setContentDescription(L10n.tr("close"));
            pad(x, dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
            x.setBackground(pressable(fill(SURFACE2, 18, c)));
            springTouch(x);
            x.setOnClickListener(close);
            h.addView(x, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));
        }
        return h;
    }

    /** Header with an inline compact action pill at the top-right (e.g. mini Customizer button on Menu). */
    public static LinearLayout headerWithAction(Context c, String title, int iconRes,
                                                String miniLabel, View.OnClickListener miniClick,
                                                View.OnClickListener close) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(c, 10), dp(c, 4), dp(c, 4), dp(c, 10));
        if (iconRes != 0) {
            ImageView i = new ImageView(c);
            i.setImageResource(iconRes);
            i.setColorFilter(ACCENT);
            int b = dp(c, 22);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(b, b);
            p.rightMargin = dp(c, 10);
            i.setLayoutParams(p);
            h.addView(i);
        }
        TextView t = text(c, title, TEXT, 16f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setSingleLine(true);
        h.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (miniClick != null && miniLabel != null && !miniLabel.isEmpty()) {
            TextView mb = text(c, "⚙ " + miniLabel, ACCENT, 11f);
            mb.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            mb.setSingleLine(true);
            mb.setClickable(true);
            mb.setFocusable(true);
            pad(mb, dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5));
            mb.setBackground(pressable(card(ACCENT_SOFT, BORDER_SUBTLE, 14, c)));
            springTouch(mb);
            mb.setOnClickListener(miniClick);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mlp.rightMargin = dp(c, 6);
            h.addView(mb, mlp);
        }
        if (close != null) {
            ImageView x = new ImageView(c);
            x.setImageResource(R.drawable.ic_close);
            x.setColorFilter(MUTED);
            x.setClickable(true);
            x.setContentDescription(L10n.tr("close"));
            pad(x, dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
            x.setBackground(pressable(fill(SURFACE2, 18, c)));
            springTouch(x);
            x.setOnClickListener(close);
            h.addView(x, new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36)));
        }
        return h;
    }

    public static int parseColorSafe(String hex, int fallback) {
        if (hex == null || hex.trim().isEmpty()) return fallback;
        try {
            return Color.parseColor(hex.trim());
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static float menuRadiusForShape(String shape) {
        if ("pill".equals(shape)) return 28f;
        if ("squircle".equals(shape)) return 20f;
        if ("square".equals(shape)) return 6f;
        if ("sharp".equals(shape)) return 0f;
        return 14f; // rounded
    }

    public static View rule(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDER_SUBTLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.7f)));
        lp.topMargin = dp(c, 4);
        lp.bottomMargin = dp(c, 4);
        v.setLayoutParams(lp);
        return v;
    }

    /** Primary/secondary iOS capsule action button. */
    public static TextView actionBtn(Context c, String label, int bg, int fg, View.OnClickListener l) {
        TextView t = text(c, label, fg, 13.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setSingleLine(true);
        pad(t, dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        t.setBackground(pressable(card(bg, BORDER_SUBTLE, 16, c)));
        springTouch(t);
        if (l != null) t.setOnClickListener(l);
        return t;
    }

    public static LayerDrawable inset(Drawable d, int l, int t, int r, int b) {
        LayerDrawable ld = new LayerDrawable(new Drawable[]{ d });
        ld.setLayerInset(0, l, t, r, b);
        return ld;
    }
}
