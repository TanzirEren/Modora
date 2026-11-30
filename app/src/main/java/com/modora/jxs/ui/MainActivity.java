package com.modora.jxs.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.ai.AttachUtil;
import com.modora.jxs.ai.ChatEngine;
import com.modora.jxs.ai.ChatMsg;
import com.modora.jxs.data.AppDb;
import com.modora.jxs.data.MessageEntity;
import com.modora.jxs.data.ModelEntity;
import com.modora.jxs.data.ProjectEntity;
import com.modora.jxs.data.PromptEntity;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.data.SessionEntity;
import com.modora.jxs.util.ActionSheet;
import com.modora.jxs.util.Dialogs;
import com.modora.jxs.util.PermissionHelper;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

import io.noties.markwon.Markwon;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tables.TablePlugin;

public class MainActivity extends AppCompatActivity {

    private DrawerLayout drawer;
    private RecyclerView rv, rvDrawer, rvAttach;
    private MessageAdapter adapter;
    private DrawerAdapter drawerAdapter;
    private AttachAdapter attachAdapter;
    private EditText input, etSearch;
    private ImageButton btnSend;
    private TextView tvTitle, tvModel;
    private View emptyState, editBanner;
    private Markwon markwon;

    private final List<AttachUtil.Att> pending = new ArrayList<>();
    private final List<MessageEntity> msgs = new ArrayList<>();
    private volatile long sessionId = 0;
    private volatile String sessionTitle = "New chat";
    private ChatEngine.Handle handle;
    private boolean streaming;
    private MessageEntity aiMsg;
    private final StringBuilder sb = new StringBuilder();
    private boolean flushScheduled;
    private boolean stick = true;
    private long editingId = 0;
    private final Set<Long> expanded = new HashSet<>();
    private String query = "";

    private final ActivityResultLauncher<String> picker = registerForActivityResult(
            new ActivityResultContracts.GetContent(), uri -> { if (uri != null) addAttachment(uri); });

    private final Runnable flush = () -> {
        flushScheduled = false;
        if (aiMsg != null) {
            adapter.streamText(aiMsg, sb.toString());
            if (stick) scrollToEnd();
        }
    };

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        markwon = Markwon.builder(this)
                .usePlugin(StrikethroughPlugin.create())
                .usePlugin(TablePlugin.create(this))
                .build();

