package com.modora.jxs.util;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.modora.jxs.R;

public final class ActionSheet {
    private ActionSheet() {}

    public interface Pick { void on(int index); }

    public static void show(Context c, String title, String[] labels, int[] icons, Pick pick) {
        final BottomSheetDialog d = new BottomSheetDialog(c);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 18));
        if (title != null) {
            TextView t = new TextView(c);
            t.setText(title);
            t.setTextSize(13);
            t.setTextColor(c.getResources().getColor(R.color.ink_soft));
            t.setPadding(Ui.dp(c, 22), Ui.dp(c, 10), Ui.dp(c, 22), Ui.dp(c, 6));
            root.addView(t);
        }
        for (int i = 0; i < labels.length; i++) {
            View row = LayoutInflater.from(c).inflate(R.layout.item_action_row, root, false);
            ImageView iv = row.findViewById(R.id.icon);
            if (icons != null && icons[i] != 0) iv.setImageResource(icons[i]); else iv.setVisibility(View.GONE);
            ((TextView) row.findViewById(R.id.label)).setText(labels[i]);
            final int idx = i;
            row.setOnClickListener(v -> { d.dismiss(); pick.on(idx); });
            root.addView(row);
        }
        d.setContentView(root);
        d.show();
    }
}
