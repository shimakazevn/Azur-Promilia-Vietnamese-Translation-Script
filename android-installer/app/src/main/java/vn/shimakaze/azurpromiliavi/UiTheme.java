package vn.shimakaze.azurpromiliavi;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * TuLinh-inspired Obsidian/Charcoal design tokens and View helpers.
 * Mirrors com.tulinh.uploader.ui.theme.TulColors for pure Android Views.
 */
public final class UiTheme {
    private UiTheme() {}

    // Pure Neutral Obsidian / Charcoal Tokens
    public static final int BG_SOLID = 0xFF101012;
    public static final int PANEL_SOLID = 0xFF161619;
    public static final int CARD = 0xFF1B1B1F;
    public static final int CARD_ELEVATED = 0xFF212126;
    public static final int CARD_BORDER = 0xFF2C2C32;
    public static final int CARD_BORDER_HOVER = 0xFF3C3C44;
    public static final int CARD_SELECTED = 0xFF28282E;
    public static final int INPUT_FILL = 0xFF151518;
    public static final int INPUT_BORDER = 0xFF2A2A30;

    // Primary & Semantic Accents
    public static final int APPLE_BLUE = 0xFF0A84FF;
    public static final int APPLE_BLUE_SOFT = 0xFF14243B;
    public static final int SUCCESS = 0xFF6ED796;
    public static final int SUCCESS_SOFT = 0xFF16261C;
    public static final int WARNING = 0xFFE1B45F;
    public static final int WARNING_SOFT = 0xFF282014;
    public static final int DANGER = 0xFFF07373;
    public static final int DANGER_SOFT = 0xFF2A1618;

    // Typography Colors
    public static final int TEXT_PRIMARY = 0xFFF2F2F5;
    public static final int TEXT_MUTED = 0xFF9C9CA4;
    public static final int TEXT_FAINT = 0xFF6C6C74;

    public static int dp(Context ctx, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundedBg(Context ctx, int fillColor, int strokeColor, int radiusDp, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (strokeDp > 0 && strokeColor != Color.TRANSPARENT) {
            d.setStroke(dp(ctx, strokeDp), strokeColor);
        }
        return d;
    }

    public static LinearLayout card(Context ctx) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedBg(ctx, CARD, CARD_BORDER, 16, 1));
        int p = dp(ctx, 16);
        box.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 12);
        box.setLayoutParams(lp);
        return box;
    }

    public static TextView sectionHeader(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title.toUpperCase());
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 4);
        lp.bottomMargin = dp(ctx, 8);
        tv.setLayoutParams(lp);
        return tv;
    }

    public static TextView cardTitle(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextColor(TEXT_PRIMARY);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    public static TextView cardSubtitle(Context ctx, String subtitle) {
        TextView tv = new TextView(ctx);
        tv.setText(subtitle);
        tv.setTextColor(TEXT_MUTED);
        tv.setTextSize(12);
        tv.setLineSpacing(dp(ctx, 2), 1.0f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 4);
        tv.setLayoutParams(lp);
        return tv;
    }

    public static TextView pillBadge(Context ctx, String text, int textColor, int bgColor, int borderColor) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(roundedBg(ctx, bgColor, borderColor, 99, 1));
        tv.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
        return tv;
    }

    public static Button primaryButton(Context ctx, String label) {
        Button btn = new Button(ctx);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(14);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(roundedBg(ctx, APPLE_BLUE, APPLE_BLUE, 12, 0));
        btn.setMinimumHeight(dp(ctx, 46));
        btn.setPadding(dp(ctx, 16), dp(ctx, 10), dp(ctx, 16), dp(ctx, 10));
        return btn;
    }

    public static Button tonalButton(Context ctx, String label, int textColor, int bgColor, int borderColor) {
        Button btn = new Button(ctx);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextColor(textColor);
        btn.setTextSize(13);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(roundedBg(ctx, bgColor, borderColor, 12, 1));
        btn.setMinimumHeight(dp(ctx, 42));
        btn.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
        return btn;
    }
}