        drawer = findViewById(R.id.drawer);
        rv = findViewById(R.id.rvMessages);
        rvDrawer = findViewById(R.id.rvDrawer);
        rvAttach = findViewById(R.id.rvAttach);
        input = findViewById(R.id.etInput);
        etSearch = findViewById(R.id.etSearch);
        btnSend = findViewById(R.id.btnSend);
        tvTitle = findViewById(R.id.tvTitle);
        tvModel = findViewById(R.id.tvModel);
        emptyState = findViewById(R.id.emptyState);
        editBanner = findViewById(R.id.editBanner);

        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new MessageAdapter(markwon, new MessageAdapter.Listener() {
            @Override public void onUserLong(MessageEntity m) { showUserActions(m); }
            @Override public void onCopy(MessageEntity m) { copy(m.content); }
            @Override public void onShare(MessageEntity m) { shareText(m.content); }
            @Override public void onRegen(MessageEntity m) { regenerateFromAi(m); }
        });
        rv.setAdapter(adapter);
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView r, int dx, int dy) {
                if (dy < 0) stick = false; else if (!r.canScrollVertically(1)) stick = true;
            }
        });

        attachAdapter = new AttachAdapter();
        rvAttach.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvAttach.setAdapter(attachAdapter);

        rvDrawer.setLayoutManager(new LinearLayoutManager(this));
        drawerAdapter = new DrawerAdapter(new DrawerAdapter.Listener() {
            @Override public void onChat(SessionEntity s) { loadSession(s.id); }
            @Override public void onChatMore(SessionEntity s, View anchor) { chatMenu(s, anchor); }
            @Override public void onProjectToggle(ProjectEntity p) {
                if (!expanded.remove(p.id)) expanded.add(p.id);
                refreshDrawer();
            }
            @Override public void onProjectMore(ProjectEntity p, View anchor) { projectMenu(p, anchor); }
            @Override public void onAddProject() { addProject(); }
        });
        rvDrawer.setAdapter(drawerAdapter);

        findViewById(R.id.btnMenu).setOnClickListener(v -> drawer.openDrawer(GravityCompat.START));
        findViewById(R.id.btnNew).setOnClickListener(v -> newChat());
        findViewById(R.id.btnCloseEdit).setOnClickListener(v -> { clearEditing(); input.setText(""); clearAttachments(); });
        findViewById(R.id.modelPill).setOnClickListener(v -> ModelPicker.show(this, (p, m) -> {
            Prefs.setSelection(p.id, m.modelId);
            refreshModelPill();
        }));
        btnSend.setOnClickListener(v -> onSendClick());
        findViewById(R.id.btnPlus).setOnClickListener(v -> ActionSheet.show(this, null,
                new String[]{"Photo", "File (APK, code, text)", "Saved prompts"},
                new int[]{R.drawable.ic_image, R.drawable.ic_file, R.drawable.ic_bookmark},
                i -> {
                    if (i == 0) picker.launch("image/*");
                    else if (i == 1) picker.launch("*/*");
                    else showSavedPrompts();
                }));
        findViewById(R.id.btnSettings).setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, SettingsActivity.class));
        });
        findViewById(R.id.btnProfile).setOnClickListener(v ->
                Ui.toast(this, "Profile and personalization arrive in step 6"));
        findViewById(R.id.btnToken).setOnClickListener(v -> showTokens());

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            @Override public void afterTextChanged(Editable s) { query = s.toString(); refreshDrawer(); }
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawer.isDrawerOpen(GravityCompat.START)) {
                    drawer.closeDrawer(GravityCompat.START);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        refreshModelPill();
        refreshDrawer();
        updateEmpty();
        PermissionHelper.ensure(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        adapter.setTextSp(Prefs.textSp());
        refreshModelPill();
    }

    // ------------------------------------------------------------------ helpers

    private void refreshModelPill() {
        String m = Prefs.selModel();
        tvModel.setText(m.isEmpty() ? "Select model" : m);
    }

    private void updateEmpty() {
        boolean empty = msgs.isEmpty();
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        rv.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);
    }

    private void scrollToEnd() {
        rv.post(() -> { if (adapter.getItemCount() > 0) rv.scrollToPosition(adapter.getItemCount() - 1); });
    }

    private void setMsgs(List<MessageEntity> list) {
        msgs.clear();
        msgs.addAll(list);
        adapter.setItems(msgs);
        updateEmpty();
        stick = true;
        scrollToEnd();
    }

    private void setSendMode(boolean stop) {
        btnSend.setImageResource(stop ? R.drawable.ic_stop : R.drawable.ic_send);
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Modora", text == null ? "" : text));
        Ui.toast(this, "Copied");
    }

    private void shareText(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private String makeTitle(String text, List<AttachUtil.Att> atts) {
        String t = text.replace('\n', ' ').trim();
        if (t.isEmpty() && !atts.isEmpty()) t = atts.get(0).name;
        if (t.length() > 40) t = t.substring(0, 40) + "...";
        return t.isEmpty() ? "New chat" : t;
    }

    /** Resolves the selected provider+model (or the first enabled one) off the main thread. */
    private void withSelection(BiConsumer<ProviderEntity, String> ok) {
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            long pid = Prefs.selProvider();
            String mid = Prefs.selModel();
            ProviderEntity p = pid > 0 ? db.providers().get(pid) : null;
            boolean valid = p != null && p.enabled == 1 && !mid.isEmpty();
            if (!valid) {
                List<ModelEntity> ms = db.models().enabledModels();
                if (!ms.isEmpty()) {
                    p = db.providers().get(ms.get(0).providerId);
                    mid = ms.get(0).modelId;
                    if (p != null) { Prefs.setSelection(p.id, mid); valid = true; }
                }
            }
            final ProviderEntity fp = valid ? p : null;
            final String fm = mid;
            ModoraApp.MAIN.post(() -> {
                if (fp == null) {
                    Ui.toast(this, "Add a provider and enable a model first");
                    startActivity(new Intent(this, ProvidersActivity.class));
                } else {
                    refreshModelPill();
                    ok.accept(fp, fm);
                }
            });
        });
    }

    // ------------------------------------------------------------------ send / stream

    private void onSendClick() {
        if (streaming) { stopStream(); return; }
        final String text = input.getText().toString().trim();
        if (text.isEmpty() && pending.isEmpty()) return;
        withSelection((p, model) -> doSend(text, p, model));
    }

    private void doSend(final String text, final ProviderEntity p, final String model) {
        final List<AttachUtil.Att> atts = new ArrayList<>(pending);
        final long editId = editingId;
        input.setText("");
        clearAttachments();
        clearEditing();
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            long now = System.currentTimeMillis();
            if (sessionId == 0) {
                SessionEntity s = new SessionEntity();
                s.title = makeTitle(text, atts);
                s.createdAt = now;
                s.updatedAt = now;
                sessionId = db.sessions().insert(s);
                sessionTitle = s.title;
            }
            if (editId != 0) db.messages().deleteFrom(sessionId, editId);
            MessageEntity u = new MessageEntity();
            u.sessionId = sessionId;
            u.role = "user";
            u.content = text;
            u.createdAt = now;
            u.model = "";
            u.attachments = AttachUtil.toJson(atts);
            db.messages().insert(u);
            db.sessions().touch(sessionId, now);
            final List<MessageEntity> all = db.messages().bySession(sessionId);
            ModoraApp.MAIN.post(() -> {
                setMsgs(all);
                tvTitle.setText(sessionTitle);
                refreshDrawer();
                beginAssistant(p, model);
            });
        });
    }

    private void beginAssistant(final ProviderEntity p, final String model) {
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            MessageEntity a = new MessageEntity();
            a.sessionId = sessionId;
            a.role = "assistant";
            a.content = "";
            a.createdAt = System.currentTimeMillis();
            a.model = model;
            a.id = db.messages().insert(a);
            final long newId = a.id;
            final List<MessageEntity> all = db.messages().bySession(sessionId);
            ModoraApp.MAIN.post(() -> {
                setMsgs(all);
                aiMsg = null;
                for (MessageEntity m : msgs) if (m.id == newId) aiMsg = m;
                if (aiMsg == null) return;
                streaming = true;
                sb.setLength(0);
                adapter.setStreamingId(newId);
                setSendMode(true);
                List<ChatMsg> hist = buildHistory(aiMsg);
                handle = ChatEngine.stream(p, model, Prefs.systemPrompt(), hist, new ChatEngine.Callback() {
                    @Override public void onToken(String t) {
                        if (!streaming) return;
                        sb.append(t);
                        if (!flushScheduled) {
                            flushScheduled = true;
                            ModoraApp.MAIN.postDelayed(flush, 60);
                        }
                    }
                    @Override public void onDone(int tin, int tout) { finishStream(tin, tout, null); }
                    @Override public void onError(String message) { finishStream(0, 0, message); }
                });
            });
        });
    }

    private List<ChatMsg> buildHistory(MessageEntity exclude) {
        List<ChatMsg> out = new ArrayList<>();
        for (MessageEntity m : msgs) {
            if (m == exclude) continue;
            boolean noText = m.content == null || m.content.isEmpty();
            boolean noAtt = m.attachments == null || m.attachments.isEmpty();
            if (noText && noAtt) continue;
            ChatMsg c = new ChatMsg(m.role, m.content == null ? "" : m.content);
            c.atts = AttachUtil.parse(m.attachments);
            out.add(c);
        }
        return out;
    }

    private void stopStream() {
        if (handle != null) handle.cancel();
        int est = 0;
        for (MessageEntity m : msgs) if (m.content != null) est += m.content.length();
        finishStream(est / 4, sb.length() / 4, null);
    }

    private void finishStream(int tin, int tout, String err) {
        ModoraApp.MAIN.removeCallbacks(flush);
        flushScheduled = false;
        final MessageEntity m = aiMsg;
        if (m == null || !streaming) return;
        streaming = false;
        handle = null;
        aiMsg = null;
        setSendMode(false);
        final String full = sb.toString();
        if (full.isEmpty() && err == null) { // stopped before any text arrived
            msgs.remove(m);
            adapter.setStreamingId(-1);
            adapter.setItems(msgs);
            updateEmpty();
            ModoraApp.IO.execute(() -> ModoraApp.db().messages().delete(m));
            return;
        }
        m.content = full;
        m.tokensIn = tin;
        m.tokensOut = tout;
        m.error = err;
        adapter.setStreamingId(-1);
        adapter.refresh(m);
        final long sid = sessionId;
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            db.messages().update(m);
            db.sessions().touch(sid, System.currentTimeMillis());
        });
        refreshDrawer();
    }

    // ------------------------------------------------------------------ message actions

    private void showUserActions(final MessageEntity m) {
        ActionSheet.show(this, null,
                new String[]{"Copy", "Regenerate", "Edit & resend", "Share", "Select text", "Save as prompt"},
                new int[]{R.drawable.ic_copy, R.drawable.ic_refresh, R.drawable.ic_edit,
                        R.drawable.ic_share, R.drawable.ic_text, R.drawable.ic_bookmark},
                i -> {
                    switch (i) {
                        case 0: copy(m.content); break;
                        case 1: regenerateFromUser(m); break;
                        case 2: startEditing(m); break;
                        case 3: shareText(m.content); break;
                        case 4: showSelectText(m.content); break;
                        case 5: savePrompt(m.content); break;
                    }
                });
    }

    private void regenerateFromAi(MessageEntity ai) {
        int idx = msgs.indexOf(ai);
        for (int i = idx - 1; i >= 0; i--) {
            if ("user".equals(msgs.get(i).role)) { regenerateFromUser(msgs.get(i)); return; }
        }
    }

    private void regenerateFromUser(final MessageEntity userMsg) {
        if (streaming) { Ui.toast(this, "Stop the current reply first"); return; }
        withSelection((p, model) -> ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            db.messages().deleteAfter(sessionId, userMsg.id);
            final List<MessageEntity> all = db.messages().bySession(sessionId);
            ModoraApp.MAIN.post(() -> { setMsgs(all); beginAssistant(p, model); });
        }));
    }

    private void startEditing(MessageEntity m) {
        if (streaming) { Ui.toast(this, "Stop the current reply first"); return; }
        editingId = m.id;
        input.setText(m.content == null ? "" : m.content);
        input.setSelection(input.getText().length());
        editBanner.setVisibility(View.VISIBLE);
        pending.clear();
        pending.addAll(AttachUtil.parse(m.attachments));
        attachAdapter.notifyDataSetChanged();
        rvAttach.setVisibility(pending.isEmpty() ? View.GONE : View.VISIBLE);
        input.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private void clearEditing() {
        editingId = 0;
        editBanner.setVisibility(View.GONE);
    }

    private void showSelectText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextIsSelectable(true);
        tv.setTextSize(15);
        tv.setTextColor(getResources().getColor(R.color.obsidian));
        int pad = Ui.dp(this, 22);
        tv.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 4));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new MaterialAlertDialogBuilder(this).setTitle("Select text").setView(sv)
                .setPositiveButton("Close", null).show();
    }

    private void savePrompt(final String text) {
        ModoraApp.IO.execute(() -> {
            PromptEntity p = new PromptEntity();
            String t = text == null ? "" : text.replace('\n', ' ').trim();
            p.title = t.length() > 48 ? t.substring(0, 48) + "..." : t;
            p.text = text;
            p.createdAt = System.currentTimeMillis();
            ModoraApp.db().prompts().insert(p);
            ModoraApp.MAIN.post(() -> Ui.toast(this, "Saved as prompt"));
        });
    }

    private void showSavedPrompts() {
        ModoraApp.IO.execute(() -> {
            final List<PromptEntity> list = ModoraApp.db().prompts().all();
            ModoraApp.MAIN.post(() -> {
                if (list.isEmpty()) {
                    Ui.toast(this, "No saved prompts yet. Long-press one of your messages, then Save as prompt.");
                    return;
                }
                String[] labels = new String[list.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = list.get(i).title;
                ActionSheet.show(this, "Saved prompts", labels, null, i -> {
                    input.append(list.get(i).text);
                    input.requestFocus();
                });
            });
        });
    }

    // ------------------------------------------------------------------ attachments

    private void addAttachment(final Uri uri) {
        ModoraApp.IO.execute(() -> {
            try {
                final AttachUtil.Att a = AttachUtil.importUri(this, uri);
                ModoraApp.MAIN.post(() -> {
                    pending.add(a);
                    attachAdapter.notifyDataSetChanged();
                    rvAttach.setVisibility(View.VISIBLE);
                });
            } catch (Exception e) {
                ModoraApp.MAIN.post(() -> Ui.toast(this, "Could not attach: " + e.getMessage()));
            }
        });
    }

    private void clearAttachments() {
        pending.clear();
        attachAdapter.notifyDataSetChanged();
        rvAttach.setVisibility(View.GONE);
    }

    private class AttachAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_attach, parent, false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            AttachUtil.Att a = pending.get(pos);
            ((TextView) h.itemView.findViewById(R.id.tvName)).setText(a.name);
            ((ImageView) h.itemView.findViewById(R.id.ivKind))
                    .setImageResource(AttachUtil.isImage(a) ? R.drawable.ic_image : R.drawable.ic_file);
            h.itemView.findViewById(R.id.btnRemove).setOnClickListener(v -> {
                int p = h.getBindingAdapterPosition();
                if (p >= 0 && p < pending.size()) {
                    pending.remove(p);
                    notifyDataSetChanged();
                    if (pending.isEmpty()) rvAttach.setVisibility(View.GONE);
                }
            });
        }

        @Override public int getItemCount() { return pending.size(); }
    }

    // ------------------------------------------------------------------ sessions / drawer

    private void clearComposer() {
        input.setText("");
        clearAttachments();
        clearEditing();
    }

    private void newChat() {
        if (streaming) stopStream();
        sessionId = 0;
        sessionTitle = "New chat";
        tvTitle.setText(sessionTitle);
        clearComposer();
        setMsgs(new ArrayList<>());
        drawerAdapter.setCurrent(0);
        drawer.closeDrawer(GravityCompat.START);
    }

    private void loadSession(final long id) {
        if (streaming) stopStream();
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final SessionEntity s = db.sessions().get(id);
            if (s == null) return;
            final List<MessageEntity> list = db.messages().bySession(id);
            ModoraApp.MAIN.post(() -> {
                sessionId = id;
                sessionTitle = s.title;
                tvTitle.setText(s.title);
                clearComposer();
                setMsgs(list);
                drawerAdapter.setCurrent(id);
                drawer.closeDrawer(GravityCompat.START);
            });
        });
    }

    private void refreshDrawer() {
        if (Looper.myLooper() != Looper.getMainLooper()) { ModoraApp.MAIN.post(this::refreshDrawer); return; }
        final String q = query.trim();
        final Set<Long> ex = new HashSet<>(expanded);
        final long cur = sessionId;
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            List<ProjectEntity> projects = db.projects().all();
            List<SessionEntity> sessions = q.isEmpty() ? db.sessions().all() : db.sessions().search(q);
            final List<DrawerAdapter.Row> rows = new ArrayList<>();
            if (q.isEmpty()) {
                rows.add(DrawerAdapter.header("Projects", true));
                Set<Long> ids = new HashSet<>();
                for (ProjectEntity p : projects) {
                    ids.add(p.id);
                    boolean open = ex.contains(p.id);
                    rows.add(DrawerAdapter.project(p, open));
                    if (open) for (SessionEntity s : sessions) if (s.projectId == p.id) rows.add(DrawerAdapter.chat(s, true));
                }
                rows.add(DrawerAdapter.header("Chats", false));
                for (SessionEntity s : sessions) {
                    if (s.projectId == 0 || !ids.contains(s.projectId)) rows.add(DrawerAdapter.chat(s, false));
                }
            } else {
                rows.add(DrawerAdapter.header("Results", false));
                for (SessionEntity s : sessions) rows.add(DrawerAdapter.chat(s, false));
            }
            ModoraApp.MAIN.post(() -> drawerAdapter.setRows(rows, cur));
        });
    }

    private void chatMenu(final SessionEntity s, View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, s.pinned == 1 ? "Unpin" : "Pin");
        pm.getMenu().add(0, 2, 1, "Rename");
        pm.getMenu().add(0, 3, 2, "Export (.md)");
        pm.getMenu().add(0, 4, 3, "Move to project");
        pm.getMenu().add(0, 5, 4, "Delete");
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    s.pinned = s.pinned == 1 ? 0 : 1;
                    ModoraApp.IO.execute(() -> { ModoraApp.db().sessions().update(s); refreshDrawer(); });
                    break;
                case 2:
                    Dialogs.input(this, "Rename chat", "Title", s.title, false, text -> {
                        final String t = text.trim();
                        if (t.isEmpty()) return;
                        s.title = t;
                        if (s.id == sessionId) { sessionTitle = t; tvTitle.setText(t); }
                        ModoraApp.IO.execute(() -> { ModoraApp.db().sessions().update(s); refreshDrawer(); });
                    });
                    break;
                case 3: exportSession(s); break;
                case 4: moveToProject(s); break;
                case 5:
                    Dialogs.confirm(this, "Delete chat", "Delete \"" + s.title + "\" permanently?", "Delete", () ->
                            ModoraApp.IO.execute(() -> {
                                AppDb db = ModoraApp.db();
                                db.messages().deleteBySession(s.id);
                                db.sessions().delete(s);
                                ModoraApp.MAIN.post(() -> { if (s.id == sessionId) newChat(); refreshDrawer(); });
                            }));
                    break;
            }
            return true;
        });
        pm.show();
    }

    private void moveToProject(final SessionEntity s) {
        ModoraApp.IO.execute(() -> {
            final List<ProjectEntity> projects = ModoraApp.db().projects().all();
            ModoraApp.MAIN.post(() -> {
                String[] labels = new String[projects.size() + 1];
                labels[0] = "No project";
                for (int i = 0; i < projects.size(); i++) labels[i + 1] = projects.get(i).name;
                ActionSheet.show(this, "Move to project", labels, null, i -> {
                    final long pid = i == 0 ? 0 : projects.get(i - 1).id;
                    if (pid != 0) expanded.add(pid);
                    ModoraApp.IO.execute(() -> { ModoraApp.db().sessions().move(s.id, pid); refreshDrawer(); });
                });
            });
        });
    }

    private void projectMenu(final ProjectEntity p, View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 1, 0, "Rename");
        pm.getMenu().add(0, 2, 1, "Delete");
        pm.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                Dialogs.input(this, "Rename project", "Name", p.name, false, text -> {
                    final String t = text.trim();
                    if (t.isEmpty()) return;
                    p.name = t;
                    ModoraApp.IO.execute(() -> { ModoraApp.db().projects().update(p); refreshDrawer(); });
                });
            } else {
                Dialogs.confirm(this, "Delete project", "Chats inside will be kept and moved out of the project.", "Delete", () ->
                        ModoraApp.IO.execute(() -> {
                            AppDb db = ModoraApp.db();
                            db.sessions().clearProject(p.id);
                            db.projects().delete(p);
                            refreshDrawer();
                        }));
            }
            return true;
        });
        pm.show();
    }

    private void addProject() {
        Dialogs.input(this, "New project", "Project name", "", false, text -> {
            final String t = text.trim();
            if (t.isEmpty()) return;
            ModoraApp.IO.execute(() -> {
                ProjectEntity p = new ProjectEntity();
                p.name = t;
                p.createdAt = System.currentTimeMillis();
                long id = ModoraApp.db().projects().insert(p);
                ModoraApp.MAIN.post(() -> { expanded.add(id); refreshDrawer(); });
            });
        });
    }

    private void exportSession(final SessionEntity s) {
        ModoraApp.IO.execute(() -> {
            List<MessageEntity> list = ModoraApp.db().messages().bySession(s.id);
            StringBuilder md = new StringBuilder("# ").append(s.title).append("\n\n");
            for (MessageEntity m : list) {
                md.append("user".equals(m.role) ? "**You**" : "**Modora**").append("\n\n")
                        .append(m.content == null ? "" : m.content).append("\n\n---\n\n");
            }
            String safe = s.title.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
            if (safe.isEmpty()) safe = "chat";
            String path = null;
            try {
                File dir = new File(Environment.getExternalStoragePublicDirectory(
                        Environment.DIRECTORY_DOWNLOADS), "Modora");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File f = new File(dir, safe + ".md");
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(md.toString().getBytes(StandardCharsets.UTF_8));
                }
                path = f.getAbsolutePath();
            } catch (Exception ignored) {}
            final String fp = path;
            final String text = md.toString();
            ModoraApp.MAIN.post(() -> {
                if (fp != null) Ui.toast(this, "Saved: " + fp); else shareText(text);
            });
        });
    }

    private void showTokens() {
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final long ti = db.messages().totalIn(), to = db.messages().totalOut();
            final long si = sessionId == 0 ? 0 : db.messages().sessionIn(sessionId);
            final long so = sessionId == 0 ? 0 : db.messages().sessionOut(sessionId);
            ModoraApp.MAIN.post(() -> new MaterialAlertDialogBuilder(this)
                    .setTitle("Token usage")
                    .setMessage(String.format(Locale.US,
                            "This chat\n   in: %,d   out: %,d\n\nAll chats\n   in: %,d   out: %,d\n\n"
                                    + "Remaining balance depends on your provider; most APIs do not report it.",
                            si, so, ti, to))
                    .setPositiveButton("OK", null)
                    .show());
        });
    }
}
