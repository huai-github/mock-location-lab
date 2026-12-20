package com.huai.mocklab;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small programmatic-UI toolkit: colours, typography and rounded surfaces. */
final class Ui {
    static final int BG = 0xFF08111F;
    static final int SURFACE = 0xFF101D30;
    static final int SURFACE_ALT = 0xFF16253B;
    static final int FIELD = 0xFF0B1628;
    static final int BORDER = 0xFF233650;
    static final int TEXT = 0xFFF2F7FC;
    static final int MUTED = 0xFF91A7C4;
    static final int DIM = 0xFF647D9B;
    static final int ACCENT = 0xFF2DD4BF;
    static final int ACCENT_INK = 0xFF04201D;
    static final int BLUE = 0xFF60A5FA;
    static final int AMBER = 0xFFFBBF24;
    static final int DANGER = 0xFFFB7185;

    static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    static final Typeface MONO = Typeface.create("monospace", Typeface.NORMAL);
    static final Typeface MONO_BOLD = Typeface.create("monospace", Typeface.BOLD);

    private Ui() {
    }

    static int dp(Context context, float value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    static GradientDrawable rounded(Context context, int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    static GradientDrawable stroked(Context context, int fill, int stroke, float radiusDp, float strokeDp) {
        GradientDrawable drawable = rounded(context, fill, radiusDp);
        drawable.setStroke(Math.max(1, dp(context, strokeDp)), stroke);
        return drawable;
    }

    static GradientDrawable gradient(Context context, int[] colors, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(context, radiusDp));
        return drawable;
    }

    /** Wraps a rounded background with a bounded, Material-style ripple response to touch. */
    static RippleDrawable ripple(Context context, Drawable content, float radiusDp, int rippleColor) {
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(context, radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    static TextView text(Context context, CharSequence value, float sizeSp, int color, Typeface typeface) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setTypeface(typeface);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(context, 3), 1.0f);
        return view;
    }

    static TextView clickableText(Context context, CharSequence value, float sizeSp, int color,
                                  Typeface typeface, int gravity) {
        TextView view = text(context, value, sizeSp, color, typeface);
        view.setGravity(gravity);
        view.setClickable(true);
        view.setFocusable(true);
        return view;
    }

    static EditText numberField(Context context, String hint, boolean decimal, boolean signed) {
        EditText field = new EditText(context);
        field.setHint(hint);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        field.setTextColor(TEXT);
        field.setHintTextColor(DIM);
        field.setTypeface(decimal ? MONO : MEDIUM);
        field.setSingleLine(true);
        field.setBackground(stroked(context, FIELD, BORDER, 12, 1));
        field.setPadding(dp(context, 14), 0, dp(context, 14), 0);
        field.setIncludeFontPadding(false);
        field.setSelectAllOnFocus(false);
        int inputType = InputType.TYPE_CLASS_NUMBER;
        if (decimal) {
            inputType |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
        }
        if (signed) {
            inputType |= InputType.TYPE_NUMBER_FLAG_SIGNED;
        }
        field.setInputType(inputType);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        return field;
    }

    static LinearLayout vertical(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout horizontal(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static LinearLayout.LayoutParams lp(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    static LinearLayout.LayoutParams lp(int width, int height, float weight) {
        return new LinearLayout.LayoutParams(width, height, weight);
    }

    static LinearLayout.LayoutParams withMargins(LinearLayout.LayoutParams params, int left, int top, int right, int bottom) {
        params.setMargins(left, top, right, bottom);
        return params;
    }

    static void setVisible(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    static LinearLayout.LayoutParams fillWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
