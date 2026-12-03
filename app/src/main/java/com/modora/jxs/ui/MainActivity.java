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
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.agent.AgentPrompt;
import com.modora.jxs.agent.Content;
import com.modora.jxs.agent.Results;
import com.modora.jxs.agent.ToolCall;
import com.modora.jxs.agent.ToolRunner;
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
import com.modora.jxs.util.ExtraDb;
import com.modora.jxs.util.MsgMeta;
import com.modora.jxs.util.PermissionHelper;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Ui;
import com.modora.jxs.util.Workspace;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
    private final List<MessageEntity> msgs = new ArrayList<>();      // everything, incl. tool messages
    private final List<MessageEntity> display = new ArrayList<>();   // what the list shows
    private final Map<Long, List<Results.Item>> resMap = new HashMap<>();
    private volatile long sessionId = 0;
    private volatile String sessionTitle = "New chat";
    private volatile File workspace;

    // streaming + agent loop state
    private ChatEngine.Handle handle;
    private boolean streaming, agentRunning, allowAll, flushScheduled, stick = true;
    private MessageEntity aiMsg;
    private final StringBuilder sb = new StringBuilder();
    private final StringBuilder reasoning = new StringBuilder();
    private long streamStartMs, lastReasonUi;
    private int runId, agentSteps;
    private String mode = "build";
    private ToolRunner.Env currentEnv;
    private ProviderEntity curProvider;
    private String curModel = "";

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

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!streaming) return;
            if (sb.length() == 0) {
                long s = (System.currentTimeMillis() - streamStartMs) / 1000;
                adapter.setStatus(reasoning.length() > 0 ? "Thinking... " + s + "s" : "Waiting for the model... " + s + "s", tail(reasoning));
            }
            ModoraApp.MAIN.postDelayed(this, 800);
        }
    };

    private static String tail(StringBuilder b) {
        return b.length() > 280 ? b.substring(b.length() - 280) : b.toString();
    }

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
        rv.setItemAnimator(null);
        adapter = new MessageAdapter(markwon, new MessageAdapter.Listener() {
            @Override public void onUserLong(MessageEntity m) { showUserActions(m); }
            @Override public void onCopy(MessageEntity m) { copy(m.content); }
            @Override public void onShare(MessageEntity m) { shareText(m.content); }
            @Override public void onRegen(MessageEntity m) { regenerateFromAi(m); }
            @Override public void openCode(String title, String lang, String code, String mode, String savePath) {
                openCodeSheet(title, lang, code, mode, savePath);
            }
            @Override public void openTool(Content.Seg seg, Results.Item result) { showTool(seg, result); }
            @Override public void copy(String text) { MainActivity.this.copy(text); }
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
        findViewById(R.id.btnPlus).setOnClickListener(v -> showPlusMenu());
        findViewById(R.id.btnSettings).setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, SettingsActivity.class));
        });
        findViewById(R.id.btnProfile).setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, ProfileActivity.class));
        });
        findViewById(R.id.btnToken).setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, TokenActivity.class));
        });
        findViewById(R.id.btnArtifacts).setOnClickListener(v -> {
            drawer.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, ArtifactsActivity.class));
        });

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
        refreshTitle();
    }

    // ------------------------------------------------------------------ helpers

    private void refreshModelPill() {
        String m = Prefs.selModel();
        tvModel.setText(m.isEmpty() ? "Select model" : m);
    }

    private void refreshTitle() {
        tvTitle.setText(sessionTitle + ("plan".equals(Prefs.mode()) ? "  (Plan mode)" : ""));
    }

    private void updateEmpty() {
        boolean empty = display.isEmpty();
        emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        rv.setVisibility(empty ? View.INVISIBLE : View.VISIBLE);
    }

    private void scrollToEnd() {
        rv.post(() -> { if (adapter.getItemCount() > 0) rv.scrollToPosition(adapter.getItemCount() - 1); });
    }

    /** Splits the stored messages into visible messages and the tool results that belong to each reply. */
    private void rebuildDisplay() {
        display.clear();
        resMap.clear();
        MessageEntity lastAi = null;
        long latestTasks = -1;
        for (MessageEntity m : msgs) {
            if ("tool".equals(m.role)) {
                if (lastAi != null) resMap.put(lastAi.id, Results.parse(m.content));
                continue;
            }
            display.add(m);
            if ("assistant".equals(m.role)) {
                lastAi = m;
                if (m.content != null && m.content.contains("update_tasks")) latestTasks = m.id;
            } else {
                lastAi = null;
            }
        }
        adapter.setData(display, resMap, latestTasks);
    }

    private void setMsgs(List<MessageEntity> list) {
        msgs.clear();
        msgs.addAll(list);
        rebuildDisplay();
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

    /** Projects share one workspace; every other chat gets its own folder. */
    private File workspaceFor(AppDb db, long sid) {
        SessionEntity s = db.sessions().get(sid);
        String slug = "chat-" + sid;
        if (s != null && s.projectId != 0) {
            for (ProjectEntity p : db.projects().all()) {
                if (p.id == s.projectId) { slug = "project-" + Workspace.slug(p.name); break; }
            }
        }
        File ws = Workspace.dir(slug);
        workspace = ws;
        return ws;
    }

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

    private void showPlusMenu() {
        final boolean plan = "plan".equals(Prefs.mode());
        ActionSheet.show(this, null,
                new String[]{"Photo", "File (APK, code, text)", "Saved prompts",
                        plan ? "Switch to Build mode (agent tools on)" : "Switch to Plan mode (no tools)"},
                new int[]{R.drawable.ic_image, R.drawable.ic_file, R.drawable.ic_bookmark, R.drawable.ic_terminal},
                i -> {
                    if (i == 0) picker.launch("image/*");
                    else if (i == 1) picker.launch("*/*");
                    else if (i == 2) showSavedPrompts();
                    else {
                        Prefs.setMode(plan ? "build" : "plan");
                        refreshTitle();
                        Ui.toast(this, plan ? "Build mode: the agent can use tools" : "Plan mode: planning only, no tools");
                    }
                });
    }

    // ------------------------------------------------------------------ send / stream / agent loop

    private void onSendClick() {
        if (agentRunning || streaming) { stopAll(); return; }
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
        runId++;
        agentSteps = 0;
        allowAll = false;
        agentRunning = true;
        mode = Prefs.mode();
        setSendMode(true);
        final int myRun = runId;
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
                if (myRun != runId) return;
                setMsgs(all);
                refreshTitle();
                refreshDrawer();
                beginAssistant(p, model);
            });
        });
    }

    private void beginAssistant(final ProviderEntity p, final String model) {
        curProvider = p;
        curModel = model;
        final int myRun = runId;
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            File ws = workspaceFor(db, sessionId);
            final String sys = AgentPrompt.build(mode, ws);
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
                if (myRun != runId) return;
                setMsgs(all);
                aiMsg = null;
                for (MessageEntity m : msgs) if (m.id == newId) aiMsg = m;
                if (aiMsg == null) { endAgent(); return; }
                streaming = true;
                agentRunning = true;
                sb.setLength(0);
                reasoning.setLength(0);
                streamStartMs = System.currentTimeMillis();
                adapter.setStreamingId(newId);
                setSendMode(true);
                ModoraApp.MAIN.postDelayed(tickRunnable, 600);
                List<ChatMsg> hist = buildHistory(aiMsg);
                handle = ChatEngine.stream(p, model, sys, hist, new ChatEngine.Callback() {
                    @Override public void onToken(String t) {
                        if (myRun != runId || !streaming) return;
                        sb.append(t);
                        if (!flushScheduled) {
                            flushScheduled = true;
                            ModoraApp.MAIN.postDelayed(flush, sb.length() > 6000 ? 140 : 70);
                        }
                    }
                    @Override public void onReasoning(String t) {
                        if (myRun != runId || !streaming) return;
                        reasoning.append(t);
                        long now = System.currentTimeMillis();
                        if (sb.length() == 0 && now - lastReasonUi > 350) {
                            lastReasonUi = now;
                            adapter.setStatus("Thinking... " + (now - streamStartMs) / 1000 + "s", tail(reasoning));
                        }
                    }
                    @Override public void onDone(int tin, int tout, String timing, long first) {
                        if (myRun != runId) return;
                        MessageEntity m = finishStream(tin, tout, null, timing, first);
                        afterAssistant(m, myRun);
                    }
                    @Override public void onError(String message) {
                        if (myRun != runId) return;
                        finishStream(0, 0, message, "", 0);
                        endAgent();
                    }
                });
            });
        });
    }

    private List<ChatMsg> buildHistory(MessageEntity exclude) {
        List<ChatMsg> out = new ArrayList<>();
        int totalTool = 0, seenTool = 0;
        for (MessageEntity m : msgs) if ("tool".equals(m.role)) totalTool++;
        for (MessageEntity m : msgs) {
            if (m == exclude) continue;
            String role = m.role;
            String content = m.content == null ? "" : m.content;
            List<AttachUtil.Att> atts = AttachUtil.parse(m.attachments);
            if ("tool".equals(role)) {
                seenTool++;
                role = "user";
                if (totalTool - seenTool >= 3) { // older tool output is shortened to save context
                    content = Results.trim(content, 500);
                    atts = new ArrayList<>();
                }
            }
            if (content.isEmpty() && atts.isEmpty()) continue;
            ChatMsg c = new ChatMsg(role, content);
            c.atts = atts;
            out.add(c);
        }
        return out;
    }

    /** Stops everything: the stream, the tool loop and any waiting dialog. */
    private void stopAll() {
        runId++;
        if (currentEnv != null) currentEnv.cancelled = true;
        if (streaming) {
            if (handle != null) handle.cancel();
            int est = 0;
            for (MessageEntity m : msgs) if (m.content != null) est += m.content.length();
            finishStream(est / 4, sb.length() / 4, null, "", 0);
        }
        endAgent();
    }

    private void endAgent() {
        agentRunning = false;
        currentEnv = null;
        adapter.setBusyId(-1);
        setSendMode(streaming);
    }

    private MessageEntity finishStream(int tin, int tout, String err, String timing, long first) {
        ModoraApp.MAIN.removeCallbacks(flush);
        ModoraApp.MAIN.removeCallbacks(tickRunnable);
        flushScheduled = false;
        final MessageEntity m = aiMsg;
        if (m == null || !streaming) return null;
        streaming = false;
        handle = null;
        aiMsg = null;
        final String full = sb.toString();
        if (full.isEmpty() && err == null) { // stopped before any text arrived
            msgs.remove(m);
            adapter.setStreamingId(-1);
            rebuildDisplay();
            updateEmpty();
            ModoraApp.IO.execute(() -> ModoraApp.db().messages().delete(m));
            return null;
        }
        m.content = full;
        m.tokensIn = tin;
        m.tokensOut = tout;
        m.error = err;
        if (timing != null && !timing.isEmpty()) m.attachments = MsgMeta.make(timing);
        adapter.setStreamingId(-1);
        rebuildDisplay();
        final long sid = sessionId;
        final ProviderEntity p = curProvider;
        final String model = curModel;
        final long ttft = first;
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            db.messages().update(m);
            db.sessions().touch(sid, System.currentTimeMillis());
            if (p != null && err == null) ExtraDb.get().addUsage(p.id, model, tin, tout, ttft);
        });
        refreshDrawer();
        return m;
    }

    private void afterAssistant(MessageEntity m, int myRun) {
        if (m == null || myRun != runId) { endAgent(); return; }
        if (!"build".equals(mode)) { endAgent(); return; }
        List<ToolCall> calls = new ArrayList<>();
        for (Content.Seg s : Content.parse(m.content)) if (s.type == Content.TOOL && s.closed && s.tool.name != null) calls.add(s.tool);
        if (calls.isEmpty()) { endAgent(); return; }
        if (agentSteps >= Prefs.maxSteps()) {
            Ui.toast(this, "Reached the agent step limit (" + Prefs.maxSteps() + "). Send a message to continue.");
            endAgent();
            return;
        }
        agentSteps++;
        runTools(m, calls, myRun);
    }

    private void runTools(final MessageEntity m, final List<ToolCall> calls, final int myRun) {
        adapter.setBusyId(m.id);
        final ToolRunner.Env env = new ToolRunner.Env();
        env.ctx = getApplicationContext();
        env.sessionId = sessionId;
        env.confirm = Prefs.autoApprove() || allowAll ? null : this::confirmBlocking;
        currentEnv = env;
        final long sid = sessionId;
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            env.ws = workspaceFor(db, sid);
            List<ToolRunner.Result> rs = new ArrayList<>();
            List<AttachUtil.Att> atts = new ArrayList<>();
            for (ToolCall c : calls) {
                if (env.cancelled) break;
                ToolRunner.Result r = ToolRunner.run(env, c);
                rs.add(r);
                atts.addAll(r.atts);
            }
            MessageEntity t = new MessageEntity();
            t.sessionId = sid;
            t.role = "tool";
            t.content = Results.format(rs);
            t.attachments = AttachUtil.toJson(atts);
            t.createdAt = System.currentTimeMillis();
            t.model = "";
            db.messages().insert(t);
            final List<MessageEntity> all = db.messages().bySession(sid);
            ModoraApp.MAIN.post(() -> {
                if (myRun != runId) return;
                adapter.setBusyId(-1);
                setMsgs(all);
                if (env.cancelled) endAgent(); else beginAssistant(curProvider, curModel);
            });
        });
    }

    /** Called from the tool thread: asks the user and waits. */
    private boolean confirmBlocking(final String title, final String detail) {
        final boolean[] res = {false};
        final CountDownLatch latch = new CountDownLatch(1);
        ModoraApp.MAIN.post(() -> new MaterialAlertDialogBuilder(MainActivity.this)
                .setTitle(title)
                .setMessage(detail)
                .setPositiveButton("Allow", (d, w) -> { res[0] = true; latch.countDown(); })
                .setNeutralButton("Allow all", (d, w) -> { allowAll = true; res[0] = true; latch.countDown(); })
                .setNegativeButton("Deny", (d, w) -> latch.countDown())
                .setOnCancelListener(d -> latch.countDown())
                .show());
        try { latch.await(180, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        return res[0];
    }

    // ------------------------------------------------------------------ code / tool viewers

    private void openCodeSheet(String title, String lang, String code, String mode, String savePath) {
        File save = null;
        if (savePath != null && workspace != null) {
            try { save = Workspace.resolve(workspace, savePath); } catch (Exception ignored) {}
        }
        CodeSheet.show(this, title, lang, code, mode, save);
    }

    private void showTool(Content.Seg seg, Results.Item r) {
        ToolCall c = seg.tool;
        String path = c.attr("path", "");
        if ("write_file".equals(c.name) && !path.isEmpty()) {
            openCodeSheet(path, Workspace.ext(path), c.body, "write", path);
            return;
        }
        StringBuilder sb2 = new StringBuilder("Arguments\n");
        for (Map.Entry<String, String> e : c.attrs.entrySet()) sb2.append("  ").append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        if (!c.body.isEmpty()) sb2.append("\nBody\n").append(c.body).append('\n');
        sb2.append("\nResult");
        if (r == null) sb2.append("\n(none yet)");
        else sb2.append(r.ok ? " (ok)\n" : " (error)\n").append(r.text);
        CodeSheet.show(this, c.name, "", sb2.toString(), "read", null);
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
        if (streaming || agentRunning) { Ui.toast(this, "Stop the current run first"); return; }
        withSelection((p, model) -> {
            runId++;
            agentSteps = 0;
            allowAll = false;
            agentRunning = true;
            mode = Prefs.mode();
            setSendMode(true);
            final int myRun = runId;
            ModoraApp.IO.execute(() -> {
                AppDb db = ModoraApp.db();
                db.messages().deleteAfter(sessionId, userMsg.id);
                final List<MessageEntity> all = db.messages().bySession(sessionId);
                ModoraApp.MAIN.post(() -> { if (myRun != runId) return; setMsgs(all); beginAssistant(p, model); });
            });
        });
    }

    private void startEditing(MessageEntity m) {
        if (streaming || agentRunning) { Ui.toast(this, "Stop the current run first"); return; }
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
        if (streaming || agentRunning) stopAll();
        sessionId = 0;
        sessionTitle = "New chat";
        workspace = null;
        refreshTitle();
        clearComposer();
        setMsgs(new ArrayList<>());
        drawerAdapter.setCurrent(0);
        drawer.closeDrawer(GravityCompat.START);
    }

    private void loadSession(final long id) {
        if (streaming || agentRunning) stopAll();
        ModoraApp.IO.execute(() -> {
            AppDb db = ModoraApp.db();
            final SessionEntity s = db.sessions().get(id);
            if (s == null) return;
            final List<MessageEntity> list = db.messages().bySession(id);
            workspaceFor(db, id);
            ModoraApp.MAIN.post(() -> {
                sessionId = id;
                sessionTitle = s.title;
                refreshTitle();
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
                        if (s.id == sessionId) { sessionTitle = t; refreshTitle(); }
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
                if ("tool".equals(m.role)) continue;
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
}
