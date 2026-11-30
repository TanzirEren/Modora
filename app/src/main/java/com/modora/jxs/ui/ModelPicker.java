package com.modora.jxs.ui;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.data.AppDb;
import com.modora.jxs.data.ModelEntity;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.Prefs;

import java.util.ArrayList;
import java.util.List;

/** Bottom sheet listing every enabled model, grouped by provider. */
public final class ModelPicker {
    private ModelPicker() {}

    public interface Pick { void on(ProviderEntity p, ModelEntity m); }

    private static class Row {
        String header;
        ProviderEntity p;
        ModelEntity m;
    }

    public static void show(final Activity a, final Pick pick) {
        final BottomSheetDialog d = new BottomSheetDialog(a);
        View v = LayoutInflater.from(a).inflate(R.layout.sheet_models, null);
        final RecyclerView rv = v.findViewById(R.id.rvModels);
        final EditText et = v.findViewById(R.id.etFilter);
        final TextView none = v.findViewById(R.id.tvNone);
        rv.setLayoutManager(new LinearLayoutManager(a));
        d.setContentView(v);
        d.setOnShowListener(x -> d.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED));
        d.show();

        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final List<ProviderEntity> providers = db.providers().enabled();
            final List<ModelEntity> models = db.models().enabledModels();
            ModoraApp.MAIN.post(() -> {
                if (models.isEmpty()) {
                    none.setVisibility(View.VISIBLE);
                    rv.setVisibility(View.GONE);
                    return;
                }
                final Adapter ad = new Adapter(providers, models, (p, m) -> { d.dismiss(); pick.on(p, m); });
                rv.setAdapter(ad);
                et.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int a1, int b, int c) {}
                    @Override public void onTextChanged(CharSequence s, int a1, int b, int c) {}
                    @Override public void afterTextChanged(Editable s) { ad.filter(s.toString()); }
                });
            });
        });
    }

    private static class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<ProviderEntity> providers;
        private final List<ModelEntity> models;
        private final List<Row> shown = new ArrayList<>();
        private final Pick pick;

        Adapter(List<ProviderEntity> providers, List<ModelEntity> models, Pick pick) {
            this.providers = providers;
            this.models = models;
            this.pick = pick;
            filter("");
        }

        void filter(String q) {
            String s = q.trim().toLowerCase();
            shown.clear();
            for (ProviderEntity p : providers) {
                List<Row> mine = new ArrayList<>();
                for (ModelEntity m : models) {
                    if (m.providerId != p.id) continue;
                    if (!s.isEmpty() && !m.modelId.toLowerCase().contains(s) && !p.name.toLowerCase().contains(s)) continue;
                    Row r = new Row(); r.p = p; r.m = m; mine.add(r);
                }
                if (mine.isEmpty()) continue;
                Row h = new Row(); h.header = p.name; shown.add(h);
                shown.addAll(mine);
            }
            notifyDataSetChanged();
        }

        @Override public int getItemViewType(int pos) { return shown.get(pos).header != null ? 0 : 1; }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LayoutInflater inf = LayoutInflater.from(parent.getContext());
            if (type == 0) return new RecyclerView.ViewHolder(inf.inflate(R.layout.item_model_header, parent, false)) {};
            return new RecyclerView.ViewHolder(inf.inflate(R.layout.item_model_row, parent, false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            Row r = shown.get(pos);
            View v = h.itemView;
            if (r.header != null) {
                ((TextView) v).setText(r.header.toUpperCase());
                return;
            }
            ((TextView) v.findViewById(R.id.tvModel)).setText(r.m.modelId);
            v.findViewById(R.id.tvFree).setVisibility(r.m.free == 1 ? View.VISIBLE : View.GONE);
            boolean sel = r.p.id == Prefs.selProvider() && r.m.modelId.equals(Prefs.selModel());
            ((ImageView) v.findViewById(R.id.ivCheck)).setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
            v.setOnClickListener(x -> pick.on(r.p, r.m));
        }

        @Override public int getItemCount() { return shown.size(); }
    }
}
