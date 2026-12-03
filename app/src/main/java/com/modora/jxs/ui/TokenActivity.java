package com.modora.jxs.ui;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.data.AppDb;
import com.modora.jxs.data.ModelUsage;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.Dialogs;
import com.modora.jxs.util.ExtraDb;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;

import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Token usage, per-provider limits and the infinity marker for unlimited providers. */
public class TokenActivity extends AppCompatActivity {

    private LinearLayout content;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        content = Ui.screen(this, "Token usage");
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private static String n(long v) { return String.format(Locale.US, "%,d", v); }

    private void load() {
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final long allIn = db.messages().totalIn(), allOut = db.messages().totalOut();
            final List<ModelUsage> byModel = db.messages().usageByModel();
            final List<ProviderEntity> providers = db.providers().all();
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
            final long[] today = ExtraDb.get().totals(cal.getTimeInMillis());
            final long[] week = ExtraDb.get().totals(System.currentTimeMillis() - 7L * 86400000L);
            final List<ExtraDb.UsageRow> byProvider = ExtraDb.get().usageByProvider(0);
            ModoraApp.MAIN.post(() -> render(allIn, allOut, today, week, byModel, providers, byProvider));
        });
    }

    private void render(long allIn, long allOut, long[] today, long[] week, List<ModelUsage> byModel,
                        List<ProviderEntity> providers, List<ExtraDb.UsageRow> byProvider) {
        content.removeAllViews();

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statCard("Today", today[0] + today[1], today[2] + " requests"), cardLp(false));
        stats.addView(statCard("7 days", week[0] + week[1], week[2] + " requests"), cardLp(true));
        stats.addView(statCard("All chats", allIn + allOut, "in " + n(allIn) + " / out " + n(allOut)), cardLp(true));
        content.addView(stats);

        content.addView(Ui.label(this, "PROVIDERS  (tap to set a token limit)"));
        if (providers.isEmpty()) content.addView(Ui.note(this, "No providers yet."));
        for (final ProviderEntity p : providers) {
            ExtraDb.UsageRow u = null;
            for (ExtraDb.UsageRow r : byProvider) if (r.providerId == p.id) u = r;
            final long used = u == null ? 0 : u.tin + u.tout;
            final long limit = Prefs.tokenLimit(p.id);

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_field);
            card.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cl.bottomMargin = Ui.dp(this, 10);

            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(p.name);
            name.setTextSize(14.5f);
            top.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (limit <= 0) {
                ImageView inf = new ImageView(this);
                inf.setImageResource(R.drawable.ic_infinity);
                top.addView(inf, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
            } else {
                TextView pct = new TextView(this);
                pct.setText(Math.min(100, used * 100 / limit) + "%");
                pct.setTextSize(13);
                top.addView(pct);
            }
            card.addView(top);

            TextView line = new TextView(this);
            line.setTextSize(12);
            line.setTextColor(Ui.color(this, R.color.ink_soft));
            line.setText(limit <= 0
                    ? n(used) + " tokens used  |  unlimited"
                    : n(used) + " of " + n(limit) + " used  |  " + n(Math.max(0, limit - used)) + " left");
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ll.topMargin = Ui.dp(this, 4);
            card.addView(line, ll);

            if (limit > 0) {
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(1000);
                bar.setProgress((int) Math.min(1000, used * 1000 / limit));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
                bl.topMargin = Ui.dp(this, 8);
                card.addView(bar, bl);
            }
            if (u != null && u.avgTtft > 0) {
                TextView t = new TextView(this);
                t.setText("avg first token " + (u.avgTtft < 1000 ? u.avgTtft + "ms" : String.format(Locale.US, "%.1fs", u.avgTtft / 1000.0))
                        + "  |  " + u.n + " replies");
                t.setTextSize(11);
                t.setTextColor(Ui.color(this, R.color.ink_soft));
                card.addView(t);
            }
            card.setOnClickListener(v -> Dialogs.input(this, "Token limit for " + p.name,
                    "Number of tokens (empty = unlimited)", limit <= 0 ? "" : String.valueOf(limit), false, text -> {
                        long v2 = 0;
                        try { v2 = Long.parseLong(text.trim().replace(",", "")); } catch (Exception ignored) {}
                        Prefs.setTokenLimit(p.id, Math.max(0, v2));
                        load();
                    }));
            content.addView(card, cl);
        }
        content.addView(Ui.note(this, "Usage per provider is counted from the moment this version was installed. "
                + "Providers rarely report remaining balance through the API, so limits here are your own budget."));

        content.addView(Ui.label(this, "BY MODEL  (all chats)"));
        if (byModel.isEmpty()) content.addView(Ui.note(this, "Nothing yet."));
        for (ModelUsage m : byModel) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            TextView t = new TextView(this);
            t.setText(m.model);
            t.setTextSize(13.5f);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            row.addView(t);
            TextView s = new TextView(this);
            s.setText("in " + n(m.tin) + "  |  out " + n(m.tout) + "  |  " + m.n + " replies");
            s.setTextSize(11.5f);
            s.setTextColor(Ui.color(this, R.color.ink_soft));
            row.addView(s);
            content.addView(row);
        }
    }

    private LinearLayout.LayoutParams cardLp(boolean margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (margin) lp.setMarginStart(Ui.dp(this, 8));
        return lp;
    }

    private View statCard(String label, long tokens, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.bg_field);
        c.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(11.5f);
        l.setTextColor(Ui.color(this, R.color.ink_soft));
        c.addView(l);
        TextView v = new TextView(this);
        v.setText(n(tokens));
        v.setTextSize(18);
        c.addView(v);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(10.5f);
        s.setTextColor(Ui.color(this, R.color.ink_soft));
        c.addView(s);
        return c;
    }
}
