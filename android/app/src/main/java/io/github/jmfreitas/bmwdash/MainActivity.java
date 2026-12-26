package io.github.jmfreitas.bmwdash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * obd2dash for Android: the dashboard in a WebView plus the Wi-Fi bridge built in.
 * The page is served by the bridge at http://127.0.0.1:8765/ and its "Connect Wi-Fi" button
 * talks to the bridge exactly as it does with bmwdash_bridge.py on a computer.
 *
 * Updates, whenever the phone has working internet:
 *  - the dashboard page (index.html) from GitHub Pages: downloaded only when it changed (ETag),
 *    applied at once if the dashboard isn't connected to a car, otherwise the next time the app opens;
 *  - the app itself: the "android-latest" GitHub release is checked and a newer build is offered for download.
 */
public class MainActivity extends Activity {
    private static final String TAG = "obd2dash";
    private static final int PORT = 8765;
    private static final String LOCAL_URL = "http://127.0.0.1:" + PORT + "/";
    private static final String OWNER = "jmfreitas", REPO = "obd2dash";
    private static final String PAGES_URL = "https://" + OWNER + ".github.io/" + REPO + "/index.html";
    private static final String RELEASE_API = "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/tags/android-latest";
    private static final String RELEASE_PAGE = "https://github.com/" + OWNER + "/" + REPO + "/releases/tag/android-latest";
    private static final long DASH_EVERY = 30 * 60 * 1000L;       // automatic checks at most every 30 min…
    private static final long APK_EVERY = 6 * 60 * 60 * 1000L;    // …and every 6 h for the app

    private WebView web;
    private BridgeServer bridge;
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback wifiCallback, internetCallback;
    private volatile Network wifi;            // the adapter's Wi-Fi network, even though it has no internet
    private SharedPreferences prefs;
    private final ExecutorService updates = Executors.newSingleThreadExecutor();
    private volatile boolean apkDialogShown;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("updates", MODE_PRIVATE);

