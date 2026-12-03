package com.modora.jxs.ui;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.text.Spanned;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.modora.jxs.ModoraApp;
import com.modora.jxs.R;
import com.modora.jxs.agent.Content;
import com.modora.jxs.agent.Results;
import com.modora.jxs.util.Highlighter;
import com.modora.jxs.util.Ui;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.noties.markwon.Markwon;

/**
 * Turns an assistant message into views: markdown text, file-path chips (code opens on tap),
 * code cards, tool-call chips and live task checklists. Updates in place while streaming.
 */
public final class BlockRenderer {
    private BlockRenderer() {}

    public interface Host {
        void openCode(String title, String lang, String code, String mode, String savePath);
        void openTool(Content.Seg seg, Results.Item result);
        void copy(String text);
    }

    private static final ExecutorService RENDER = Executors.newSingleThreadExecutor();
    private static final int PREVIEW_LINES = 14;

    private static final class Block {
        int kind; // 0 text, 1 path chip, 2 code card, 3 tasks, 4 tool chip
        TextView tv, title, sub;
        ImageView left, right;
        View more, copy;
        LinearLayout rows;
        String last = "";
        boolean busy;
        String pending;
        int gen;
        Content.Seg seg;
        Results.Item result;
        View root;

        View itemView() { return root; }
    }

    public static void bind(Context cx, Markwon md, LinearLayout box, String content, List<Results.Item> results,
                            boolean streaming, boolean running, boolean latestTasks, int textSp, Host host) {
        List<Content.Seg> segs = Content.parse(content);
        int toolIdx = 0;
        for (int i = 0; i < segs.size(); i++) {
            Content.Seg s = segs.get(i);
            Results.Item r = null;
            if (s.type == Content.TOOL) {
                if (results != null && toolIdx < results.size()) r = results.get(toolIdx);
                toolIdx++;
            }
            int kind = kindOf(s, latestTasks);
            Block b = null;
            if (i < box.getChildCount()) {
                Object t = box.getChildAt(i).getTag();
                if (t instanceof Block && ((Block) t).kind == kind) {
                    b = (Block) t;
                } else {
                    while (box.getChildCount() > i) box.removeViewAt(box.getChildCount() - 1);
                }
            }
            if (b == null) {
                View v = create(cx, box, kind);
                box.addView(v);
                b = (Block) v.getTag();
            }
            update(cx, md, b, s, r, streaming, running, textSp, host);
        }
        while (box.getChildCount() > segs.size()) box.removeViewAt(box.getChildCount() - 1);
    }

    private static int kindOf(Content.Seg s, boolean latestTasks) {
        if (s.type == Content.TEXT) return 0;
        if (s.type == Content.CODE) return s.path.isEmpty() ? 2 : 1;
        return "update_tasks".equals(s.tool.name) && latestTasks ? 3 : 4;
    }

    // ------------------------------------------------------------------ create

    private static View create(Context cx, ViewGroup parent, int kind) {
        Block b = new Block();
        b.kind = kind;
        View v;
        LayoutInflater inf = LayoutInflater.from(cx);
        switch (kind) {
            case 0: {
                TextView tv = new TextView(cx);
                tv.setTextColor(Ui.color(cx, R.color.obsidian));
                tv.setLineSpacing(0, 1.18f);
                tv.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                tv.setPadding(0, Ui.dp(cx, 2), 0, Ui.dp(cx, 2));
                b.tv = tv;
                v = tv;
                break;
            }
            case 1:
            case 4: {
                v = inf.inflate(R.layout.view_path_chip, parent, false);
                b.title = v.findViewById(R.id.tvTitle);
                b.sub = v.findViewById(R.id.tvSub);
                b.left = v.findViewById(R.id.ivLeft);
                b.right = v.findViewById(R.id.ivRight);
                break;
            }
            case 2: {
                v = inf.inflate(R.layout.view_code_block, parent, false);
                b.title = v.findViewById(R.id.tvLang);
                b.tv = v.findViewById(R.id.tvCode);
                b.more = v.findViewById(R.id.tvMore);
                b.copy = v.findViewById(R.id.btnCopy);
                break;
            }
            default: {
                LinearLayout box = new LinearLayout(cx);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackgroundResource(R.drawable.bg_field);
                int p = Ui.dp(cx, 14);
                box.setPadding(p, Ui.dp(cx, 10), p, Ui.dp(cx, 10));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(cx, 6);
                lp.bottomMargin = Ui.dp(cx, 6);
                box.setLayoutParams(lp);
                b.rows = box;
                v = box;
            }
        }
        b.root = v;
        v.setTag(b);
        return v;
    }

