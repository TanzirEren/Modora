package com.modora.jxs.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.modora.jxs.R;
import com.modora.jxs.data.ProjectEntity;
import com.modora.jxs.data.SessionEntity;
import com.modora.jxs.util.Ui;

import java.util.ArrayList;
import java.util.List;

public class DrawerAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public static class Row {
        int type; // 0 header, 1 project, 2 chat
        String text;
        boolean showAdd;
        ProjectEntity project;
        SessionEntity session;
        boolean expanded;
        boolean indent;
    }

    public static Row header(String text, boolean showAdd) {
        Row r = new Row(); r.type = 0; r.text = text; r.showAdd = showAdd; return r;
    }

    public static Row project(ProjectEntity p, boolean expanded) {
        Row r = new Row(); r.type = 1; r.project = p; r.expanded = expanded; return r;
    }

    public static Row chat(SessionEntity s, boolean indent) {
        Row r = new Row(); r.type = 2; r.session = s; r.indent = indent; return r;
    }

    public interface Listener {
        void onChat(SessionEntity s);
        void onChatMore(SessionEntity s, View anchor);
        void onProjectToggle(ProjectEntity p);
        void onProjectMore(ProjectEntity p, View anchor);
        void onAddProject();
    }

    private final List<Row> rows = new ArrayList<>();
    private final Listener listener;
    private long current;

    public DrawerAdapter(Listener l) { this.listener = l; }

    public void setRows(List<Row> r, long currentSession) {
        rows.clear();
        rows.addAll(r);
        current = currentSession;
        notifyDataSetChanged();
    }

    public void setCurrent(long id) {
        current = id;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) { return rows.get(position).type; }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (type == 0) return new HeaderVH(inf.inflate(R.layout.item_drawer_header, parent, false));
        if (type == 1) return new ProjectVH(inf.inflate(R.layout.item_drawer_project, parent, false));
        return new ChatVH(inf.inflate(R.layout.item_drawer_chat, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
        Row r = rows.get(pos);
        if (h instanceof HeaderVH) {
            HeaderVH v = (HeaderVH) h;
            v.title.setText(r.text.toUpperCase());
            v.add.setVisibility(r.showAdd ? View.VISIBLE : View.INVISIBLE);
            v.add.setOnClickListener(x -> listener.onAddProject());
        } else if (h instanceof ProjectVH) {
            ProjectVH v = (ProjectVH) h;
            v.name.setText(r.project.name);
            v.chevron.setRotation(r.expanded ? 90f : 0f);
            v.itemView.setOnClickListener(x -> listener.onProjectToggle(r.project));
            v.more.setOnClickListener(x -> listener.onProjectMore(r.project, x));
        } else {
            ChatVH v = (ChatVH) h;
            v.name.setText(r.session.title);
            v.pin.setVisibility(r.session.pinned == 1 ? View.VISIBLE : View.GONE);
            v.root.setBackgroundResource(r.session.id == current ? R.drawable.bg_row_selected : R.drawable.bg_ripple_row);
            int start = Ui.dp(v.root.getContext(), r.indent ? 32 : 10);
            v.root.setPaddingRelative(start, 0, Ui.dp(v.root.getContext(), 2), 0);
            v.root.setOnClickListener(x -> listener.onChat(r.session));
            v.more.setOnClickListener(x -> listener.onChatMore(r.session, x));
        }
    }

    @Override
    public int getItemCount() { return rows.size(); }

    static class HeaderVH extends RecyclerView.ViewHolder {
        final TextView title; final ImageButton add;
        HeaderVH(View v) { super(v); title = v.findViewById(R.id.tvHeader); add = v.findViewById(R.id.btnAdd); }
    }

    static class ProjectVH extends RecyclerView.ViewHolder {
        final TextView name; final ImageView chevron; final ImageButton more;
        ProjectVH(View v) {
            super(v);
            name = v.findViewById(R.id.tvName);
            chevron = v.findViewById(R.id.ivChevron);
            more = v.findViewById(R.id.btnMore);
        }
    }

    static class ChatVH extends RecyclerView.ViewHolder {
        final View root; final TextView name; final ImageView pin; final ImageButton more;
        ChatVH(View v) {
            super(v);
            root = v.findViewById(R.id.root);
            name = v.findViewById(R.id.tvName);
            pin = v.findViewById(R.id.ivPin);
            more = v.findViewById(R.id.btnMore);
        }
    }
}