        // Keep hold of the Wi-Fi network and send adapter traffic through it, so Android doesn't
        // route it over mobile data because the adapter's Wi-Fi has no internet.
        cm = getSystemService(ConnectivityManager.class);
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        wifiCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) { wifi = network; Log.i(TAG, "Wi-Fi available: " + network); }
            @Override public void onLost(Network network) { if (network.equals(wifi)) wifi = null; }
        };
        try { cm.requestNetwork(req, wifiCallback); } catch (RuntimeException e) { Log.w(TAG, "requestNetwork", e); }

        // Check for updates whenever working internet appears (e.g. back home on your own Wi-Fi).
        internetCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) scheduleUpdateCheck(false);
            }
        };
        try { cm.registerDefaultNetworkCallback(internetCallback); } catch (RuntimeException e) { Log.w(TAG, "registerDefaultNetworkCallback", e); }

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());          // shows the page's alert()/confirm() dialogs
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith(LOCAL_URL)) return false;
                openInBrowser(url);                              // other links open in the normal browser
                return true;
            }
        });
        web.addJavascriptInterface(new AppInterface(), "BmwdashApp");
        setContentView(web);
        showMessage("#7d8894", "Starting…");

        dropStaleDownload();
        bridge = new BridgeServer(PORT, new WifiNet(), this::readDashboard, msg -> Log.i(TAG, msg));
        new Thread(() -> {
            try {
                bridge.start();
                runOnUiThread(() -> web.loadUrl(LOCAL_URL));
            } catch (IOException e) {
                Log.e(TAG, "bridge start", e);
                runOnUiThread(() -> showMessage("#ff4d4f", "Could not start the bridge on port " + PORT + ": " + e.getMessage()));
            }
        }, "bridge-start").start();
        scheduleUpdateCheck(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        scheduleUpdateCheck(false);                              // rate-limited, so cheap
    }

    private void showMessage(String color, String text) {
        String safe = text.replace("&", "&amp;").replace("<", "&lt;");
        web.loadDataWithBaseURL(null, "<body style='background:#0b0d10;color:" + color + ";font:16px sans-serif;padding:24px'>"
                + safe + "</body>", "text/html", "utf-8", null);
    }

    private void openInBrowser(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    @Override
    protected void onDestroy() {
        if (bridge != null) bridge.stop();
        try { cm.unregisterNetworkCallback(wifiCallback); } catch (RuntimeException ignored) { }
        try { cm.unregisterNetworkCallback(internetCallback); } catch (RuntimeException ignored) { }
        updates.shutdownNow();
        if (web != null) web.destroy();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ network access for the bridge
    private final class WifiNet implements BridgeServer.Net {
        @Override public Socket newSocket() throws IOException {
            Network n = wifi;
            return n != null ? n.getSocketFactory().createSocket() : new Socket();
        }

        @Override public List<String> localIPv4() {
            List<String> r = new ArrayList<>();
            LinkProperties lp = wifiLink();
            if (lp != null) {
                for (LinkAddress la : lp.getLinkAddresses()) {
                    InetAddress a = la.getAddress();
                    if (a instanceof Inet4Address) r.add(a.getHostAddress());
                }
            }
            if (r.isEmpty()) {
                try {
                    for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                        if (!ni.isUp() || ni.isLoopback()) continue;
                        for (InetAddress a : Collections.list(ni.getInetAddresses()))
                            if (a instanceof Inet4Address && !a.isLinkLocalAddress()) r.add(a.getHostAddress());
                    }
                } catch (Exception ignored) { }
            }
            return r;
        }

        @Override public List<String> gateways() {
            List<String> r = new ArrayList<>();
            LinkProperties lp = wifiLink();
            if (lp != null) {
                for (RouteInfo ri : lp.getRoutes()) {
                    InetAddress g = ri.getGateway();
                    if (g instanceof Inet4Address && !g.isAnyLocalAddress() && !r.contains(g.getHostAddress())) r.add(g.getHostAddress());
                }
            }
            return r;
        }

        private LinkProperties wifiLink() {
            Network n = wifi;
            return n == null ? null : cm.getLinkProperties(n);
        }
    }

    // ------------------------------------------------------------------ dashboard page: built in, or a newer copy from GitHub Pages
    private File downloaded() { return new File(getFilesDir(), "index.html"); }

    private byte[] readDashboard() throws IOException {
        File f = downloaded();
        if (f.isFile() && f.length() > 0) {
            try (InputStream in = new java.io.FileInputStream(f)) { return readAll(in); }
        }
        try (InputStream in = getAssets().open("index.html")) { return readAll(in); }
    }

    /** A copy downloaded before this APK was installed or updated is older than the one built in: drop it. */
    private void dropStaleDownload() {
        try {
            long installed = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            File f = downloaded();
            if (f.exists() && f.lastModified() < installed) {
                f.delete();
                prefs.edit().remove("etag").remove("lastModified").apply();
            }
        } catch (Exception ignored) { }
    }

    private boolean hasInternet() {
        try {
            Network n = cm.getActiveNetwork();
            NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
            return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) { return false; }
    }

    /** manual = asked from the page: ignore the rate limits and report the outcome. */
    private void scheduleUpdateCheck(boolean manual) {
        try { updates.execute(() -> runUpdateCheck(manual)); } catch (RuntimeException ignored) { }   // after shutdown
    }

    private void runUpdateCheck(boolean manual) {
        if (!hasInternet()) {
            if (manual) toast("No internet connection — connect to a network with internet and try again");
            return;
        }
        long now = System.currentTimeMillis();
        String dash = null, apk = null;
        if (manual || now - prefs.getLong("lastDashCheck", 0) > DASH_EVERY) {
            dash = checkDashboard();
            prefs.edit().putLong("lastDashCheck", now).apply();
        }
        if (manual || now - prefs.getLong("lastApkCheck", 0) > APK_EVERY) {
            apk = checkApp(manual);
            prefs.edit().putLong("lastApkCheck", now).apply();
        }
        if (manual) {
            StringBuilder m = new StringBuilder();
            if (dash != null) m.append(dash);
            if (apk != null) m.append(m.length() > 0 ? " · " : "").append(apk);
            if (m.length() > 0) toast(m.toString());
        }
    }

    /** Returns a short outcome, shown for manual checks. */
    private String checkDashboard() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(PAGES_URL).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            String etag = prefs.getString("etag", null), lm = prefs.getString("lastModified", null);
            if (downloaded().isFile()) {                          // only ask "changed since?" about the copy we have
                if (etag != null) c.setRequestProperty("If-None-Match", etag);
                if (lm != null) c.setRequestProperty("If-Modified-Since", lm);
            }
            int code = c.getResponseCode();
            if (code == 304) return "Dashboard is up to date";
            if (code != 200) return "Dashboard check failed (HTTP " + code + ")";
            byte[] body;
            try (InputStream in = c.getInputStream()) { body = readAll(in); }
            String html = new String(body, StandardCharsets.UTF_8);
            // only accept a complete dashboard that works with the built-in bridge
            if (body.length < 20000 || !html.contains("wifiTransport") || !html.contains("</html>"))
                return "Dashboard on GitHub looks incomplete — kept the current one";
            SharedPreferences.Editor ed = prefs.edit();
            String newTag = c.getHeaderField("ETag"), newLm = c.getHeaderField("Last-Modified");
            if (newTag != null) ed.putString("etag", newTag); else ed.remove("etag");
            if (newLm != null) ed.putString("lastModified", newLm); else ed.remove("lastModified");
            if (Arrays.equals(body, readDashboard())) { ed.apply(); return "Dashboard is up to date"; }
            File tmp = new File(getFilesDir(), "index.html.tmp");
            try (OutputStream out = new FileOutputStream(tmp)) { out.write(body); }
            if (!tmp.renameTo(downloaded())) return "Could not save the new dashboard";
            ed.apply();
            applyNewDashboard();
            return "Dashboard updated";
        } catch (Exception e) {
            Log.i(TAG, "No dashboard update: " + e);
            return "Dashboard check failed: " + e.getClass().getSimpleName();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Reload now if the page isn't connected to a car; otherwise it is used the next time the app opens. */
    private void applyNewDashboard() {
        runOnUiThread(() -> web.evaluateJavascript("(typeof running!=='undefined'&&running)?'busy':'idle'", res -> {
            if (res != null && res.contains("idle")) {
                web.loadUrl(LOCAL_URL);
                Toast.makeText(this, "Dashboard updated", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Dashboard updated – the new version is used next time you open the app", Toast.LENGTH_LONG).show();
            }
        }));
    }

    private long installedBuild() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Exception e) { return 0; }
    }

    private String installedVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    /** Looks at the "android-latest" release and offers a newer build. Returns a short outcome, shown for manual checks. */
    private String checkApp(boolean manual) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(RELEASE_API).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "obd2dash-android");
            int code = c.getResponseCode();
            if (code != 200) return "App check failed (HTTP " + code + ")";
            String json;
            try (InputStream in = c.getInputStream()) { json = new String(readAll(in), StandardCharsets.UTF_8); }
            JSONObject rel = new JSONObject(json);
            Matcher m = Pattern.compile("Build (\\d+)").matcher(rel.optString("body", "") + " " + rel.optString("name", ""));
            if (!m.find()) return "App check: the release has no build number";
            final long latest = Long.parseLong(m.group(1)), mine = installedBuild();
            if (latest <= mine) return "App is up to date (build " + mine + ")";
            String apkUrl = null;
            JSONArray assets = rel.optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                if (a.optString("name", "").endsWith(".apk")) { apkUrl = a.optString("browser_download_url", null); break; }
            }
            final String download = apkUrl != null ? apkUrl : rel.optString("html_url", RELEASE_PAGE);
            if (!manual && prefs.getLong("skipBuild", 0) >= latest) return null;   // "Later" was chosen for this build
            offerApp(latest, mine, download);
            return null;
        } catch (Exception e) {
            Log.i(TAG, "No app update check: " + e);
            return "App check failed: " + e.getClass().getSimpleName();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void offerApp(long latest, long mine, String download) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || apkDialogShown) return;
            apkDialogShown = true;
            new AlertDialog.Builder(this)
                    .setTitle("New app version")
                    .setMessage("Build " + latest + " of obd2dash is available (you have build " + mine + ").\n\n"
                            + "Download it, then open the downloaded file to install it over this one. Your settings are kept.")
                    .setPositiveButton("Download", (d, w) -> { apkDialogShown = false; openInBrowser(download); })
                    .setNegativeButton("Later", (d, w) -> { apkDialogShown = false; prefs.edit().putLong("skipBuild", latest).apply(); })
                    .setOnCancelListener(d -> apkDialogShown = false)
                    .show();
        });
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    // ------------------------------------------------------------------ called from the page (window.BmwdashApp)
    public final class AppInterface {
        @JavascriptInterface
        public boolean copyText(String text) {
            runOnUiThread(() -> {
                ClipboardManager cb = getSystemService(ClipboardManager.class);
                if (cb != null) cb.setPrimaryClip(ClipData.newPlainText("obd2dash", text));
            });
            return true;
        }

        /** {"app":"1.0.42","build":42,"dashboard":"built-in"|"downloaded","dashboardDate":ms,"lastCheck":ms} */
        @JavascriptInterface
        public String appInfo() {
            try {
                File f = downloaded();
                boolean dl = f.isFile() && f.length() > 0;
                return new JSONObject()
                        .put("app", installedVersion())
                        .put("build", installedBuild())
                        .put("dashboard", dl ? "downloaded" : "built-in")
                        .put("dashboardDate", dl ? f.lastModified() : 0)
                        .put("lastCheck", Math.max(prefs.getLong("lastDashCheck", 0), prefs.getLong("lastApkCheck", 0)))
                        .toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void checkForUpdates() {
            toast("Checking for updates…");
            scheduleUpdateCheck(true);
        }

        /** Go back to the dashboard built into the app (e.g. if a downloaded one misbehaves). */
        @JavascriptInterface
        public void useBuiltInDashboard() {
            File f = downloaded();
            if (f.exists()) f.delete();
            prefs.edit().remove("etag").remove("lastModified").putLong("lastDashCheck", System.currentTimeMillis()).apply();
            runOnUiThread(() -> {
                web.loadUrl(LOCAL_URL);
                Toast.makeText(MainActivity.this, "Using the dashboard built into the app", Toast.LENGTH_LONG).show();
            });
        }

        @JavascriptInterface
        public void saveFile(String name, String content) {
            String where;
            try {
                byte[] data = content.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                    v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) throw new IOException("could not create the file");
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IOException("could not open the file");
                        out.write(data);
                    }
                    where = "Downloads/" + name;
                } else {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) throw new IOException("no storage available");
                    File f = new File(dir, name);
                    try (OutputStream out = new FileOutputStream(f)) { out.write(data); }
                    where = f.getAbsolutePath();
                }
                toast("Saved to " + where);
            } catch (Exception e) {
                toast("Could not save: " + e.getMessage());
            }
        }
    }
}
