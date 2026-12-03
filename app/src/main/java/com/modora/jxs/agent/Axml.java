package com.modora.jxs.agent;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Decoder for Android binary XML (AndroidManifest.xml and compiled res/*.xml) into readable XML. */
final class Axml {
    private Axml() {}

    interface Resolver { String ref(int id); }

    private static final float[] RADIX = {0.00390625f, 3.051758E-5f, 1.192093E-7f, 4.656613E-10f};
    private static final String[] DIM_UNITS = {"px", "dp", "sp", "pt", "in", "mm"};

    static boolean isBinary(byte[] d) {
        return d != null && d.length > 8 && d[0] == 0x03 && d[1] == 0x00 && d[2] == 0x08 && d[3] == 0x00;
    }

    static String decode(byte[] d, Resolver rv) throws IOException {
        if (!isBinary(d)) throw new IOException("Not a binary XML file");
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        int fileSize = Math.min(b.getInt(4), d.length);
        int pos = 8;
        String[] strings = new String[0];
        StringBuilder out = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        Map<String, String> uriToPrefix = new LinkedHashMap<>();
        List<String[]> pendingNs = new ArrayList<>();
        List<String> stack = new ArrayList<>();
        boolean lastWasStart = false;

        while (pos + 8 <= fileSize) {
            int ct = b.getShort(pos) & 0xFFFF;
            int hs = b.getShort(pos + 2) & 0xFFFF;
            int cs = b.getInt(pos + 4);
            if (cs <= 0 || pos + cs > d.length) break;
            switch (ct) {
                case 0x0001:
                    strings = readPool(b, pos);
                    break;
                case 0x0100: { // start namespace
                    String prefix = str(strings, b.getInt(pos + 16));
                    String uri = str(strings, b.getInt(pos + 20));
                    pendingNs.add(new String[]{prefix, uri});
                    uriToPrefix.put(uri, prefix);
                    break;
                }
                case 0x0102: { // start element
                    int ns = b.getInt(pos + 16);
                    int name = b.getInt(pos + 20);
                    int attrStart = b.getShort(pos + 24) & 0xFFFF;
                    int attrSize = b.getShort(pos + 26) & 0xFFFF;
                    int attrCount = b.getShort(pos + 28) & 0xFFFF;
                    if (attrSize == 0) attrSize = 20;
                    String tag = str(strings, name);
                    indent(out, stack.size());
                    out.append('<').append(tag);
                    for (String[] n : pendingNs) {
                        out.append("\n");
                        indent(out, stack.size() + 1);
                        out.append("xmlns:").append(n[0]).append("=\"").append(esc(n[1])).append('"');
                    }
                    pendingNs.clear();
                    int ap = pos + 16 + attrStart;
                    for (int i = 0; i < attrCount; i++, ap += attrSize) {
                        int ans = b.getInt(ap);
                        int an = b.getInt(ap + 4);
                        int raw = b.getInt(ap + 8);
                        int dt = b.get(ap + 15) & 0xFF;
                        int data = b.getInt(ap + 16);
                        String attrName = str(strings, an);
                        if (ans != -1) {
                            String p = uriToPrefix.get(str(strings, ans));
                            attrName = (p == null ? "android" : p) + ":" + attrName;
                        }
                        out.append(attrCount > 2 || out.indexOf("xmlns", Math.max(0, out.length() - 60)) >= 0 ? "\n" : " ");
                        if (attrCount > 2 || out.charAt(out.length() - 1) == '\n') indent(out, stack.size() + 1);
                        out.append(attrName).append("=\"").append(esc(value(dt, data, raw, strings, rv))).append('"');
                    }
                    out.append(">\n");
                    stack.add(tag);
                    lastWasStart = true;
                    break;
                }
                case 0x0103: { // end element
                    String tag = stack.isEmpty() ? "?" : stack.remove(stack.size() - 1);
                    if (lastWasStart && out.length() >= 2) {
                        out.setLength(out.length() - 2);
                        out.append("/>\n");
                    } else {
                        indent(out, stack.size());
                        out.append("</").append(tag).append(">\n");
                    }
                    lastWasStart = false;
                    break;
                }
                case 0x0104: { // text
                    String t = str(strings, b.getInt(pos + 16)).trim();
                    if (!t.isEmpty()) {
                        indent(out, stack.size());
                        out.append(esc(t)).append('\n');
                        lastWasStart = false;
                    }
                    break;
                }
                default:
                    break;
            }
            pos += cs;
        }
        return out.toString();
    }

    private static void indent(StringBuilder sb, int depth) {
        for (int i = 0; i < depth; i++) sb.append("  ");
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    private static String str(String[] s, int i) {
        return i >= 0 && i < s.length && s[i] != null ? s[i] : "";
    }

    private static String value(int dt, int data, int raw, String[] strings, Resolver rv) {
        switch (dt) {
            case 0x00: return "";
            case 0x01: {
                if (data == 0) return "@null";
                String r = rv == null ? null : rv.ref(data);
                return r != null ? r : "@0x" + Integer.toHexString(data);
            }
            case 0x02: {
                String r = rv == null ? null : rv.ref(data);
                return r != null ? "?" + r.substring(1) : "?0x" + Integer.toHexString(data);
            }
            case 0x03: return raw != -1 ? str(strings, raw) : str(strings, data);
            case 0x04: return String.valueOf(Float.intBitsToFloat(data));
            case 0x05: {
                float v = (data & 0xFFFFFF00) * RADIX[(data >> 4) & 3];
                int u = data & 0xF;
                return trim(v) + (u < DIM_UNITS.length ? DIM_UNITS[u] : "");
            }
            case 0x06: {
                float v = (data & 0xFFFFFF00) * RADIX[(data >> 4) & 3] * 100f;
                return trim(v) + ((data & 0xF) == 0 ? "%" : "%p");
            }
            case 0x10: return String.valueOf(data);
            case 0x11: return "0x" + Integer.toHexString(data);
            case 0x12: return data != 0 ? "true" : "false";
            case 0x1c: return String.format("#%08x", data);
            case 0x1d: return String.format("#%04x", data & 0xFFFF);
            case 0x1e: return String.format("#%06x", data & 0xFFFFFF);
            case 0x1f: return String.format("#%03x", data & 0xFFF);
            default: return "0x" + Integer.toHexString(data);
        }
    }

    private static String trim(float v) {
        if (v == (long) v) return String.valueOf((long) v);
        return String.format("%.2f", v);
    }

    private static String[] readPool(ByteBuffer b, int pos) {
        int count = b.getInt(pos + 8);
        int flags = b.getInt(pos + 16);
        int stringsStart = b.getInt(pos + 20);
        boolean utf8 = (flags & 0x100) != 0;
        int offsets = pos + (b.getShort(pos + 2) & 0xFFFF);
        String[] out = new String[Math.max(0, count)];
        for (int i = 0; i < out.length; i++) {
            int p = pos + stringsStart + b.getInt(offsets + 4 * i);
            try {
                if (utf8) {
                    int[] l1 = len8(b, p);
                    int[] l2 = len8(b, l1[1]);
                    byte[] arr = new byte[l2[0]];
                    for (int k = 0; k < arr.length; k++) arr[k] = b.get(l2[1] + k);
                    out[i] = new String(arr, StandardCharsets.UTF_8);
                } else {
                    int len = b.getShort(p) & 0xFFFF;
                    p += 2;
                    if ((len & 0x8000) != 0) {
                        len = ((len & 0x7FFF) << 16) | (b.getShort(p) & 0xFFFF);
                        p += 2;
                    }
                    char[] c = new char[len];
                    for (int k = 0; k < len; k++) c[k] = b.getChar(p + 2 * k);
                    out[i] = new String(c);
                }
            } catch (RuntimeException e) {
                out[i] = "";
            }
        }
        return out;
    }

    private static int[] len8(ByteBuffer b, int p) {
        int v = b.get(p) & 0xFF;
        if ((v & 0x80) != 0) return new int[]{((v & 0x7F) << 8) | (b.get(p + 1) & 0xFF), p + 2};
        return new int[]{v, p + 1};
    }
}
