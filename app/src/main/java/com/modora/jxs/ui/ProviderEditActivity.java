package com.modora.jxs.ui;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.ai.KeyUtil;
import com.modora.jxs.ai.ModelFetcher;
import com.modora.jxs.ai.ProviderPresets;
import com.modora.jxs.data.AppDb;
import com.modora.jxs.data.ModelEntity;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Add / edit a provider: keys (with auto-rotation), models, free tags and per-model switches. */
public class ProviderEditActivity extends AppCompatActivity {

    public static final String EXTRA_ID = "id";

    private static class PModel {
        String id;
        boolean free;
        boolean on;
    }

    private long providerId;
    private EditText etName, etBase, etKeys, etManual, etFilter;
    private MaterialButtonToggleGroup toggle;
    private TextView btnFetch, tvStatus, tvCount;
    private View progress, modelsBox;
    private RecyclerView rv;
    private final List<PModel> models = new ArrayList<>();
    private final List<PModel> shown = new ArrayList<>();
    private PAdapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_provider_edit);
        providerId = getIntent().getLongExtra(EXTRA_ID, 0);

        etName = findViewById(R.id.etName);
        etBase = findViewById(R.id.etBase);
        etKeys = findViewById(R.id.etKeys);
        etManual = findViewById(R.id.etModelsManual);
        etFilter = findViewById(R.id.etFilter);
        toggle = findViewById(R.id.toggleType);
        btnFetch = findViewById(R.id.btnFetch);
        tvStatus = findViewById(R.id.tvFetchStatus);
        tvCount = findViewById(R.id.tvCount);
        progress = findViewById(R.id.progress);
        modelsBox = findViewById(R.id.modelsBox);
        rv = findViewById(R.id.rvModels);

        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PAdapter();
        rv.setAdapter(adapter);
        toggle.check(R.id.btnTypeOpenAi);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnPreset).setOnClickListener(v -> choosePreset());
        btnFetch.setOnClickListener(v -> fetch());
        findViewById(R.id.btnSave).setOnClickListener(v -> save());
        findViewById(R.id.btnAll).setOnClickListener(v -> { for (PModel m : shown) m.on = true; refreshList(); });
        findViewById(R.id.btnNone).setOnClickListener(v -> { for (PModel m : shown) m.on = false; refreshList(); });
        findViewById(R.id.btnFree).setOnClickListener(v -> {
            boolean any = false;
            for (PModel m : shown) if (m.free) any = true;
            if (!any) { Ui.toast(this, "No models are tagged free here"); return; }
            for (PModel m : shown) m.on = m.free;
            refreshList();
        });
        etFilter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { applyFilter(); }
        });

        if (providerId != 0) loadExisting();
    }

    private String selectedType() {
        return toggle.getCheckedButtonId() == R.id.btnTypeAnthropic
                ? ProviderEntity.T_ANTHROPIC : ProviderEntity.T_OPENAI;
    }

    private void choosePreset() {
        List<ProviderPresets.Preset> all = ProviderPresets.ALL;
        String[] labels = new String[all.size() + 1];
        labels[0] = "Custom (blank)";
        for (int i = 0; i < all.size(); i++) {
            labels[i + 1] = all.get(i).name + (all.get(i).freeTier ? "   (free tier)" : "");
        }
        new MaterialAlertDialogBuilder(this).setTitle("Choose a preset")
                .setItems(labels, (d, which) -> {
                    if (which == 0) { etName.setText(""); etBase.setText(""); return; }
                    ProviderPresets.Preset p = all.get(which - 1);
                    etName.setText(p.name);
                    etBase.setText(p.baseUrl);
                    toggle.check(ProviderEntity.T_ANTHROPIC.equals(p.type)
                            ? R.id.btnTypeAnthropic : R.id.btnTypeOpenAi);
                }).show();
    }

    private List<String> parseLines(EditText et) {
        List<String> out = new ArrayList<>();
        for (String line : et.getText().toString().split("\\r?\\n")) {
            String s = line.trim();
            if (!s.isEmpty() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------------ fetch

    private ModelFetcher.Task fetchTask;

    private void fetch() {
        if (fetchTask != null) { // second tap cancels
            fetchTask.cancel();
            fetchTask = null;
            progress.setVisibility(View.GONE);
            btnFetch.setText("Fetch models");
            tvStatus.setText("Cancelled.");
            return;
        }
        final String base = etBase.getText().toString().trim();
        if (base.isEmpty()) { Ui.toast(this, "Enter the base URL first"); return; }
        List<String> keys = parseLines(etKeys);
        String key = keys.isEmpty() ? "" : keys.get(0);
        progress.setVisibility(View.VISIBLE);
        btnFetch.setText("Cancel");
        tvStatus.setText("Fetching models (gives up after 25 s)...");
        fetchTask = ModelFetcher.fetch(selectedType(), base, key, new ModelFetcher.Cb() {
            @Override
            public void ok(List<ModelFetcher.Item> items, String timing) {
                fetchTask = null;
                progress.setVisibility(View.GONE);
                btnFetch.setText("Fetch models");
                Map<String, PModel> old = new HashMap<>();
                for (PModel m : models) old.put(m.id, m);
                List<PModel> merged = new ArrayList<>();
                int free = 0;
                boolean small = items.size() <= 20;
                for (ModelFetcher.Item it : items) {
                    PModel prev = old.remove(it.id);
                    PModel m = new PModel();
                    m.id = it.id;
                    m.free = it.free;
                    m.on = prev != null ? prev.on : small;
                    if (it.free) free++;
                    merged.add(m);
                }
                merged.addAll(old.values()); // keep models that were typed by hand
                models.clear();
                models.addAll(merged);
                tvStatus.setText("Fetched " + items.size() + " models (" + free + " free).  " + timing);
                applyFilter();
            }

            @Override
            public void fail(String message) {
                fetchTask = null;
                progress.setVisibility(View.GONE);
                btnFetch.setText("Fetch models");
                tvStatus.setText("Failed: " + message);
            }
        });
    }

    // ------------------------------------------------------------------ list

    private void applyFilter() {
        String q = etFilter.getText().toString().trim().toLowerCase();
        shown.clear();
        for (PModel m : models) if (q.isEmpty() || m.id.toLowerCase().contains(q)) shown.add(m);
        modelsBox.setVisibility(models.isEmpty() ? View.GONE : View.VISIBLE);
        refreshList();
    }

    private void refreshList() {
        adapter.notifyDataSetChanged();
        updateCount();
    }

    private void updateCount() {
        int on = 0;
        for (PModel m : models) if (m.on) on++;
        tvCount.setText(on + " of " + models.size() + " models enabled");
    }

    private class PAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_pmodel, parent, false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            final PModel pm = shown.get(pos);
            CheckBox cb = h.itemView.findViewById(R.id.cb);
            cb.setOnCheckedChangeListener(null);
            cb.setText(pm.id);
            cb.setChecked(pm.on);
            cb.setOnCheckedChangeListener((btn, checked) -> { pm.on = checked; updateCount(); });
            h.itemView.findViewById(R.id.tvFree).setVisibility(pm.free ? View.VISIBLE : View.GONE);
        }

        @Override public int getItemCount() { return shown.size(); }
    }

    // ------------------------------------------------------------------ load / save

    private void loadExisting() {
        ((TextView) findViewById(R.id.tvHeader)).setText("Edit provider");
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final ProviderEntity p = db.providers().get(providerId);
            if (p == null) return;
            final List<ModelEntity> list = db.models().byProvider(providerId);
            final List<String> keys = KeyUtil.keys(p);
            ModoraApp.MAIN.post(() -> {
                etName.setText(p.name);
                etBase.setText(p.baseUrl);
                toggle.check(ProviderEntity.T_ANTHROPIC.equals(p.type)
                        ? R.id.btnTypeAnthropic : R.id.btnTypeOpenAi);
                etKeys.setText(TextUtils.join("\n", keys));
                models.clear();
                for (ModelEntity me : list) {
                    PModel m = new PModel();
                    m.id = me.modelId;
                    m.free = me.free == 1;
                    m.on = me.enabled == 1;
                    models.add(m);
                }
                applyFilter();
            });
        });
    }

    private void save() {
        final String name = etName.getText().toString().trim();
        final String base = etBase.getText().toString().trim();
        if (name.isEmpty()) { Ui.toast(this, "Enter a provider name"); return; }
        if (base.isEmpty()) { Ui.toast(this, "Enter the base URL"); return; }
        final List<String> keys = parseLines(etKeys);
        final String type = selectedType();

        // hand-typed model ids become enabled models
        for (String id : parseLines(etManual)) {
            boolean exists = false;
            for (PModel m : models) if (m.id.equals(id)) { m.on = true; exists = true; }
            if (!exists) {
                PModel m = new PModel();
                m.id = id;
                m.on = true;
                models.add(m);
            }
        }
        final List<PModel> snapshot = new ArrayList<>(models);

        ModoraApp.IO.execute(() -> {
            try {
                AppDb db = ModoraApp.db();
                ProviderEntity p = providerId != 0 ? db.providers().get(providerId) : null;
                boolean isNew = p == null;
                if (isNew) p = new ProviderEntity();
                p.name = name;
                p.baseUrl = base;
                p.type = type;
                p.keysEnc = KeyUtil.encode(keys);
                if (isNew) {
                    p.enabled = 1;
                    p.sortOrder = db.providers().all().size();
                    p.id = db.providers().insert(p);
                } else {
                    db.providers().update(p);
                }
                db.models().deleteByProvider(p.id);
                List<ModelEntity> rows = new ArrayList<>();
                String firstOn = null;
                for (PModel pm : snapshot) {
                    ModelEntity me = new ModelEntity();
                    me.providerId = p.id;
                    me.modelId = pm.id;
                    me.free = pm.free ? 1 : 0;
                    me.enabled = pm.on ? 1 : 0;
                    if (pm.on && firstOn == null) firstOn = pm.id;
                    rows.add(me);
                }
                if (!rows.isEmpty()) db.models().insertAll(rows);
                if (Prefs.selModel().isEmpty() && firstOn != null) Prefs.setSelection(p.id, firstOn);
                ModoraApp.MAIN.post(() -> { Ui.toast(this, "Saved"); finish(); });
            } catch (Exception e) {
                final String m = e.getMessage();
                ModoraApp.MAIN.post(() -> Ui.toast(this, "Could not save: " + m));
            }
        });
    }
}
