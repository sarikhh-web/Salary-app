package il.alpha.salary;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * A full-screen WebView around the dashboard in /web.
 *
 * Two kinds of update:
 *  1. Content: web/version.json on GitHub is newer than what the app has ->
 *     the new index.html is downloaded and shown at once. No reinstall.
 *  2. App: the latest GitHub Release (tag vN) is newer than this APK's
 *     versionCode -> the user is offered the new APK.
 */
public class MainActivity extends Activity {

    private static final int BG = Color.parseColor("#0B0F1A");
    private static final String RAW =
            "https://raw.githubusercontent.com/" + BuildConfig.REPO + "/main/web/";
    private static final String API_LATEST =
            "https://api.github.com/repos/" + BuildConfig.REPO + "/releases/latest";
    private static final String APK_URL =
            "https://github.com/" + BuildConfig.REPO + "/releases/latest/download/salary.apk";

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (Exception ignored) {
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        setContentView(web);

        loadContent();
        checkUpdates(false);
    }

    // ---------- content versions ----------

    private File localDir() {
        return new File(getFilesDir(), "web");
    }

    private int bundledVersion() {
        try (InputStream in = getAssets().open("version.json")) {
            return new JSONObject(readAll(in)).getInt("version");
        } catch (Exception e) {
            return 0;
        }
    }

    private int localVersion() {
        File f = new File(localDir(), "version.json");
        if (!f.exists()) return 0;
        try (InputStream in = new FileInputStream(f)) {
            return new JSONObject(readAll(in)).getInt("version");
        } catch (Exception e) {
            return 0;
        }
    }

    private int contentVersion() {
        return Math.max(localVersion(), bundledVersion());
    }

    private void loadContent() {
        File html = new File(localDir(), "index.html");
        if (localVersion() > bundledVersion() && html.exists()) {
            web.loadUrl("file://" + html.getAbsolutePath());
        } else {
            web.loadUrl("file:///android_asset/index.html");
        }
    }

    // ---------- updates ----------

    private void checkUpdates(final boolean manual) {
        new Thread(() -> {
            boolean found = false;
            boolean offline = false;

            try {
                JSONObject v = new JSONObject(get(RAW + "version.json?t=" + System.currentTimeMillis()));
                final int remote = v.getInt("version");
                if (remote > contentVersion()) {
                    String html = get(RAW + "index.html?t=" + System.currentTimeMillis());
                    if (html.contains("<html")) {
                        File d = localDir();
                        d.mkdirs();
                        write(new File(d, "index.html"), html);
                        write(new File(d, "version.json"), "{\"version\":" + remote + "}");
                        found = true;
                        runOnUiThread(() -> {
                            loadContent();
                            toast("הדשבורד עודכן לגרסה " + remote);
                        });
                    }
                }
            } catch (Exception e) {
                offline = true;
            }

            try {
                JSONObject rel = new JSONObject(get(API_LATEST));
                String digits = rel.getString("tag_name").replaceAll("\\D", "");
                final int code = digits.isEmpty() ? 0 : Integer.parseInt(digits);
                if (code > BuildConfig.VERSION_CODE) {
                    found = true;
                    runOnUiThread(() -> askForApk(code));
                }
            } catch (Exception e) {
                offline = true;
            }

            if (manual && !found) {
                toast(offline ? "לא הצלחתי לבדוק עדכונים. בדוק חיבור לאינטרנט" : "יש לך את הגרסה העדכנית");
            }
        }).start();
    }

    private void askForApk(int code) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("גרסה חדשה של האפליקציה")
                .setMessage("גרסה 1.0." + code + " זמינה. להוריד ולהתקין עכשיו?")
                .setPositiveButton("הורדה", (d, w) ->
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL))))
                .setNegativeButton("אחר כך", null)
                .show();
    }

    // ---------- helpers ----------

    private String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "SalaryCalc2026-Android");
        c.setRequestProperty("Accept", "application/vnd.github+json, */*");
        try {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                return readAll(in);
            }
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static void write(File f, String text) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void toast(final String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** Exposed to the page as window.AndroidApp */
    private class Bridge {
        @JavascriptInterface
        public String info() {
            return "{\"apk\":\"" + BuildConfig.VERSION_NAME + "\",\"web\":" + contentVersion() + "}";
        }

        @JavascriptInterface
        public void check() {
            checkUpdates(true);
        }
    }
}
