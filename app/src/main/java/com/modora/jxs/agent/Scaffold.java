package com.modora.jxs.agent;

import com.modora.jxs.util.Workspace;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Writes a complete, buildable Android project (Gradle, manifest, sources, GitHub Actions workflow). */
final class Scaffold {
    private Scaffold() {}

    private static final String SETTINGS =
            "pluginManagement {\n" +
            "    repositories {\n" +
            "        google()\n" +
            "        mavenCentral()\n" +
            "        gradlePluginPortal()\n" +
            "    }\n" +
            "}\n" +
            "dependencyResolutionManagement {\n" +
            "    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)\n" +
            "    repositories {\n" +
            "        google()\n" +
            "        mavenCentral()\n" +
            "    }\n" +
            "}\n" +
            "rootProject.name = \"@@SLUG@@\"\n" +
            "include ':app'\n";

    private static final String ROOT =
            "plugins {\n" +
            "    id 'com.android.application' version '8.5.2' apply false\n" +
            "}\n";

    private static final String PROPS =
            "org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8\n" +
            "android.useAndroidX=true\n" +
            "android.nonTransitiveRClass=true\n";

    private static final String APPGRADLE =
            "plugins {\n" +
            "    id 'com.android.application'\n" +
            "}\n" +
            "\n" +
            "def ksPath = System.getenv(\"KEYSTORE_PATH\")\n" +
            "def hasKeystore = ksPath != null && !ksPath.isEmpty() && file(ksPath).exists()\n" +
            "\n" +
            "android {\n" +
            "    namespace '@@PKG@@'\n" +
            "    compileSdk 34\n" +
            "\n" +
            "    defaultConfig {\n" +
            "        applicationId \"@@PKG@@\"\n" +
            "        minSdk 24\n" +
            "        targetSdk 34\n" +
            "        versionCode 1\n" +
            "        versionName \"1.0\"\n" +
            "    }\n" +
            "\n" +
            "    signingConfigs {\n" +
            "        if (hasKeystore) {\n" +
            "            release {\n" +
            "                storeFile file(ksPath)\n" +
            "                storePassword System.getenv(\"KEYSTORE_PASSWORD\")\n" +
            "                keyAlias System.getenv(\"KEY_ALIAS\")\n" +
            "                keyPassword System.getenv(\"KEY_PASSWORD\")\n" +
            "            }\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    buildTypes {\n" +
            "        release {\n" +
            "            minifyEnabled false\n" +
            "            signingConfig hasKeystore ? signingConfigs.release : signingConfigs.debug\n" +
            "        }\n" +
            "    }\n" +
            "\n" +
            "    compileOptions {\n" +
            "        sourceCompatibility JavaVersion.VERSION_17\n" +
            "        targetCompatibility JavaVersion.VERSION_17\n" +
            "    }\n" +
            "}\n" +
            "\n" +
            "dependencies {\n" +
            "}\n";

    private static final String MANIFEST =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
            "\n" +
            "    <uses-permission android:name=\"android.permission.INTERNET\" />\n" +
            "\n" +
            "    <application\n" +
            "        android:allowBackup=\"true\"\n" +
            "        android:icon=\"@android:drawable/sym_def_app_icon\"\n" +
            "        android:label=\"@string/app_name\"\n" +
            "        android:theme=\"@android:style/Theme.Material.Light.NoActionBar\"\n" +
            "        android:usesCleartextTraffic=\"true\">\n" +
            "\n" +
            "        <activity\n" +
            "            android:name=\".MainActivity\"\n" +
            "            android:exported=\"true\"\n" +
            "            android:configChanges=\"orientation|screenSize|keyboardHidden\">\n" +
            "            <intent-filter>\n" +
            "                <action android:name=\"android.intent.action.MAIN\" />\n" +
            "                <category android:name=\"android.intent.category.LAUNCHER\" />\n" +
            "            </intent-filter>\n" +
            "        </activity>\n" +
            "    </application>\n" +
            "</manifest>\n";

