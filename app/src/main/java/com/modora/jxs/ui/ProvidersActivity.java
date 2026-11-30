package com.modora.jxs.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.ai.KeyUtil;
import com.modora.jxs.data.AppDb;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.Dialogs;

import java.util.ArrayList;
import java.util.List;

public class ProvidersActivity extends AppCompatActivity {

    private RecyclerView rv;
    private View empty;
    private final List<ProviderEntity> items = new ArrayList<>();
    private final List<int[]> counts = new ArrayList<>(); // [enabledModels, keys]
    private Adapter adapter;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_providers);
        rv = findViewById(R.id.rvProviders);
        empty = findViewById(R.id.tvEmpty);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnAdd).setOnClickListener(v ->
                startActivity(new Intent(this, ProviderEditActivity.class)));
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new Adapter();
        rv.setAdapter(adapter);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final List<ProviderEntity> list = db.providers().all();
            final List<int[]> c = new ArrayList<>();
            for (ProviderEntity p : list) {
                c.add(new int[]{db.models().countEnabled(p.id), KeyUtil.keys(p).size()});
            }
            ModoraApp.MAIN.post(() -> {
                items.clear(); items.addAll(list);
                counts.clear(); counts.addAll(c);
                adapter.notifyDataSetChanged();
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void edit(ProviderEntity p) {
        Intent i = new Intent(this, ProviderEditActivity.class);
        i.putExtra(ProviderEditActivity.EXTRA_ID, p.id);
        startActivity(i);
    }

    private void delete(final ProviderEntity p) {
        Dialogs.confirm(this, "Delete provider", "Remove \"" + p.name + "\" with its keys and models?", "Delete", () ->
                ModoraApp.IO.execute(() -> {
                    AppDb db = ModoraApp.db();
                    db.models().deleteByProvider(p.id);
                    db.providers().delete(p);
                    load();
                }));
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_provider, parent, false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            final ProviderEntity p = items.get(pos);
            int[] c = counts.get(pos);
            View v = h.itemView;
            ((TextView) v.findViewById(R.id.tvName)).setText(p.name);
            ((TextView) v.findViewById(R.id.tvUrl)).setText(p.baseUrl);
            ((TextView) v.findViewById(R.id.tvInfo)).setText(c[0] + " models on  |  " + c[1]
                    + (c[1] == 1 ? " key" : " keys") + "  |  "
                    + (ProviderEntity.T_ANTHROPIC.equals(p.type) ? "Anthropic" : "OpenAI-compatible"));
            MaterialSwitch sw = v.findViewById(R.id.swEnabled);
            sw.setOnCheckedChangeListener(null);
            sw.setChecked(p.enabled == 1);
            sw.setOnCheckedChangeListener((btn, checked) -> {
                p.enabled = checked ? 1 : 0;
                ModoraApp.IO.execute(() -> ModoraApp.db().providers().update(p));
            });
            v.setOnClickListener(x -> edit(p));
            v.findViewById(R.id.btnMore).setOnClickListener(x -> {
                PopupMenu pm = new PopupMenu(ProvidersActivity.this, x);
                pm.getMenu().add(0, 1, 0, "Edit");
                pm.getMenu().add(0, 2, 1, "Delete");
                pm.setOnMenuItemClickListener(item -> {
                    if (item.getItemId() == 1) edit(p); else delete(p);
                    return true;
                });
                pm.show();
            });
        }

        @Override public int getItemCount() { return items.size(); }
    }
}
