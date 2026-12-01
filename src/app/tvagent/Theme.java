package app.tvagent;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Design tokens + programmatic view factory. Everything the UI draws goes through here,
 * so the palette stays consistent and no XML layout files are needed (keeps the APK tiny
 * and the 2GB-RAM budget intact). Colors are ARGB ints; radii/paddings are dp.
 */
public final class Theme {
    private Theme() { }

    // ---- palette (TradingView-inspired, softened for small screens) ----
    public static final int BG        = 0xFF0B0E14; // window / deepest
    public static final int SURFACE   = 0xFF131722; // bars, cards
    public static final int SURFACE2  = 0xFF1E222D; // inputs, pills, raised
    public static final int BORDER    = 0xFF2A2E39;
    public static final int TEXT      = 0xFFE6E9EF;
    public static final int MUTED     = 0xFF8B93A7;
    public static final int ACCENT    = 0xFF4C8DFF;
    public static final int SUCCESS   = 0xFF26A69A;
    public static final int DANGER    = 0xFFFF5370;
    public static final int WARN      = 0xFFFFB300;
    public static final int RIPPLE    = 0x334C8DFF;

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static GradientDrawable fill(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusDp <= 0 ? 0 : dp(c, radiusDp));
        return d;
    }

    /** Rounded rect with optional 1dp border — the base for pills and cards. */
    public static GradientDrawable card(int fill, int stroke, float radiusDp, Context c) {
        GradientDrawable d = fill(fill, radiusDp, c);
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, 0.7f)), stroke);
        return d;
    }

    public static Drawable pressable(Drawable content) {
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(RIPPLE), content, null);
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

    /** Medium-weight label used for section headings inside sheets/dialogs. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), MUTED, 10.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(c, 14), dp(c, 14), dp(c, 14), dp(c, 6));
        return t;
    }

    /** Icon button with a circular ripple — the standard 44dp touch target. */
    public static ImageView iconBtn(Context c, int iconRes, String desc, View.OnClickListener l) {
        ImageView v = new ImageView(c);
        v.setImageResource(iconRes);
        v.setColorFilter(TEXT);
        v.setContentDescription(desc);
        v.setClickable(true);
        v.setFocusable(true);
        v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int s = dp(c, 44);
        pad(v, dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        v.setBackground(pressable(fill(0, 0, c)));
        v.setLayoutParams(new LinearLayout.LayoutParams(s, LinearLayout.LayoutParams.MATCH_PARENT));
        if (l != null) v.setOnClickListener(l);
        return v;
    }

    /** Small status pill: colored dot + short label. Replaces the old ":8765 A+ B-" string. */
    public static TextView chip(Context c, String label, int fg, int bg) {
        TextView t = text(c, label, fg, 10f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        pad(t, dp(c, 7), dp(c, 3), dp(c, 7), dp(c, 3));
        t.setBackground(card(bg, 0, 9, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(c, 4);
        t.setLayoutParams(lp);
        return t;
    }

    /** Full-width row inside a sheet: icon + title + subtitle, tap to act. */
    public static LinearLayout tile(Context c, int iconRes, String title, String sub,
                                    int iconColor, View.OnClickListener l) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        pad(row, dp(c, 12), dp(c, 11), dp(c, 12), dp(c, 11));
        row.setBackground(pressable(card(SURFACE2, 0, 12, c)));

        ImageView ic = new ImageView(c);
        ic.setImageResource(iconRes);
        ic.setColorFilter(iconColor);
        ic.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int box = dp(c, 26);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(box, box);
        ilp.rightMargin = dp(c, 12);
        ic.setLayoutParams(ilp);
        row.addView(ic);

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        // NOTE: no setLayoutWeight() here — the child has no LayoutParams until addView(),
        // and the weight is supplied explicitly in the addView() LayoutParams below.
        TextView t1 = text(c, title, TEXT, 13.5f);
        t1.setSingleLine(true);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t1);
        if (sub != null && !sub.isEmpty()) {
            TextView t2 = text(c, sub, MUTED, 10.5f);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t2);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (l != null) row.setOnClickListener(l);
        return row;
    }

    /** Rounded container that hosts a scrollable sheet body. */
    public static LinearLayout sheet(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(card(SURFACE, BORDER, 18, c));
        pad(l, dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 10));
        return l;
    }

    /** Header strip for sheets: title on the leading edge, close button on the trailing. */
    public static LinearLayout header(Context c, String title, int iconRes, View.OnClickListener close) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(c, 12), dp(c, 10), dp(c, 6), dp(c, 8));
        if (iconRes != 0) {
            ImageView i = new ImageView(c);
            i.setImageResource(iconRes);
            i.setColorFilter(ACCENT);
            int b = dp(c, 20);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(b, b);
            p.rightMargin = dp(c, 9);
            i.setLayoutParams(p);
            h.addView(i);
        }
        TextView t = text(c, title, TEXT, 15f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setSingleLine(true);
        h.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (close != null) {
            ImageView x = new ImageView(c);
            x.setImageResource(R.drawable.ic_close);
            x.setColorFilter(MUTED);
            x.setClickable(true);
            x.setContentDescription(L10n.tr("close"));
            pad(x, dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
            x.setBackground(pressable(fill(0, 0, c)));
            x.setOnClickListener(close);
            h.addView(x);
        }
        return h;
    }

    /** Thin separator line. */
    public static View rule(Context c) {
        View v = new View(c);
        v.setBackgroundColor(BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.7f))));
        return v;
    }

    /** Primary/secondary action button for sheet footers. */
    public static TextView actionBtn(Context c, String label, int bg, int fg, View.OnClickListener l) {
        TextView t = text(c, label, fg, 13f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setSingleLine(true);
        pad(t, dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        t.setBackground(pressable(card(bg, 0, 12, c)));
        if (l != null) t.setOnClickListener(l);
        return t;
    }

    /** Wrap a drawable in a LayerDrawable with dp insets (used for the divider grabber). */
    public static LayerDrawable inset(Drawable d, int l, int t, int r, int b) {
        LayerDrawable ld = new LayerDrawable(new Drawable[]{ d });
        ld.setLayerInset(0, l, t, r, b);
        return ld;
    }
}