    // ------------------------------------------------------------------ update

    private static void update(final Context cx, final Markwon md, final Block b, Content.Seg s, Results.Item r,
                               boolean streaming, boolean running, int textSp, final Host host) {
        b.seg = s;
        b.result = r;
        switch (b.kind) {
            case 0:
                b.tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
                renderText(md, b, s.text, streaming);
                break;
            case 1: {
                int lines = s.code.isEmpty() ? 0 : s.code.split("\n", -1).length;
                b.title.setText(s.path);
                b.sub.setText((s.lang.isEmpty() ? "text" : s.lang) + "  |  " + lines + " lines" + (s.closed ? "" : "  |  writing..."));
                b.left.setImageResource(modeIcon(s.mode));
                b.right.setImageResource(R.drawable.ic_eye);
                b.right.clearColorFilter();
                b.itemView().setOnClickListener(x -> host.openCode(b.seg.path, b.seg.lang, b.seg.code, b.seg.mode, b.seg.path));
                break;
            }
            case 2: {
                String key = s.lang + "|" + s.code.length() + "|" + s.code.hashCode() + "|" + s.closed;
                if (!key.equals(b.last)) {
                    b.last = key;
                    String[] lines = s.code.split("\n", -1);
                    StringBuilder prev = new StringBuilder();
                    for (int i = 0; i < Math.min(lines.length, PREVIEW_LINES); i++) prev.append(lines[i]).append(i < PREVIEW_LINES - 1 && i < lines.length - 1 ? "\n" : "");
                    b.tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, Math.max(11, textSp - 2));
                    b.tv.setText(Highlighter.apply(prev.toString(), s.lang));
                    b.title.setText((s.lang.isEmpty() ? "code" : s.lang) + (s.closed ? "" : "  |  writing..."));
                    if (lines.length > PREVIEW_LINES) {
                        ((TextView) b.more).setText("Show all " + lines.length + " lines");
                        b.more.setVisibility(View.VISIBLE);
                    } else {
                        b.more.setVisibility(View.GONE);
                    }
                }
                b.more.setOnClickListener(x -> host.openCode(b.seg.lang.isEmpty() ? "code" : b.seg.lang, b.seg.lang, b.seg.code, "code", null));
                b.copy.setOnClickListener(x -> host.copy(b.seg.code));
                break;
            }
            case 3:
                renderTasks(cx, b, s.tool.body);
                break;
            default:
                renderTool(cx, b, s, r, running, host);
        }
    }

    private static void renderText(Markwon md, Block b, String text, boolean streaming) {
        if (text.equals(b.last)) return;
        if (!streaming || text.length() < 700) {
            b.gen++;
            b.last = text;
            b.pending = null;
            md.setMarkdown(b.tv, text);
            return;
        }
        if (b.busy) { b.pending = text; return; }
        startAsync(md, b, text);
    }

    private static void startAsync(final Markwon md, final Block b, final String text) {
        b.busy = true;
        final int g = b.gen;
        RENDER.execute(() -> {
            Spanned sp = null;
            try { sp = md.toMarkdown(text); } catch (Exception ignored) {}
            final Spanned fsp = sp;
            ModoraApp.MAIN.post(() -> {
                b.busy = false;
                if (g == b.gen && fsp != null) {
                    md.setParsedMarkdown(b.tv, fsp);
                    b.last = text;
                }
                String p = b.pending;
                b.pending = null;
                if (p != null && !p.equals(b.last)) startAsync(md, b, p);
            });
        });
    }

    private static void renderTasks(Context cx, Block b, String body) {
        if (body.equals(b.last)) return;
        b.last = body;
        b.rows.removeAllViews();
        TextView head = new TextView(cx);
        head.setText("Tasks");
        head.setTextSize(12);
        head.setTextColor(Ui.color(cx, R.color.ink_soft));
        head.setPadding(0, 0, 0, Ui.dp(cx, 6));
        b.rows.addView(head);
        int done = 0, total = 0;
        for (String line : body.split("\n")) {
            String l = line.trim();
            if (l.length() < 3 || l.charAt(0) != '[') continue;
            char st = l.charAt(1);
            String text = l.substring(l.indexOf(']') + 1).trim();
            if (text.isEmpty()) continue;
            total++;
            LinearLayout row = new LinearLayout(cx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(cx, 3), 0, Ui.dp(cx, 3));
            ImageView iv = new ImageView(cx);
            iv.setImageResource(st == 'x' || st == 'X' ? R.drawable.ic_check : st == '~' ? R.drawable.ic_refresh : R.drawable.ic_circle);
            row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(cx, 16), Ui.dp(cx, 16)));
            TextView t = new TextView(cx);
            t.setText(text);
            t.setTextSize(13);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(Ui.dp(cx, 10));
            if (st == 'x' || st == 'X') {
                done++;
                t.setTextColor(Ui.color(cx, R.color.ink_soft));
                t.setPaintFlags(t.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            } else {
                t.setTextColor(Ui.color(cx, R.color.obsidian));
            }
            row.addView(t, tp);
            b.rows.addView(row);
        }
        head.setText("Tasks  " + done + "/" + total);
    }

    private static void renderTool(Context cx, Block b, Content.Seg s, Results.Item r, boolean running, final Host host) {
        String name = s.tool.name;
        String arg = s.tool.mainArg();
        b.title.setText(name + (arg.isEmpty() ? "" : "  " + arg));
        b.left.setImageResource(toolIcon(name));
        String status;
        boolean failed = false;
        if (r != null) {
            failed = !r.ok;
            String first = r.text.trim();
            int nl = first.indexOf('\n');
            if (nl > 0) first = first.substring(0, nl);
            if (first.length() > 90) first = first.substring(0, 90) + "...";
            status = (r.ok ? "Done" : "Failed") + "  |  " + first;
            b.right.setImageResource(r.ok ? R.drawable.ic_check : R.drawable.ic_alert);
        } else if (!s.closed) {
            status = "Writing...";
            b.right.setImageResource(R.drawable.ic_refresh);
        } else {
            status = running ? "Running..." : "Waiting...";
            b.right.setImageResource(running ? R.drawable.ic_refresh : R.drawable.ic_circle);
        }
        if ("write_file".equals(name) && r == null) {
            int lines = s.tool.body.isEmpty() ? 0 : s.tool.body.split("\n", -1).length;
            status += "  |  " + lines + " lines";
        }
        b.sub.setText(status);
        b.sub.setTextColor(Ui.color(cx, failed ? R.color.danger : R.color.ink_soft));
        if (failed) b.right.setColorFilter(Ui.color(cx, R.color.danger), PorterDuff.Mode.SRC_IN);
        else b.right.clearColorFilter();
        b.itemView().setOnClickListener(x -> host.openTool(b.seg, b.result));
    }

    private static int modeIcon(String mode) {
        if ("edit".equals(mode)) return R.drawable.ic_edit;
        if ("read".equals(mode)) return R.drawable.ic_eye;
        if ("write".equals(mode) || "create".equals(mode) || "new".equals(mode)) return R.drawable.ic_file;
        return R.drawable.ic_code;
    }

    private static int toolIcon(String n) {
        switch (n) {
            case "write_file": return R.drawable.ic_file;
            case "edit_file": return R.drawable.ic_edit;
            case "read_file": case "list_files": return R.drawable.ic_eye;
            case "search_files": case "apk_search": return R.drawable.ic_search;
            case "delete_path": return R.drawable.ic_trash;
            case "move_path": case "scaffold_project": return R.drawable.ic_folder;
            case "web_fetch": case "web_clone": case "preview_web": return R.drawable.ic_globe;
            case "view_image": return R.drawable.ic_image;
            case "github_push": case "github_build": case "github_download": return R.drawable.ic_github;
            case "sign_apk": return R.drawable.ic_shield;
            case "install_apk": return R.drawable.ic_download;
            case "update_tasks": return R.drawable.ic_list;
            default:
                return n.startsWith("apk_") ? R.drawable.ic_box : R.drawable.ic_wrench;
        }
    }
}
