package com.modora.jxs.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.util.ActionSheet;
import com.modora.jxs.util.Dialogs;
import com.modora.jxs.util.PermissionHelper;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.SecureStore;
import com.modora.jxs.util.Ui;
import com.modora.jxs.util.Workspace;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.KeyStore;

public class SettingsActivity extends AppCompatActivity {

    private static final String URL_COMMUNITY = "https://t.me/arc9x";
    private static final String URL_WEBSITE = ""; // placeholder, add your community website here
    private static final String URL_GITHUB = "https://github.com/developer-tanzir/Modora";
    private static final String URL_DEV = "https://t.me/DeveloperTanzir";

    private LinearLayout list;

    private final ActivityResultLauncher<String> p12Picker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> { if (uri != null) importKeystore(uri); });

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
        section("AI");
        addRow(R.drawable.ic_cloud, "AI Providers", "Add providers, API keys and models",
                () -> startActivity(new Intent(this, ProvidersActivity.class)));
        addRow(R.drawable.ic_user, "Profile", "Name, skills and style used to personalize replies",
                () -> startActivity(new Intent(this, ProfileActivity.class)));
        addRow(R.drawable.ic_token, "Token usage", "Usage, limits and unlimited providers",
                () -> startActivity(new Intent(this, TokenActivity.class)));
        String sys = Prefs.systemPrompt();
        addRow(R.drawable.ic_edit, "Global system prompt", sys.isEmpty() ? "Not set" : sys.replace('\n', ' '),
                () -> Dialogs.input(this, "Global system prompt",
                        "e.g. You are a senior Android engineer. Answer in clear markdown.",
                        Prefs.systemPrompt(), true, t -> { Prefs.setSystemPrompt(t.trim()); buildRows(); }));

        section("AGENT");
        final boolean plan = "plan".equals(Prefs.mode());
        addRow(R.drawable.ic_terminal, "Agent mode", plan ? "Plan: planning only, no tools" : "Build: the agent can use tools",
                () -> { Prefs.setMode(plan ? "build" : "plan"); buildRows(); });
        addRow(R.drawable.ic_shield, "Ask before changes",
                Prefs.autoApprove() ? "Off: tools run automatically" : "On: confirm writes, pushes and signing",
                () -> { Prefs.putB("auto_approve", !Prefs.autoApprove()); buildRows(); });
        addRow(R.drawable.ic_list, "Max agent steps per message", String.valueOf(Prefs.maxSteps()),
                () -> Dialogs.input(this, "Max agent steps", "Number between 3 and 60", String.valueOf(Prefs.maxSteps()), false, t -> {
                    int v = Prefs.maxSteps();
                    try { v = Integer.parseInt(t.trim()); } catch (Exception ignored) {}
                    Prefs.putI("max_steps", Math.max(3, Math.min(60, v)));
                    buildRows();
                }));
        addRow(R.drawable.ic_folder, "Workspace folder", Workspace.root().getAbsolutePath() + "  (tap to copy)", () -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("Modora", Workspace.root().getAbsolutePath()));
            Ui.toast(this, "Path copied");
        });

        section("BUILD AND SIGN");
        boolean tok = !Prefs.ghToken().isEmpty();
        addRow(R.drawable.ic_github, "GitHub", tok ? "Token saved" + (Prefs.ghOwner().isEmpty() ? "" : "  |  owner " + Prefs.ghOwner())
                : "Token needed for push, build and download", this::githubDialog);
        boolean imported = !Prefs.s("sign_p12", "").isEmpty();
        addRow(R.drawable.ic_key, "Signing key", imported ? "Imported keystore (alias " + Prefs.s("sign_alias", "first") + ")"
                : "Device key (Android Keystore), used by sign_apk", this::signingSheet);

        section("DISPLAY AND NETWORK");
        addRow(R.drawable.ic_text, "Text size", Prefs.textSp() + " sp", this::pickTextSize);
        addRow(R.drawable.ic_globe, "Network", "IPv4 first: " + (Prefs.ipv4First() ? "on" : "off")
                + "  |  HTTP/1.1 only: " + (Prefs.http1() ? "on" : "off"), this::networkDialog);
        addRow(R.drawable.ic_shield, "All files access",
                PermissionHelper.hasAllFiles(this) ? "Granted" : "Not granted, tap to allow",
                () -> PermissionHelper.openAllFilesSettings(this));

        section("DATA");
        addRow(R.drawable.ic_trash, "Clear all chats", "Deletes every chat. Providers and keys stay.",
                () -> Dialogs.confirm(this, "Clear all chats", "Delete all chats and messages?", "Delete all", () ->
                        ModoraApp.IO.execute(() -> {
                            ModoraApp.db().messages().deleteAll();
                            ModoraApp.db().sessions().deleteAll();
                            ModoraApp.MAIN.post(() -> Ui.toast(this, "All chats deleted"));
                        })));
    }

    private void section(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(11.5f);
        t.setLetterSpacing(0.08f);
        t.setTextColor(Ui.color(this, R.color.ink_soft));
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 18), 0, Ui.dp(this, 4));
        list.addView(t);
    }

    private void addRow(int icon, String title, String sub, Runnable click) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_setting_row, list, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        ((TextView) row.findViewById(R.id.sub)).setText(sub);
        row.setOnClickListener(v -> click.run());
        list.addView(row);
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

    private void networkDialog() {
        final boolean[] checked = {Prefs.ipv4First(), Prefs.http1()};
        new MaterialAlertDialogBuilder(this).setTitle("Network (try these if replies are slow)")
                .setMultiChoiceItems(new String[]{"Try IPv4 first (fixes many slow connections)", "Force HTTP/1.1"},
                        checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Save", (d, w) -> {
                    Prefs.putB("ipv4_first", checked[0]);
                    Prefs.putB("http1", checked[1]);
                    buildRows();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void githubDialog() {
        Dialogs.input(this, "GitHub token", "ghp_... (scopes: repo, workflow). Leave empty to keep the saved one.", "", false, token -> {
            if (!token.trim().isEmpty()) Prefs.setGhToken(token);
            Dialogs.input(this, "GitHub owner", "Your username or organization", Prefs.ghOwner(), false, owner -> {
                Prefs.putS("gh_owner", owner.trim());
                buildRows();
                Ui.toast(this, "GitHub settings saved");
            });
        });
    }

    private void signingSheet() {
        ActionSheet.show(this, "Signing key for sign_apk",
                new String[]{"Use the device key (default)", "Import a PKCS12 keystore (.p12 / .pfx)", "Remove imported keystore"},
                new int[]{R.drawable.ic_key, R.drawable.ic_download, R.drawable.ic_trash},
                i -> {
                    if (i == 1) p12Picker.launch("*/*");
                    else {
                        Prefs.putS("sign_p12", "");
                        Prefs.putS("sign_pass_enc", "");
                        Prefs.putS("sign_alias", "");
                        buildRows();
                        Ui.toast(this, "Using the device key");
                    }
                });
    }

    private void importKeystore(final Uri uri) {
        ModoraApp.IO.execute(() -> {
            try {
                File dest = new File(getFilesDir(), "sign.p12");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                ModoraApp.MAIN.post(() -> Dialogs.input(this, "Keystore password", "Password", "", false, pass ->
                        Dialogs.input(this, "Key alias", "Alias (empty = first key in the file)", "", false, alias -> verifyKeystore(dest, pass, alias.trim()))));
            } catch (Exception e) {
                ModoraApp.MAIN.post(() -> Ui.toast(this, "Could not read the file: " + e.getMessage()));
            }
        });
    }

    private void verifyKeystore(final File f, final String pass, final String alias) {
        ModoraApp.IO.execute(() -> {
            try {
                KeyStore ks = KeyStore.getInstance("PKCS12");
                try (FileInputStream in = new FileInputStream(f)) { ks.load(in, pass.toCharArray()); }
                String a = alias;
                if (a.isEmpty()) a = ks.aliases().nextElement();
                if (!ks.isKeyEntry(a)) throw new Exception("alias \"" + a + "\" has no private key");
                final String fa = a;
                Prefs.putS("sign_p12", f.getAbsolutePath());
                Prefs.putS("sign_pass_enc", SecureStore.encrypt(pass));
                Prefs.putS("sign_alias", fa);
                ModoraApp.MAIN.post(() -> { buildRows(); Ui.toast(this, "Keystore imported"); });
            } catch (Exception e) {
                ModoraApp.MAIN.post(() -> new MaterialAlertDialogBuilder(this).setTitle("Could not open the keystore")
                        .setMessage(e.getMessage() + "\n\nAndroid reads PKCS12 only. If your file is a Java JKS keystore, convert it:\n"
                                + "keytool -importkeystore -srckeystore old.jks -destkeystore new.p12 -deststoretype PKCS12")
                        .setPositiveButton("OK", null).show());
            }
        });
    }
}
