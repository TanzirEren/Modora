package com.modora.jxs.ui;

import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.modora.jxs.R;
import com.modora.jxs.ai.AttachUtil;
import com.modora.jxs.data.MessageEntity;

import java.util.ArrayList;
import java.util.List;

import io.noties.markwon.Markwon;

public class MessageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {
        void onUserLong(MessageEntity m);
        void onCopy(MessageEntity m);
        void onRegen(MessageEntity m);
        void onShare(MessageEntity m);
    }

    private final List<MessageEntity> items = new ArrayList<>();
    private final Listener listener;
    private final Markwon markwon;
    private long streamingId = -1;
    private int textSp = 14;

    public MessageAdapter(Markwon markwon, Listener listener) {
        this.markwon = markwon;
        this.listener = listener;
    }

    public void setItems(List<MessageEntity> list) {
        items.clear();
        items.addAll(list);
        notifyDataSetChanged();
    }

    public void setTextSp(int sp) {
        if (sp != textSp) { textSp = sp; notifyDataSetChanged(); }
    }

    public void setStreamingId(long id) {
        long old = streamingId;
        streamingId = id;
        refreshById(old);
        refreshById(id);
    }

    private void refreshById(long id) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id == id) { notifyItemChanged(i); return; }
        }
    }

    public void refresh(MessageEntity m) {
        int pos = items.indexOf(m);
        if (pos >= 0) notifyItemChanged(pos);
    }

    /** Cheap partial update used for every streamed chunk. */
    public void streamText(MessageEntity m, String text) {
        m.content = text;
        int pos = items.indexOf(m);
        if (pos >= 0) notifyItemChanged(pos, "t");
    }

    @Override
    public int getItemViewType(int position) {
        return "user".equals(items.get(position).role) ? 0 : 1;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (viewType == 0) return new UserVH(inf.inflate(R.layout.item_msg_user, parent, false));
        return new AiVH(inf.inflate(R.layout.item_msg_ai, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
        MessageEntity m = items.get(pos);
        if (h instanceof UserVH) ((UserVH) h).bind(m); else ((AiVH) h).bind(m);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && h instanceof AiVH) {
            ((AiVH) h).renderText(items.get(pos));
        } else {
            super.onBindViewHolder(h, pos, payloads);
        }
    }

    @Override
    public int getItemCount() { return items.size(); }

    // ------------------------------------------------------------------

    class UserVH extends RecyclerView.ViewHolder {
        final TextView tv, att;

        UserVH(View v) {
            super(v);
            tv = v.findViewById(R.id.tvUser);
            att = v.findViewById(R.id.tvAttach);
        }

        void bind(MessageEntity m) {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
            boolean hasText = m.content != null && !m.content.isEmpty();
            tv.setVisibility(hasText ? View.VISIBLE : View.GONE);
            tv.setText(hasText ? m.content : "");
            List<AttachUtil.Att> atts = AttachUtil.parse(m.attachments);
            if (atts.isEmpty()) {
                att.setVisibility(View.GONE);
            } else {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < atts.size(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(atts.get(i).name);
                }
                att.setText(atts.size() + " attachment" + (atts.size() > 1 ? "s" : "") + ": " + sb);
                att.setVisibility(View.VISIBLE);
            }
            tv.setOnLongClickListener(v -> { listener.onUserLong(m); return true; });
            att.setOnLongClickListener(v -> { listener.onUserLong(m); return true; });
        }
    }

    class AiVH extends RecyclerView.ViewHolder {
        final TypingDotsView typing;
        final TextView tv, err;
        final View actions;

        AiVH(View v) {
            super(v);
            typing = v.findViewById(R.id.typing);
            tv = v.findViewById(R.id.tvAi);
            err = v.findViewById(R.id.tvErr);
            actions = v.findViewById(R.id.actions);
        }

        void renderText(MessageEntity m) {
            boolean has = m.content != null && !m.content.isEmpty();
            boolean streaming = m.id == streamingId;
            typing.setVisibility(streaming && !has ? View.VISIBLE : View.GONE);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
            if (has) {
                tv.setVisibility(View.VISIBLE);
                markwon.setMarkdown(tv, m.content);
            } else {
                tv.setVisibility(View.GONE);
            }
        }

        void bind(MessageEntity m) {
            boolean has = m.content != null && !m.content.isEmpty();
            boolean streaming = m.id == streamingId;
            renderText(m);
            if (m.error != null && !m.error.isEmpty()) {
                err.setVisibility(View.VISIBLE);
                err.setText("Error: " + m.error);
            } else {
                err.setVisibility(View.GONE);
            }
            actions.setVisibility(!streaming && has ? View.VISIBLE : View.GONE);
            ((ImageButton) itemView.findViewById(R.id.btnCopy)).setOnClickListener(v -> listener.onCopy(m));
            ((ImageButton) itemView.findViewById(R.id.btnRegen)).setOnClickListener(v -> listener.onRegen(m));
            ((ImageButton) itemView.findViewById(R.id.btnShare)).setOnClickListener(v -> listener.onShare(m));
        }
    }
}
