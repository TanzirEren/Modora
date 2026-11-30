package com.modora.jxs.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.modora.jxs.R;
import com.modora.jxs.util.Dialogs;
import com.modora.jxs.util.PermissionHelper;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;

public class SettingsActivity extends AppCompatActivity {

    private static final String URL_COMMUNITY = "https://t.me/arc9x";
    private static final String URL_WEBSITE = ""; // placeholder, add your community website here
    private static final String URL_GITHUB = "https://github.com/developer-tanzir/Modora";
    private static final String URL_DEV = "https://t.me/DeveloperTanzir";

    private LinearLayout list;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);
        list = findViewById(R.id.list);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.tvAbout)).setText("Modora v0.0.1\nDeveloper: Sh. Tanzir");
        findViewById(R.id.btnTg).setOnClickListener(v -> open(URL_COMMUNITY));
        findViewById(R.id.btnWeb).setOnClickListener(v -> open(URL_WEBSITE));
        findViewById(R.id.btnGit).setOnClickListener(v -> open(URL_GITHUB));
        findViewById(R.id.btnDev).setOnClickListener(v -> open(URL_DEV));
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildRows();
    }

    private void open(String url) {
        if (url.isEmpty()) { Ui.toast(this, "Website link coming soon"); return; }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Ui.toast(this, "No app can open this link");
        }
    }

    private void buildRows() {
        list.removeAllViews();
        addRow(R.drawable.ic_cloud, "AI Providers", "Add providers, API keys and models",
                () -> startActivity(new Intent(this, ProvidersActivity.class)));

        String sys = Prefs.systemPrompt();
        addRow(R.drawable.ic_edit, "System prompt",
                sys.isEmpty() ? "Not set" : sys.replace('\n', ' '),
                () -> Dialogs.input(this, "Global system prompt",
                        "e.g. You are a senior Android engineer. Answer in clear markdown.",
                        Prefs.systemPrompt(), true, t -> { Prefs.setSystemPrompt(t.trim()); buildRows(); }));

        addRow(R.drawable.ic_text, "Text size", Prefs.textSp() + " sp", this::pickTextSize);

        boolean ok = PermissionHelper.hasAllFiles(this);
        addRow(R.drawable.ic_shield, "All files access", ok ? "Granted" : "Not granted, tap to allow",
                () -> PermissionHelper.openAllFilesSettings(this));
    }

    private void pickTextSize() {
        final int[] sizes = {13, 14, 16, 18};
        String[] labels = {"Small (13)", "Default (14)", "Medium (16)", "Large (18)"};
        int cur = 1;
        for (int i = 0; i < sizes.length; i++) if (sizes[i] == Prefs.textSp()) cur = i;
        new MaterialAlertDialogBuilder(this).setTitle("Text size")
                .setSingleChoiceItems(labels, cur, (d, which) -> {
                    Prefs.setTextSp(sizes[which]);
                    d.dismiss();
                    buildRows();
                }).show();
    }

    private void addRow(int icon, String title, String sub, Runnable click) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_setting_row, list, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        ((TextView) row.findViewById(R.id.sub)).setText(sub);
        row.setOnClickListener(v -> click.run());
        list.addView(row);
    }
}
