package com.modora.jxs.agent;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import com.android.apksig.ApkSigner;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.SecureStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.security.auth.x500.X500Principal;

/** On-device APK signing (apksig) and entry-level repacking. */
final class Signer {
    private Signer() {}

    private static final String ALIAS = "modora_sign";

    private static final class Key {
        PrivateKey key;
        List<X509Certificate> chain = new ArrayList<>();
        String label;
    }

    private static Key loadKey() throws Exception {
        Key k = new Key();
        String p12 = Prefs.s("sign_p12", "");
        if (!p12.isEmpty() && new File(p12).isFile()) {
            String enc = Prefs.s("sign_pass_enc", "");
            String pass = enc.isEmpty() ? "" : SecureStore.decrypt(enc);
            if (pass == null) pass = "";
            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (InputStream in = new FileInputStream(p12)) { ks.load(in, pass.toCharArray()); }
            String alias = Prefs.s("sign_alias", "");
            if (alias.isEmpty()) {
                Enumeration<String> en = ks.aliases();
                if (!en.hasMoreElements()) throw new IOException("The keystore is empty");
                alias = en.nextElement();
            }
            k.key = (PrivateKey) ks.getKey(alias, pass.toCharArray());
            for (Certificate c : ks.getCertificateChain(alias)) k.chain.add((X509Certificate) c);
            k.label = "imported keystore (alias " + alias + ")";
            return k;
        }
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore");
            Date from = new Date(System.currentTimeMillis() - 86400000L);
            Date to = new Date(System.currentTimeMillis() + 25L * 365 * 86400000L);
            kpg.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setKeySize(2048)
                    .setCertificateSubject(new X500Principal("CN=Modora"))
                    .setCertificateSerialNumber(BigInteger.ONE)
                    .setCertificateNotBefore(from)
                    .setCertificateNotAfter(to)
                    .build());
            kpg.generateKeyPair();
        }
        k.key = (PrivateKey) ks.getKey(ALIAS, null);
        for (Certificate c : ks.getCertificateChain(ALIAS)) k.chain.add((X509Certificate) c);
        k.label = "device key (Android Keystore, CN=Modora)";
        return k;
    }

    static String sign(File in, File out) throws Exception {
        Key k = loadKey();
        ApkSigner.SignerConfig cfg = new ApkSigner.SignerConfig.Builder("modora", k.key, k.chain).build();
        File parent = out.getParentFile();
        if (parent != null) //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        new ApkSigner.Builder(Collections.singletonList(cfg))
                .setInputApk(in)
                .setOutputApk(out)
                .setMinSdkVersion(24)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .build()
                .sign();
        return "Signed with " + k.label + " -> " + out.getAbsolutePath() + " (" + com.modora.jxs.util.Workspace.human(out.length()) + ")";
    }

    // ------------------------------------------------------------------ repack

    private static final class Counting extends FilterOutputStream {
        long count;
        Counting(OutputStream o) { super(o); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b, int off, int len) throws IOException { out.write(b, off, len); count += len; }
    }

    /** ops: "replace <entry> <file>", "add <entry> <file>", "delete <entry>". Old signatures are dropped. */
    static String repack(File ws, File in, File out, String ops) throws IOException {
        Map<String, File> put = new HashMap<>();
        Set<String> del = new HashSet<>();
        for (String line : ops.split("\\r?\\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            String[] p = l.split("\\s+", 3);
            if (p[0].equals("delete") && p.length >= 2) del.add(p[1]);
            else if ((p[0].equals("replace") || p[0].equals("add")) && p.length == 3) put.put(p[1], com.modora.jxs.util.Workspace.resolve(ws, p[2]));
            else throw new IOException("Bad op line: " + l);
        }
        File parent = out.getParentFile();
        if (parent != null) //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        int copied = 0, replaced = 0, deleted = 0;
        Set<String> seen = new HashSet<>();
        try (ZipFile z = new ZipFile(in);
             Counting cnt = new Counting(new FileOutputStream(out));
             ZipOutputStream zos = new ZipOutputStream(cnt)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry src = en.nextElement();
                String n = src.getName();
                if (n.startsWith("META-INF/") && (n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA")
                        || n.endsWith(".EC") || n.endsWith("MANIFEST.MF"))) continue;
                if (del.contains(n)) { deleted++; continue; }
                seen.add(n);
                byte[] data;
                if (put.containsKey(n)) {
                    data = readAll(put.get(n));
                    replaced++;
                } else {
                    try (InputStream is = z.getInputStream(src)) { data = readAll(is); }
                    copied++;
                }
                write(zos, cnt, n, data, src.getMethod() == ZipEntry.STORED);
            }
            for (Map.Entry<String, File> e : put.entrySet()) {
                if (seen.contains(e.getKey())) continue;
                write(zos, cnt, e.getKey(), readAll(e.getValue()), false);
                replaced++;
            }
        }
        return "Repacked: " + copied + " copied, " + replaced + " replaced/added, " + deleted + " deleted -> "
                + out.getAbsolutePath() + ". The old signature was removed: run sign_apk next.";
    }

    private static void write(ZipOutputStream zos, Counting cnt, String name, byte[] data, boolean stored) throws IOException {
        ZipEntry e = new ZipEntry(name);
        if (stored) {
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCompressedSize(data.length);
            CRC32 crc = new CRC32();
            crc.update(data);
            e.setCrc(crc.getValue());
            int align = name.endsWith(".so") ? 4096 : 4;
            int nameLen = name.getBytes(StandardCharsets.UTF_8).length;
            int pad = (int) ((align - ((cnt.count + 30 + nameLen) % align)) % align);
            if (pad > 0) e.setExtra(new byte[pad]);
        } else {
            e.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) { return readAll(in); }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[32768];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