    private static final String MAIN_WEB =
            "package @@PKG@@;\n" +
            "\n" +
            "import android.app.Activity;\n" +
            "import android.os.Bundle;\n" +
            "import android.webkit.WebChromeClient;\n" +
            "import android.webkit.WebSettings;\n" +
            "import android.webkit.WebView;\n" +
            "import android.webkit.WebViewClient;\n" +
            "\n" +
            "public class MainActivity extends Activity {\n" +
            "    private WebView web;\n" +
            "\n" +
            "    @Override\n" +
            "    protected void onCreate(Bundle savedInstanceState) {\n" +
            "        super.onCreate(savedInstanceState);\n" +
            "        web = new WebView(this);\n" +
            "        setContentView(web);\n" +
            "        WebSettings s = web.getSettings();\n" +
            "        s.setJavaScriptEnabled(true);\n" +
            "        s.setDomStorageEnabled(true);\n" +
            "        s.setAllowFileAccess(true);\n" +
            "        s.setMediaPlaybackRequiresUserGesture(false);\n" +
            "        web.setWebViewClient(new WebViewClient());\n" +
            "        web.setWebChromeClient(new WebChromeClient());\n" +
            "        web.loadUrl(\"file:///android_asset/www/index.html\");\n" +
            "    }\n" +
            "\n" +
            "    @Override\n" +
            "    public void onBackPressed() {\n" +
            "        if (web.canGoBack()) web.goBack(); else super.onBackPressed();\n" +
            "    }\n" +
            "}\n";

    private static final String MAIN_BLANK =
            "package @@PKG@@;\n" +
            "\n" +
            "import android.app.Activity;\n" +
            "import android.os.Bundle;\n" +
            "import android.widget.TextView;\n" +
            "\n" +
            "public class MainActivity extends Activity {\n" +
            "    @Override\n" +
            "    protected void onCreate(Bundle savedInstanceState) {\n" +
            "        super.onCreate(savedInstanceState);\n" +
            "        TextView t = new TextView(this);\n" +
            "        t.setText(\"@@APP@@\");\n" +
            "        t.setTextSize(22);\n" +
            "        t.setPadding(48, 96, 48, 48);\n" +
            "        setContentView(t);\n" +
            "    }\n" +
            "}\n";

    private static final String STRINGS =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<resources>\n" +
            "    <string name=\"app_name\">@@APP@@</string>\n" +
            "</resources>\n";

    private static final String WORKFLOW =
            "name: Build APK\n" +
            "\n" +
            "on:\n" +
            "  push:\n" +
            "    branches: [ main ]\n" +
            "  workflow_dispatch:\n" +
            "\n" +
            "jobs:\n" +
            "  build:\n" +
            "    runs-on: ubuntu-latest\n" +
            "    steps:\n" +
            "      - uses: actions/checkout@v4\n" +
            "\n" +
            "      - uses: actions/setup-java@v4\n" +
            "        with:\n" +
            "          distribution: temurin\n" +
            "          java-version: '17'\n" +
            "\n" +
            "      - uses: gradle/actions/setup-gradle@v4\n" +
            "        with:\n" +
            "          gradle-version: '8.7'\n" +
            "\n" +
            "      - name: Prepare keystore (optional)\n" +
            "        env:\n" +
            "          KEYSTORE_BASE64: ${{ secrets.KEYSTORE_BASE64 }}\n" +
            "        run: |\n" +
            "          if [ -n \"$KEYSTORE_BASE64\" ]; then\n" +
            "            echo \"$KEYSTORE_BASE64\" | base64 -d > \"$RUNNER_TEMP/release.jks\"\n" +
            "            echo \"KEYSTORE_PATH=$RUNNER_TEMP/release.jks\" >> \"$GITHUB_ENV\"\n" +
            "          fi\n" +
            "\n" +
            "      - name: Build release APK\n" +
            "        env:\n" +
            "          KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}\n" +
            "          KEY_ALIAS: ${{ secrets.KEY_ALIAS }}\n" +
            "          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}\n" +
            "        run: gradle assembleRelease --stacktrace\n" +
            "\n" +
            "      - uses: actions/upload-artifact@v4\n" +
            "        with:\n" +
            "          name: @@SLUG@@-apk\n" +
            "          path: app/build/outputs/apk/release/*.apk\n";

