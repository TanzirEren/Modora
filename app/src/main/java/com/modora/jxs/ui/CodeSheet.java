package com.modora.jxs.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.modora.jxs.R;
import com.modora.jxs.util.Highlighter;
import com.modora.jxs.util.Ui;
import com.modora.jxs.util.Workspace;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Full-height viewer for code and tool output: highlighted, line numbers, copy / share / save. */
public final class CodeSheet {
    private CodeSheet() {}

    public static void show(final Activity a, final String title, final String lang, final String code,
                            final String mode, final File saveTo) {
        final BottomSheetDialog d = new BottomSheetDialog(a);
        View v = LayoutInflater.from(a).inflate(R.layout.sheet_code, null);
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        v.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (dm.heightPixels * 0.92)));

        int icon = R.drawable.ic_code;
        if ("edit".equals(mode)) icon = R.drawable.ic_edit;
        else if ("read".equals(mode)) icon = R.drawable.ic_eye;
        else if ("write".equals(mode) || "create".equals(mode) || "new".equals(mode)) icon = R.drawable.ic_file;
        ((ImageView) v.findViewById(R.id.ivMode)).setImageResource(icon);
        ((TextView) v.findViewById(R.id.tvTitle)).setText(title == null || title.isEmpty() ? "Code" : title);

        String shown = code == null ? "" : code;
        String[] lines = shown.split("\n", -1);
        ((TextView) v.findViewById(R.id.tvSub)).setText((lang == null || lang.isEmpty() ? "text" : lang) + "  |  " + lines.length + " lines");
        TextView gutter = v.findViewById(R.id.tvGutter);
        if (lines.length <= 4000) {
            StringBuilder g = new StringBuilder();
            for (int i = 1; i <= lines.length; i++) g.append(i).append(i < lines.length ? "\n" : "");
            gutter.setText(g);
        } else {
            gutter.setVisibility(View.GONE);
        }
        ((TextView) v.findViewById(R.id.tvCode)).setText(Highlighter.apply(shown, lang));

        v.findViewById(R.id.btnCopy).setOnClickListener(x -> {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Modora", shown));
            Ui.toast(a, "Copied");
        });
        v.findViewById(R.id.btnShare).setOnClickListener(x -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, shown);
            a.startActivity(Intent.createChooser(i, "Share"));
        });
        v.findViewById(R.id.btnSave).setOnClickListener(x -> {
            try {
                File target = saveTo;
                if (target == null) {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Modora");
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    String name = title == null || title.isEmpty() ? "code.txt" : new File(title).getName();
                    target = new File(dir, name.isEmpty() ? "code.txt" : name);
                }
                File p = target.getParentFile();
                if (p != null) //noinspection ResultOfMethodCallIgnored
                    p.mkdirs();
                try (FileOutputStream o = new FileOutputStream(target)) { o.write(shown.getBytes(StandardCharsets.UTF_8)); }
                Ui.toast(a, "Saved: " + target.getAbsolutePath());
            } catch (Exception e) {
                Ui.toast(a, "Could not save: " + e.getMessage());
            }
        });

        d.setContentView(v);
        d.setOnShowListener(x -> {
            BottomSheetBehavior<?> b = d.getBehavior();
            b.setSkipCollapsed(true);
            b.setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        d.show();
    }

    public static String ext(String name) { return Workspace.ext(name); }
}
