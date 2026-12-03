package com.modora.jxs.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.modora.jxs.R;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;

/** Personalization: what the assistant should know about you. Saved on the device only. */
public class ProfileActivity extends AppCompatActivity {

    private EditText etName, etAbout, etSkills, etLang, etRules;
    private MaterialSwitch swUse;
    private String style = "balanced";
    private final TextView[] chips = new TextView[3];
    private static final String[] KEYS = {"concise", "balanced", "detailed"};
    private static final String[] LABELS = {"Concise", "Balanced", "Detailed"};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout c = Ui.screen(this, "Profile");
        c.addView(Ui.note(this, "This stays on your device. Modora adds it to the system prompt so replies fit you."));

        c.addView(Ui.label(this, "Your name"));
        etName = Ui.field(this, "e.g. Tanzir", false);
        c.addView(etName);

        c.addView(Ui.label(this, "About you"));
        etAbout = Ui.field(this, "What you do, what you are building, your goals", true);
        c.addView(etAbout);

        c.addView(Ui.label(this, "Skills and favorite stack"));
        etSkills = Ui.field(this, "e.g. Java, XML, Smali, GitHub Actions", true);
        c.addView(etSkills);

        c.addView(Ui.label(this, "Reply language"));
        etLang = Ui.field(this, "e.g. Bangla, English (empty = same as you write)", false);
        c.addView(etLang);

        c.addView(Ui.label(this, "Reply style"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(LABELS[i]);
            t.setTextSize(13);
            t.setGravity(Gravity.CENTER);
            t.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f);
            if (i > 0) lp.setMarginStart(Ui.dp(this, 8));
            t.setOnClickListener(v -> { style = KEYS[idx]; refreshChips(); });
            chips[i] = t;
            row.addView(t, lp);
        }
        c.addView(row);

        c.addView(Ui.label(this, "Rules to always follow"));
        etRules = Ui.field(this, "e.g. Give complete files. Use Java and XML only.", true);
        c.addView(etRules);

        LinearLayout sw = new LinearLayout(this);
        sw.setGravity(Gravity.CENTER_VERTICAL);
        sw.setPadding(0, Ui.dp(this, 14), 0, 0);
        TextView st = new TextView(this);
        st.setText("Use this profile in chats");
        st.setTextSize(14);
        sw.addView(st, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        swUse = new MaterialSwitch(this);
        sw.addView(swUse);
        c.addView(sw);

        c.addView(Ui.button(this, "Save profile", true, v -> save()));

        etName.setText(Prefs.s("p_name", ""));
        etAbout.setText(Prefs.s("p_about", ""));
        etSkills.setText(Prefs.s("p_skills", ""));
        etLang.setText(Prefs.s("p_lang", ""));
        etRules.setText(Prefs.s("p_rules", ""));
        style = Prefs.s("p_style", "balanced");
        swUse.setChecked(Prefs.b("p_use", true));
        refreshChips();
    }

    private void refreshChips() {
        for (int i = 0; i < 3; i++) {
            boolean sel = KEYS[i].equals(style);
            chips[i].setBackgroundResource(sel ? R.drawable.bg_button : R.drawable.bg_button_soft);
            chips[i].setTextColor(Ui.color(this, sel ? R.color.off_white : R.color.obsidian));
        }
    }

    private void save() {
        Prefs.putS("p_name", etName.getText().toString().trim());
        Prefs.putS("p_about", etAbout.getText().toString().trim());
        Prefs.putS("p_skills", etSkills.getText().toString().trim());
        Prefs.putS("p_lang", etLang.getText().toString().trim());
        Prefs.putS("p_rules", etRules.getText().toString().trim());
        Prefs.putS("p_style", style);
        Prefs.putB("p_use", swUse.isChecked());
        Ui.toast(this, "Profile saved");
        finish();
    }
}