    private static final String IGNORE =
            "*.iml\n" +
            ".gradle\n" +
            "/local.properties\n" +
            "/.idea\n" +
            "/build\n" +
            "/app/build\n" +
            "*.jks\n" +
            "*.keystore\n";

    private static void put(File root, String rel, String content) throws IOException {
        File f = new File(root, rel);
        File p = f.getParentFile();
        if (p != null) //noinspection ResultOfMethodCallIgnored
            p.mkdirs();
        try (OutputStream o = new FileOutputStream(f)) { o.write(content.getBytes(StandardCharsets.UTF_8)); }
    }

    private static void copyDir(File from, File to) throws IOException {
        File[] kids = from.listFiles();
        if (kids == null) return;
        //noinspection ResultOfMethodCallIgnored
        to.mkdirs();
        for (File k : kids) {
            File dest = new File(to, k.getName());
            if (k.isDirectory()) { copyDir(k, dest); continue; }
            try (FileInputStream in = new FileInputStream(k); FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    /** @return a short report of what was created */
    static String generate(File ws, File root, String kind, String app, String pkg, String webdir) throws IOException {
        if (!pkg.matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+")) throw new IOException("Invalid package name: " + pkg);
        String slug = Workspace.slug(app);
        String safeApp = app.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "'");
        //noinspection ResultOfMethodCallIgnored
        root.mkdirs();
        put(root, "settings.gradle", SETTINGS.replace("@@SLUG@@", slug));
        put(root, "build.gradle", ROOT);
        put(root, "gradle.properties", PROPS);
        put(root, "app/build.gradle", APPGRADLE.replace("@@PKG@@", pkg));
        put(root, "app/src/main/AndroidManifest.xml", MANIFEST);
        put(root, "app/src/main/res/values/strings.xml", STRINGS.replace("@@APP@@", safeApp));
        String main = ("webview".equals(kind) ? MAIN_WEB : MAIN_BLANK).replace("@@PKG@@", pkg).replace("@@APP@@", app.replace("\"", "'"));
        put(root, "app/src/main/java/" + pkg.replace('.', '/') + "/MainActivity.java", main);
        put(root, ".github/workflows/build.yml", WORKFLOW.replace("@@SLUG@@", slug));
        put(root, ".gitignore", IGNORE);
        StringBuilder sb = new StringBuilder("Scaffolded a " + kind + " Android project (" + pkg + ") in " + root.getAbsolutePath() + ":\n");
        sb.append("  settings.gradle, build.gradle, gradle.properties, app/build.gradle, AndroidManifest.xml,\n")
                .append("  MainActivity.java, strings.xml, .github/workflows/build.yml, .gitignore\n");
        if ("webview".equals(kind)) {
            File www = new File(root, "app/src/main/assets/www");
            if (webdir != null && !webdir.isEmpty()) {
                File src = Workspace.resolve(ws, webdir);
                if (!new File(src, "index.html").isFile()) throw new IOException("webdir has no index.html: " + src);
                copyDir(src, www);
                sb.append("  copied ").append(webdir).append(" into app/src/main/assets/www\n");
            } else {
                put(root, "app/src/main/assets/www/index.html",
                        "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>"
                                + safeApp + "</title></head><body><h1>" + safeApp + "</h1></body></html>");
                sb.append("  placeholder app/src/main/assets/www/index.html (replace it with your site)\n");
            }
        }
        sb.append("Add the secrets KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD in the GitHub repo for a signed APK.");
        return sb.toString();
    }
}
