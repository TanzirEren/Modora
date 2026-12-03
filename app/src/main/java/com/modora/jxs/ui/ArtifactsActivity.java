package com.modora.jxs.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.util.Dialogs;
import com.modora.jxs.util.ExtraDb;
import com.modora.jxs.util.Installer;
import com.modora.jxs.util.Ui;
import com.modora.jxs.util.Workspace;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;

/** APKs the agent built or signed, and web previews it registered. */
public class ArtifactsActivity extends AppCompatActivity {

    private LinearLayout content;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        content = Ui.screen(this, "Artifacts");
    }

    @Override
    protected void onResume() {
        super.onResume();
        ModoraApp.IO.execute(() -> {
            final List<ExtraDb.Artifact> list = ExtraDb.get().artifacts();
            ModoraApp.MAIN.post(() -> render(list));
        });
    }

    private void render(List<ExtraDb.Artifact> list) {
        content.removeAllViews();
        content.addView(Ui.note(this, "Workspace folder: " + Workspace.root().getAbsolutePath()));
        if (list.isEmpty()) {
            content.addView(Ui.note(this, "No artifacts yet. When the agent builds an APK, signs one or registers a web preview, it appears here."));
            return;
        }
        for (final ExtraDb.Artifact a : list) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_artifact, content, false);
            ((TextView) row.findViewById(R.id.tvName)).setText(a.name);
            ((ImageView) row.findViewById(R.id.ivKind)).setImageResource(
                    "apk".equals(a.kind) ? R.drawable.ic_box : "web".equals(a.kind) ? R.drawable.ic_globe : R.drawable.ic_file);
            boolean exists = new File(a.path).exists();
            ((TextView) row.findViewById(R.id.tvInfo)).setText(a.kind + "  |  " + Workspace.human(a.size) + "  |  "
                    + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(a.createdAt))
                    + (exists ? "" : "  |  file missing") + "\n" + a.path);
            row.setOnClickListener(v -> open(a));
            row.findViewById(R.id.btnMore).setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(this, v);
                pm.getMenu().add(0, 1, 0, "apk".equals(a.kind) ? "Install" : "Open");
                pm.getMenu().add(0, 2, 1, "Share");
                pm.getMenu().add(0, 3, 2, "Remove from list");
                pm.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) open(a);
                    else if (item.getItemId() == 2) share(a);
                    else Dialogs.confirm(this, "Remove", "Remove \"" + a.name + "\" from Artifacts? (the file stays on disk)", "Remove", () -> {
                        ModoraApp.IO.execute(() -> { ExtraDb.get().deleteArtifact(a.id); ModoraApp.MAIN.post(this::onResume); });
                    });
                    return true;
                });
                pm.show();
            });
            content.addView(row);
        }
    }

    private void open(ExtraDb.Artifact a) {
        File f = new File(a.path);
        if (!f.exists()) { Ui.toast(this, "File not found: " + a.path); return; }
        if ("apk".equals(a.kind)) {
            Installer.install(this, f);
        } else if ("web".equals(a.kind)) {
            Intent i = new Intent(this, PreviewActivity.class);
            i.putExtra("path", a.path);
            i.putExtra("title", a.name);
            startActivity(i);
        } else {
            share(a);
        }
    }

    private void share(ExtraDb.Artifact a) {
        File f = new File(a.path);
        if (!f.exists()) { Ui.toast(this, "File not found"); return; }
        Installer.share(this, f, "apk".equals(a.kind) ? "application/vnd.android.package-archive" : "*/*");
    }
}
