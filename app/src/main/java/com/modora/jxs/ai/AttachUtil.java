package com.modora.jxs.ai;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Base64;

import com.google.gson.Gson;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

public final class AttachUtil {
    private AttachUtil() {}

    public static class Att {
        public String name;
        public String mime;
        public String path;
    }

    private static final Gson G = new Gson();

    public static boolean isImage(Att a) {
        return a.mime != null && a.mime.startsWith("image/");
    }

    /** Copies the picked file into app storage so it survives restarts. */
    public static Att importUri(Context c, Uri uri) throws IOException {
        String name = "file";
        try (Cursor cur = c.getContentResolver().query(uri, null, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                int i = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) name = cur.getString(i);
            }
        }
        String mime = c.getContentResolver().getType(uri);
        File dir = new File(c.getFilesDir(), "att");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File dest = new File(dir, UUID.randomUUID().toString().substring(0, 8) + "_" + name.replaceAll("[^A-Za-z0-9._-]", "_"));
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(dest)) {
            if (in == null) throw new IOException("Cannot open file");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        Att a = new Att();
        a.name = name;
        a.mime = mime == null ? "application/octet-stream" : mime;
        a.path = dest.getAbsolutePath();
        return a;
    }

    /** Down-scales to at most 1600px and returns base64 JPEG. */
    public static String imageBase64(String path) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / sample > 1600) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(path, o2);
        if (bmp == null) throw new IOException("Cannot decode image");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
        bmp.recycle();
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    /** Reads up to 200 KB of a text-like file. */
    public static String readText(String path) throws IOException {
        try (FileInputStream in = new FileInputStream(path)) {
            byte[] buf = new byte[200 * 1024];
            int total = 0, n;
            while (total < buf.length && (n = in.read(buf, total, buf.length - total)) > 0) total += n;
            return new String(buf, 0, total, StandardCharsets.UTF_8);
        }
    }

    /** Text-like files are inlined; binaries (APK, zip...) are described so tools can open them by path. */
    public static String fileNote(Att a) {
        boolean text = (a.mime != null && a.mime.startsWith("text/")) || com.modora.jxs.util.Workspace.isTextName(a.name);
        File f = new File(a.path);
        if (text) {
            try {
                return "\n\n[File: " + a.name + "]\n" + readText(a.path);
            } catch (IOException e) {
                return "\n\n[File: " + a.name + " could not be read]";
            }
        }
        return "\n\n[Attached file: " + a.name + " | " + com.modora.jxs.util.Workspace.human(f.length())
                + " | path: " + a.path + " | open it with the apk_* or file tools]";
    }

    public static String toJson(List<Att> list) {
        return list == null || list.isEmpty() ? "" : G.toJson(list);
    }

    public static List<Att> parse(String json) {
        List<Att> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            Att[] arr = G.fromJson(json, Att[].class);
            if (arr != null) out.addAll(Arrays.asList(arr));
        } catch (Exception ignored) {}
        return out;
    }
}
