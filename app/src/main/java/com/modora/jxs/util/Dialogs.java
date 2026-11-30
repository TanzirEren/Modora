package com.modora.jxs.util;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.FrameLayout;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.function.Consumer;

public final class Dialogs {
    private Dialogs() {}

    public static void input(Context c, String title, String hint, String initial,
                             boolean multiLine, Consumer<String> ok) {
        final EditText et = new EditText(c);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setTextSize(14);
        if (multiLine) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            et.setMinLines(6);
            et.setGravity(Gravity.TOP | Gravity.START);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT);
            et.setSingleLine(true);
        }
        FrameLayout box = new FrameLayout(c);
        int pad = Ui.dp(c, 22);
        box.setPadding(pad, Ui.dp(c, 8), pad, 0);
        box.addView(et);
        new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("Save", (d, w) -> ok.accept(et.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void confirm(Context c, String title, String msg, String yesLabel, Runnable yes) {
        new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton(yesLabel, (d, w) -> yes.run())
                .setNegativeButton("Cancel", null)
                .show();
    }
}
