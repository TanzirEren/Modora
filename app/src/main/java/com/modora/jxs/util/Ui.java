package com.modora.jxs.util;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.modora.jxs.R;

public final class Ui {
    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static int color(Context c, int res) { return c.getResources().getColor(res); }

    /** Builds a standard screen (back button + title + scrolling content) and returns the content column. */
    public static LinearLayout screen(final Activity a, String title) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(color(a, R.color.off_white));

        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 12), 0, dp(a, 12), 0);
        ImageButton back = new ImageButton(a);
        back.setBackgroundResource(R.drawable.bg_circle_btn);
        back.setImageResource(R.drawable.ic_back);
        back.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        back.setPadding(dp(a, 11), dp(a, 11), dp(a, 11), dp(a, 11));
        back.setOnClickListener(v -> a.finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(17);
        t.setTextColor(color(a, R.color.obsidian));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(dp(a, 14));
        bar.addView(t, tl);
        root.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 64)));

        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(a, 16), dp(a, 4), dp(a, 16), dp(a, 28));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        a.setContentView(root);
        return content;
    }

    /** Just the back button + title row (for screens that need their own body, e.g. a WebView). */
    public static LinearLayout topBar(final Activity a, String title) {
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(a, 12), 0, dp(a, 12), 0);
        ImageButton back = new ImageButton(a);
        back.setBackgroundResource(R.drawable.bg_circle_btn);
        back.setImageResource(R.drawable.ic_back);
        back.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        back.setPadding(dp(a, 11), dp(a, 11), dp(a, 11), dp(a, 11));
        back.setOnClickListener(v -> a.finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(16);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        t.setTextColor(color(a, R.color.obsidian));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(dp(a, 14));
        bar.addView(t, tl);
        bar.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 64)));
        return bar;
    }

    public static TextView label(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(12.5f);
        t.setTextColor(color(c, R.color.ink_soft));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 16);
        lp.bottomMargin = dp(c, 6);
        t.setLayoutParams(lp);
        return t;
    }

    public static EditText field(Context c, String hint, boolean multi) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setTextSize(14);
        e.setBackgroundResource(R.drawable.bg_field);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(true);
        }
        e.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    public static TextView button(Context c, String text, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setBackgroundResource(primary ? R.drawable.bg_button : R.drawable.bg_button_soft);
        t.setTextColor(color(c, primary ? R.color.off_white : R.color.obsidian));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 48));
        lp.topMargin = dp(c, 14);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    public static TextView note(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(12.5f);
        t.setTextColor(color(c, R.color.ink_soft));
        t.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }
}
