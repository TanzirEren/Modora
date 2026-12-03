package com.modora.jxs.util;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.modora.jxs.ModoraApp;

import java.util.ArrayList;
import java.util.List;

/** Artifacts and per-provider usage live here (kept apart from the chat database on purpose). */
public final class ExtraDb extends SQLiteOpenHelper {
    private static ExtraDb inst;

    public static synchronized ExtraDb get() {
        if (inst == null) inst = new ExtraDb(ModoraApp.instance);
        return inst;
    }

    private ExtraDb(Context c) { super(c, "modora_extra.db", null, 1); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE artifacts (id INTEGER PRIMARY KEY AUTOINCREMENT, sessionId INTEGER, "
                + "name TEXT, path TEXT, kind TEXT, size INTEGER, createdAt INTEGER)");
        db.execSQL("CREATE TABLE usage (id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER, "
                + "providerId INTEGER, model TEXT, tin INTEGER, tout INTEGER, ttft INTEGER)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int o, int n) {}

    public static class Artifact {
        public long id, sessionId, size, createdAt;
        public String name, path, kind;
    }

    public synchronized void addArtifact(long sessionId, String name, String path, String kind, long size) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("artifacts", "path = ?", new String[]{path});
        ContentValues v = new ContentValues();
        v.put("sessionId", sessionId);
        v.put("name", name);
        v.put("path", path);
        v.put("kind", kind);
        v.put("size", size);
        v.put("createdAt", System.currentTimeMillis());
        db.insert("artifacts", null, v);
    }

    public synchronized List<Artifact> artifacts() {
        List<Artifact> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, sessionId, name, path, kind, size, createdAt FROM artifacts ORDER BY createdAt DESC", null)) {
            while (c.moveToNext()) {
                Artifact a = new Artifact();
                a.id = c.getLong(0); a.sessionId = c.getLong(1); a.name = c.getString(2);
                a.path = c.getString(3); a.kind = c.getString(4); a.size = c.getLong(5); a.createdAt = c.getLong(6);
                out.add(a);
            }
        }
        return out;
    }

    public synchronized void deleteArtifact(long id) {
        getWritableDatabase().delete("artifacts", "id = ?", new String[]{String.valueOf(id)});
    }

    public synchronized void addUsage(long providerId, String model, int tin, int tout, long ttft) {
        ContentValues v = new ContentValues();
        v.put("ts", System.currentTimeMillis());
        v.put("providerId", providerId);
        v.put("model", model);
        v.put("tin", tin);
        v.put("tout", tout);
        v.put("ttft", ttft);
        getWritableDatabase().insert("usage", null, v);
    }

    public static class UsageRow {
        public long providerId, tin, tout, avgTtft;
        public int n;
    }

    public synchronized List<UsageRow> usageByProvider(long sinceTs) {
        List<UsageRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT providerId, SUM(tin), SUM(tout), COUNT(*), AVG(NULLIF(ttft,0)) FROM usage "
                        + "WHERE ts >= ? GROUP BY providerId ORDER BY SUM(tout) DESC",
                new String[]{String.valueOf(sinceTs)})) {
            while (c.moveToNext()) {
                UsageRow r = new UsageRow();
                r.providerId = c.getLong(0); r.tin = c.getLong(1); r.tout = c.getLong(2);
                r.n = c.getInt(3); r.avgTtft = c.isNull(4) ? 0 : (long) c.getDouble(4);
                out.add(r);
            }
        }
        return out;
    }

    /** @return {tokensIn, tokensOut, requests} since the given time. */
    public synchronized long[] totals(long sinceTs) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT COALESCE(SUM(tin),0), COALESCE(SUM(tout),0), COUNT(*) FROM usage WHERE ts >= ?",
                new String[]{String.valueOf(sinceTs)})) {
            if (c.moveToFirst()) return new long[]{c.getLong(0), c.getLong(1), c.getLong(2)};
        }
        return new long[]{0, 0, 0};
    }
}
