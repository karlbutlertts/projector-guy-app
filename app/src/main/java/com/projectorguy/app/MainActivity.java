package com.projectorguy.app;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;

import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    /**
     * The app loads the live Projector Guy website. The AndroidBridge below is
     * attached to the WebView, so it is available to every page loaded here —
     * including the firmware helper page at <START_URL>/fix.html.
     *
     * To run fully offline instead, change this to:
     *   "file:///android_asset/www/fix.html"
     */
    private static final String START_URL = "https://karlbutlertts.github.io/xbj-apk-store/";

    private static final String TAG = "MainActivity";

    private static final int REQ_STORAGE = 101;

    // Same manifest the store website reads, so both stay in sync on what
    // "latest" means. Matched by packageName, not display name.
    private static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/karlbutlertts/xbj-apk-store/main/apps.json";
    private static final String APK_BASE_URL =
            "https://raw.githubusercontent.com/karlbutlertts/xbj-apk-store/main/apks/";

    private WebView webView;
    private boolean activityResumed;
    private boolean rendererLost;
    private boolean recoveryQueued;
    private int rendererRecoveryAttempts;
    private LocalRemoteServer localRemoteServer;
    private View updateOverlay;
    private TextView updateStatusText;
    private View installHelpOverlay;
    private View installHelpContinueBtn;
    private View installTipOverlay;
    private View installTipContinueBtn;
    private boolean updateCheckStarted = false;

    // Set when installApk() has to send the user to the "install unknown
    // apps" settings screen. onResume() checks this so the install resumes
    // automatically as soon as they come back, instead of leaving them to
    // figure out they need to relaunch the app and redo the whole flow.
    private File pendingUpdateApk = null;
    private boolean awaitingInstallPermission = false;

    // Same idea as pendingUpdateApk, but for a split-APK bundle (see
    // installSplitApks()) — kept as a separate field since the two flows
    // resume into different installers (single ACTION_VIEW vs a
    // PackageInstaller session) once the user comes back from Settings.
    private List<File> pendingUpdateSplitApks = null;

    // Set whenever installTipOverlay is showing, so its Continue button (or
    // onResume(), coming back from the unknown-sources settings screen)
    // knows what to actually launch the installer on. A single-file install
    // is just a one-element list.
    private List<File> pendingInstallApks = null;

    // Set right before handing off to the system installer in
    // launchInstaller(), so onResume() knows we're coming back from that —
    // as opposed to a fresh cold launch, where onResume() fires too but
    // must NOT touch updateOverlay (it's legitimately showing "Checking
    // for updates…" at that point). Acts as a safety net in case
    // hideUpdateOverlay() didn't fully take effect before the installer's
    // activity took over the screen, which could otherwise leave our own
    // popup visible when the user is returned to the app.
    private boolean awaitingInstallerReturn = false;

    // Running pulse animation on installTipContinueBtn, so it's clear which
    // button to press without needing to move the remote/finger first.
    private ObjectAnimator installTipPulseAnimator;

    // Set right before session.commit() in launchMultiInstaller(), so
    // onNewIntent() knows which files to offer for retry if the commit
    // reports back a genuine failure.
    private List<File> currentMultiInstallApks = null;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rendererRecoveryAttempts = savedInstanceState == null ? 0 : savedInstanceState.getInt("rendererRecoveryAttempts", 0);
        if (savedInstanceState != null) {
            awaitingInstallPermission = savedInstanceState.getBoolean("awaitingInstallPermission", false);
            String path = savedInstanceState.getString("pendingInstallFile");
            if (path != null) pendingUpdateApk = new File(path);
            ArrayList<String> paths = savedInstanceState.getStringArrayList("pendingInstallSplits");
            if (paths != null) {
                pendingUpdateSplitApks = new ArrayList<>();
                for (String item : paths) pendingUpdateSplitApks.add(new File(item));
            }
        }
        if(android.os.Build.DEVICE.startsWith("pioneer5")) {
            android.content.SharedPreferences setup=getSharedPreferences("a5_setup",0);
            if(!setup.contains("schema")) {
                boolean upgrading=false;
                try { PackageInfo app=getPackageManager().getPackageInfo(getPackageName(),0);
                    upgrading=!BuildConfig.DEBUG && app.firstInstallTime<app.lastUpdateTime;
                } catch(Exception ignored) {}
                setup.edit().putInt("schema",1).putBoolean("complete",setup.getBoolean("complete",false)||upgrading).commit();
            }
        }
        enableImmersiveMode();
        setContentView(R.layout.activity_main);
        if (!BuildConfig.DEBUG) requestStoragePermissions();

        webView = findViewById(R.id.webView);
        updateOverlay = findViewById(R.id.updateOverlay);
        updateStatusText = findViewById(R.id.updateStatusText);
        installHelpOverlay = findViewById(R.id.installHelpOverlay);
        installHelpContinueBtn = findViewById(R.id.installHelpContinueBtn);
        installHelpContinueBtn.setFocusableInTouchMode(true);
        installHelpContinueBtn.setOnClickListener(v -> goToUnknownSourcesSettings());
        installTipOverlay = findViewById(R.id.installTipOverlay);
        installTipContinueBtn = findViewById(R.id.installTipContinueBtn);
        installTipContinueBtn.setFocusableInTouchMode(true);
        installTipContinueBtn.setOnClickListener(v -> {
            // Disabled immediately so a double-tap can't fire this twice —
            // re-enabled in showInstallTip() next time this screen is shown.
            installTipContinueBtn.setEnabled(false);
            stopInstallTipPulse();
            List<File> apks = pendingInstallApks;
            pendingInstallApks = null;
            installTipOverlay.setVisibility(View.GONE);
            if (apks == null || apks.isEmpty()) return;
            if (apks.size() == 1) {
                launchInstaller(apks.get(0));
            } else {
                launchMultiInstaller(apks);
            }
        });

        // Make sure the WebView can receive D-pad/remote focus and key events
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.requestFocus();

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // The 360 reports 213 dpi for its 1280x720 panel; use the A5's
        // one-CSS-pixel-per-panel-pixel layout only inside this WebView.
        if (Projector360Optimisation.supported(this)) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            webView.setInitialScale(Math.round(100f / getResources().getDisplayMetrics().density));
        }

        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        // The store page changes often and is meant to always be fresh — the
        // default heuristic HTTP cache was serving a build that was one
        // commit behind, so every launch now bypasses the cache entirely.
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setUserAgentString(s.getUserAgentString() + " ProjectorGuyApp/1.0");

        // Expose native bridge to JavaScript as window.AndroidBridge
        AndroidBridge androidBridge = new AndroidBridge(this);
        webView.addJavascriptInterface(androidBridge, "AndroidBridge");

        // Serves the Remote Control page to phones over the LAN — see
        // LocalRemoteServer's class comment for why it can't just point
        // phones at the GitHub-hosted copy of remote.html.
        localRemoteServer = new LocalRemoteServer(this, androidBridge);
        if (!Projector360Optimisation.supported(this)) localRemoteServer.start();

        webView.setWebViewClient(new WebViewClient() {
            private boolean trusted(Uri uri) {
                String path=uri.getPath();
                if("https".equals(uri.getScheme()) && "karlbutlertts.github.io".equals(uri.getHost()) && (uri.getPort()==-1 || uri.getPort()==443))
                    return path!=null && (path.equals("/xbj-apk-store") || path.startsWith("/xbj-apk-store/"));
                return "file".equals(uri.getScheme()) && (uri.getHost()==null || uri.getHost().isEmpty()) && path!=null &&
                    (path.startsWith("/android_asset/www/") || (BuildConfig.DEBUG && path.startsWith("/android_asset/sidebar/")));
            }
            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                if (!Projector360Optimisation.supported(MainActivity.this)) return false;
                Log.w(TAG, "360 renderer closed; crashed=" + detail.didCrash());
                rendererLost = true;
                rendererRecoveryAttempts++;
                if (view.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup) view.getParent()).removeView(view);
                if (webView == view) webView = null;
                view.destroy();
                getWindow().getDecorView().post(MainActivity.this::recoverRendererIfReady);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                rendererRecoveryAttempts = 0;
                if(BuildConfig.A5_SETUP_ENABLED && getIntent().hasExtra("setup_destination")) {
                    openCompletedSetupDestination(getIntent().getStringExtra("setup_destination"));
                }
                if(BuildConfig.A5_SETUP_ENABLED && !getIntent().hasExtra("setup_destination") && !getSharedPreferences(Projector360Optimisation.supported(MainActivity.this)?"360_setup":"a5_setup",0).getBoolean("complete",false)) {
                    try {
                        view.evaluateJavascript(readAll(getAssets().open("setup-routing.js")), null);
                    } catch (IOException e) {
                        Log.w(TAG, "Could not connect projector setup", e);
                    }
                }
                Uri uri = Uri.parse(url);
                if (trusted(uri) && Projector360Optimisation.supported(MainActivity.this)) {
                    try { view.evaluateJavascript(readAll(getAssets().open("360-performance.js")), null); }
                    catch (IOException e) { Log.w(TAG, "Could not apply lightweight 360 graphics", e); }
                    android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
                    String scale = Float.toString(1f / metrics.density);
                    String viewport = "width=" + metrics.widthPixels + ", initial-scale=" + scale
                            + ", maximum-scale=" + scale + ", user-scalable=no, viewport-fit=cover";
                    view.evaluateJavascript("(function(){let m=document.querySelector('meta[name=viewport]');if(m)m.content='" + viewport + "';})()", null);
                }
                if (!trusted(uri) || !isCataloguePage(url)) return;
                try {
                    view.evaluateJavascript(readAll(getAssets().open("projector-sidebar.js")), null);
                    view.evaluateJavascript(readAll(getAssets().open("centred-home.js")), null);
                } catch (IOException e) {
                    Log.w(TAG, "Could not load projector sidebar controls", e);
                }
            }

            @Override public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
                if(trusted(request.getUrl())) return false;
                if(request.isForMainFrame()) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW,request.getUrl())); } catch(Exception ignored) {}
                }
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,String url) {
                Uri uri=Uri.parse(url);
                if(trusted(uri)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW,uri)); } catch(Exception ignored) {}
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient());

        // Let the browser-layer download links work too (non-native fallback)
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
            }
        });

        if (savedInstanceState != null && !savedInstanceState.getBoolean("rendererLost", false)) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(START_URL);
        }

        // Check for updates unconditionally on every cold launch, rather than
        // waiting for the web page to call AndroidBridge.onUnlocked(). That
        // JS-triggered path only fires on a fresh code entry or a returning
        // activation — so an already activated device,
        // running a build from before that returning-session call existed,
        // would never run the check at all and could never update itself.
        // Doing it here instead means every future update reaches every
        // device the moment it's opened, independent of login state or
        // whatever the web page happens to do.
        if (getIntent().hasExtra(PackageInstaller.EXTRA_STATUS)) handleInstallResult(getIntent());
        else if (!BuildConfig.DEBUG) onUserUnlocked();
    }

    /**
     * Hide the status bar and navigation bar so the WebView fills the whole TV
     * screen with no Android chrome. Re-applied whenever the window regains
     * focus, since the system bars can reappear after dialogs/permission prompts.
     */
    private void enableImmersiveMode() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View decorView = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        decorView.setSystemUiVisibility(flags);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enableImmersiveMode();
    }

    private void openCompletedSetupDestination(String destination) {
        if(webView==null)return;
        String route="entertainment".equals(destination)?"setView('entertainment');if(!entertainmentIsUnlocked())openEntOverlay();":"setView('home');";
        webView.evaluateJavascript("(function(){let n=0;let t=setInterval(()=>{if(++n>120){clearInterval(t);return;}if(typeof loadSession==='function'&&loadSession()&&typeof enterShell==='function'){clearInterval(t);document.getElementById('lock').classList.add('hidden');document.getElementById('projectorWelcome')?.classList.add('hidden');saveModel('"+(Projector360Optimisation.supported(this)?"360":"a5pro")+"');enterShell('home');"+route+"}},500)})()",null);
    }

    private static boolean isCataloguePage(String url) {
        if (url == null) return false;
        String path = Uri.parse(url).getPath();
        return "/xbj-apk-store/".equals(path) || "/xbj-apk-store".equals(path)
                || "/xbj-apk-store/index.html".equals(path)
                || "/android_asset/sidebar/index.html".equals(path);
    }

    /** Keep the native scroll fallback for plain pages without catalogue navigation. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN) {
            new ProjectorOptimisation(this).show(android.os.Build.DEVICE.startsWith("pioneer5") ? "a5pro" : "auto");
            return true;
        }
        if (webView != null && !isCataloguePage(webView.getUrl())
                && event.getAction() == KeyEvent.ACTION_DOWN) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    webView.scrollBy(0, 120);
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                    webView.scrollBy(0, -120);
                    break;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void requestStoragePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            requestManageStorage();
        } else {
            ActivityCompat.requestPermissions(this, new String[]{
                    "android.permission.READ_EXTERNAL_STORAGE",
                    "android.permission.WRITE_EXTERNAL_STORAGE"
            }, REQ_STORAGE);
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.R)
    private void requestManageStorage() {
        if (Environment.isExternalStorageManager()) return;

        Intent perApp = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
        perApp.setData(Uri.parse("package:" + getPackageName()));
        if (startActivitySafely(perApp)) return;

        // Some custom/TV firmware (e.g. the projector's stripped-down Settings
        // app) doesn't implement the per-app screen above. Fall back to the
        // generic "all files access" list — and if even that isn't present,
        // just log it and carry on instead of crashing the whole app on launch.
        if (!startActivitySafely(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))) {
            Log.w(TAG, "No Settings screen available to grant MANAGE_EXTERNAL_STORAGE; "
                    + "USB access may be limited on this firmware.");
        }
    }

    /**
     * Starts an activity, swallowing ActivityNotFoundException (and any other
     * failure) so a missing Settings screen on custom firmware never crashes
     * the app at launch. Returns true on success.
     */
    private boolean startActivitySafely(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "startActivity failed for " + intent.getAction() + ": " + e.getMessage());
            return false;
        }
    }

    // ───────────────────────────────────────────────────────────────────────
    //  SELF-UPDATE CHECK
    //
    //  Triggered by AndroidBridge.onUnlocked() once the web page's own
    //  6-digit-code lock screen grants access. Shows updateOverlay on top of
    //  the (already-loaded) WebView while it checks apps.json for a newer
    //  versionCode, then either offers to download+install the update or
    //  dismisses the overlay after a short delay to reveal the app.
    // ───────────────────────────────────────────────────────────────────────

    public void onUserUnlocked() {
        UpdateNotifications.activate(this);

        if (updateCheckStarted) return;
        updateCheckStarted = true;
        updateStatusText.setText("Checking for updates…");
        updateOverlay.setVisibility(View.VISIBLE);
        new Thread(this::checkForUpdate, "update-check").start();
    }

    /**
     * Called from the "Check for Updates" hub tile. Unlike onUserUnlocked(),
     * this deliberately ignores updateCheckStarted — that flag only exists to
     * stop the automatic launch-time check from firing twice, not to block a
     * user who explicitly asks to check again.
     */
    public void runManualUpdateCheck() {
        if (updateOverlay.getVisibility() == View.VISIBLE) return; // already busy
        updateStatusText.setText("Checking for updates…");
        updateOverlay.setVisibility(View.VISIBLE);
        new Thread(this::checkForUpdate, "manual-update-check").start();
    }

    private void checkForUpdate() {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(MANIFEST_URL).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            String body = readAll(conn.getInputStream());
            conn.disconnect();

            JSONArray apps = new JSONArray(body);
            JSONObject match = null;
            for (int i = 0; i < apps.length(); i++) {
                JSONObject o = apps.getJSONObject(i);
                if (getPackageName().equals(o.optString("packageName", null))) {
                    match = o;
                    break;
                }
            }

            int remoteVersionCode = match != null ? match.optInt("versionCode", -1) : -1;
            String apkFile = match != null ? match.optString("file", null) : null;

            if (remoteVersionCode <= 0 || apkFile == null) {
                runOnUiThread(this::finishNoUpdate);
                return;
            }

            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            long localVersionCode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? pi.getLongVersionCode() : pi.versionCode;

            if (remoteVersionCode > localVersionCode) {
                String apkUrl = APK_BASE_URL + apkFile;
                runOnUiThread(() -> promptForUpdate(apkUrl));
            } else {
                runOnUiThread(this::finishNoUpdate);
            }
        } catch (Exception e) {
            Log.w(TAG, "Update check failed: " + e.getMessage());
            runOnUiThread(this::finishNoUpdate);
        }
    }

    private String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }

    /** No update found (or the check failed) — reveal the app after a short delay. */
    private void finishNoUpdate() {
        updateStatusText.setText("You're up to date");
        updateOverlay.postDelayed(this::hideUpdateOverlay, 1200);
    }

    private void hideUpdateOverlay() {
        updateOverlay.setVisibility(View.GONE);
        updateOverlay.post(this::recoverRendererIfReady);
    }

    private void promptForUpdate(String apkUrl) {
        updateStatusText.setText("Update available");
        new AlertDialog.Builder(this)
                .setTitle("Update available")
                .setMessage("A new version of this app is available. Download and install it now?")
                .setCancelable(false)
                .setPositiveButton("Download & Install", (d, w) -> startUpdateDownload(apkUrl))
                .setNegativeButton("Not now", (d, w) -> hideUpdateOverlay())
                .show();
    }

    private void startUpdateDownload(String apkUrl) {
        updateStatusText.setText("Downloading update…");
        new Thread(() -> downloadAndInstall(apkUrl, "update.apk", "update"), "update-download").start();
    }

    // ───────────────────────────────────────────────────────────────────────
    //  IN-APP STORE DOWNLOADS
    //
    //  Called from AndroidBridge.downloadApp() when a user taps an app tile
    //  on the store page. Reuses the same download → FileProvider → installer
    //  pipeline (and the same permission-resume handling) as the self-update
    //  check above, so tapping Download never bounces the user out to the
    //  system browser/Downloads app and back — it all happens in an overlay
    //  on top of the WebView, and lands on the system install prompt directly.
    // ───────────────────────────────────────────────────────────────────────

    /**
     * True while any of the download/install overlays are up — from the
     * moment a download starts through to the tip screen and the actual
     * install. Guards startAppDownload()/startSplitAppDownload() against a
     * duplicate call: once the flow moves on from updateOverlay to
     * installTipOverlay, updateOverlay alone reports GONE, so a stray tap
     * that reaches the WebView underneath (still showing the same app tile
     * behind the overlay) could otherwise kick off a second, overlapping
     * download of the same app — which is exactly what a split-APK install
     * looked like it was doing after tapping Install.
     */
    private boolean installFlowBusy() {
        return updateOverlay.getVisibility() == View.VISIBLE
                || installHelpOverlay.getVisibility() == View.VISIBLE
                || installTipOverlay.getVisibility() == View.VISIBLE;
    }

    public void startAppDownload(String url, String displayName) {
        if (installFlowBusy()) return; // something's already downloading/installing
        String rawSafeName = displayName.replaceAll("[^a-zA-Z0-9.]+", "_");
        final String safeName = rawSafeName.toLowerCase().endsWith(".apk") ? rawSafeName : rawSafeName + ".apk";
        updateStatusText.setText("Downloading " + displayName + "…");
        updateOverlay.setVisibility(View.VISIBLE);
        new Thread(() -> downloadAndInstall(url, safeName, displayName), "app-download").start();
    }

    private void downloadAndInstall(String apkUrl, String cacheFilename, String label) {
        File dir = new File(getCacheDir(), "updates");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, cacheFilename);
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(apkUrl).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            long total = Build.VERSION.SDK_INT >= 24 ? conn.getContentLengthLong() : conn.getContentLength();

            InputStream in = conn.getInputStream();
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[65536];
            long received = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                fos.write(buf, 0, n);
                received += n;
                if (total > 0) {
                    int pct = (int) (received * 100 / total);
                    runOnUiThread(() -> updateStatusText.setText("Downloading " + label + "… " + pct + "%"));
                }
            }
            fos.flush();
            fos.close();
            in.close();

            runOnUiThread(() -> installApk(out));
        } catch (Exception e) {
            Log.w(TAG, "Download failed: " + e.getMessage());
            if (out.exists()) out.delete();
            runOnUiThread(() -> {
                updateStatusText.setText("Download failed");
                updateOverlay.postDelayed(this::hideUpdateOverlay, 1500);
            });
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void installApk(File apkFile) {
        if (!canInstallDownloadedApps()) {
            pendingUpdateApk = apkFile;
            // Explain what's about to happen in our own branding before
            // handing off to Android's own settings screen — that one lists
            // every app on the device with install-unknown-apps access and
            // gives no context, which was confusing buyers. installHelpOverlay's
            // Continue button is what actually fires the Settings intent.
            updateOverlay.setVisibility(View.GONE);
            installHelpOverlay.setVisibility(View.VISIBLE);
            // The WebView held D-pad focus from launch (see onCreate) and
            // nothing ever moved it off, so the remote's OK button kept
            // going to the hidden WebView underneath and Continue couldn't
            // be selected at all. Posting the focus request defers it past
            // the layout pass this now-visible view still needs to run —
            // requesting focus in the same frame as setVisibility(VISIBLE)
            // is unreliable coming from a GONE state.
            installHelpContinueBtn.post(() -> installHelpContinueBtn.requestFocus());
            return;
        }
        launchInstaller(apkFile);
    }

    /**
     * Shown right before every install (new app or update) so the fix for the
     * most common failure — a same-named app already on the projector — is
     * already in front of people. For a single-file install there's no way
     * to detect that failure after the fact, hence showing it up front; for
     * a split-APK install (see launchMultiInstaller()) we actually do get a
     * failure callback, and re-show this same screen when that happens so
     * they can delete the old app and hit Install again.
     */
    private void showInstallTip(File apkFile) {
        List<File> single = new ArrayList<>();
        single.add(apkFile);
        showInstallTip(single);
    }

    private void showInstallTip(List<File> apkFiles) {
        pendingInstallApks = apkFiles;
        updateOverlay.setVisibility(View.GONE);
        installHelpOverlay.setVisibility(View.GONE);
        installTipOverlay.setVisibility(View.VISIBLE);
        installTipContinueBtn.setEnabled(true);
        // Same deferred-focus-request pattern as installHelpContinueBtn — the
        // remote's OK button won't reach a freshly-VISIBLE view until after
        // its layout pass, so requesting focus in the same frame is unreliable.
        installTipContinueBtn.post(() -> installTipContinueBtn.requestFocus());
        startInstallTipPulse();
    }

    /**
     * Gently scales installTipContinueBtn up and down forever, on top of its
     * existing focus ring, so it reads as "press this" at a glance instead of
     * relying on the focus ring alone.
     */
    private void startInstallTipPulse() {
        stopInstallTipPulse();
        installTipPulseAnimator = ObjectAnimator.ofPropertyValuesHolder(installTipContinueBtn,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.08f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.08f));
        installTipPulseAnimator.setDuration(700);
        installTipPulseAnimator.setRepeatMode(ObjectAnimator.REVERSE);
        installTipPulseAnimator.setRepeatCount(ObjectAnimator.INFINITE);
        installTipPulseAnimator.start();
    }

    private void stopInstallTipPulse() {
        if (installTipPulseAnimator != null) {
            installTipPulseAnimator.cancel();
            installTipPulseAnimator = null;
        }
        installTipContinueBtn.setScaleX(1f);
        installTipContinueBtn.setScaleY(1f);
    }

    /** Read both Android permission APIs: some projector firmware reports a stale PM result. */
    private boolean canInstallDownloadedApps() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
        if (getPackageManager().canRequestPackageInstalls()) return true;
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
            return ops != null && ops.checkOpNoThrow("android:request_install_packages",
                    android.os.Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not verify install permission", e);
            return false;
        }
    }

    private void continuePendingInstall() {
        File single = pendingUpdateApk;
        List<File> splits = pendingUpdateSplitApks;
        pendingUpdateApk = null;
        pendingUpdateSplitApks = null;
        installHelpOverlay.setVisibility(View.GONE);
        if (single != null) launchInstaller(single);
        else if (splits != null && !splits.isEmpty()) launchMultiInstaller(splits);
    }

    private void goToUnknownSourcesSettings() {
        // Permission may have changed while our help screen was visible.
        if (canInstallDownloadedApps()) {
            continuePendingInstall();
            return;
        }
        installHelpOverlay.setVisibility(View.GONE);
        updateOverlay.setVisibility(View.VISIBLE);
        updateStatusText.setText("Enable Allow from this source, then press Back on your remote.");
        awaitingInstallPermission = true;
        if (!startActivitySafely(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + getPackageName())))) {
            awaitingInstallPermission = false;
            updateOverlay.setVisibility(View.GONE);
            installHelpOverlay.setVisibility(View.VISIBLE);
            installHelpContinueBtn.post(() -> installHelpContinueBtn.requestFocus());
        }
    }

    private void launchInstaller(File apkFile) {
        pendingUpdateApk = null;
        Uri apkUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apkFile);
        Intent installIntent = new Intent(Intent.ACTION_VIEW);
        installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
        installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);

        if (!startActivitySafely(installIntent)) {
            updateStatusText.setText("Couldn't open the installer on this device.");
            updateOverlay.postDelayed(this::hideUpdateOverlay, 2000);
            return;
        }
        awaitingInstallerReturn = true;
        hideUpdateOverlay();
    }

    // ───────────────────────────────────────────────────────────────────────
    //  SPLIT-APK STORE DOWNLOADS
    //
    //  Called from AndroidBridge.downloadAppSplits() for an app that ships as
    //  a base APK plus arch/locale/density splits instead of one file. A lone
    //  split isn't installable by itself — Android only accepts them together
    //  in one atomic PackageInstaller session — so unlike the single-file
    //  path above, these all get downloaded first, then installed as a unit.
    // ───────────────────────────────────────────────────────────────────────

    public void startSplitAppDownload(String urlsJson, String displayName) {
        if (installFlowBusy()) return; // something's already downloading/installing
        updateStatusText.setText("Downloading " + displayName + "…");
        updateOverlay.setVisibility(View.VISIBLE);
        new Thread(() -> downloadAndInstallSplits(urlsJson, displayName), "app-download-splits").start();
    }

    private void downloadAndInstallSplits(String urlsJson, String label) {
        List<String> urls = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(urlsJson);
            for (int i = 0; i < arr.length(); i++) urls.add(arr.getString(i));
        } catch (Exception e) {
            Log.w(TAG, "Bad split URL list for " + label + ": " + e.getMessage());
            runOnUiThread(() -> {
                updateStatusText.setText("Download failed");
                updateOverlay.postDelayed(this::hideUpdateOverlay, 1500);
            });
            return;
        }

        File dir = new File(getCacheDir(), "updates/splits");
        if (!dir.exists()) dir.mkdirs();
        List<File> outFiles = new ArrayList<>();
        try {
            for (int i = 0; i < urls.size(); i++) {
                String url = urls.get(i);
                String name = new File(Uri.parse(url).getPath()).getName();
                if (name.isEmpty()) name = "split_" + i + ".apk";
                File out = new File(dir, name);
                downloadOneSplitFile(url, out, i + 1, urls.size(), label);
                outFiles.add(out);
            }
            runOnUiThread(() -> installSplitApks(outFiles));
        } catch (Exception e) {
            Log.w(TAG, "Split download failed for " + label + ": " + e.getMessage());
            for (File f : outFiles) if (f.exists()) f.delete();
            runOnUiThread(() -> {
                updateStatusText.setText("Download failed");
                updateOverlay.postDelayed(this::hideUpdateOverlay, 1500);
            });
        }
    }

    private void downloadOneSplitFile(String apkUrl, File out, int index, int total, String label) throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(apkUrl).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            long size = Build.VERSION.SDK_INT >= 24 ? conn.getContentLengthLong() : conn.getContentLength();

            InputStream in = conn.getInputStream();
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[65536];
            long received = 0;
            int lastProgress = -1;
            int n;
            while ((n = in.read(buf)) != -1) {
                fos.write(buf, 0, n);
                received += n;
                if (size > 0) {
                    int pct = (int) (received * 100 / size);
                    int progress = ((index - 1) * 100 + pct) / total;
                    if (progress != lastProgress) {
                        lastProgress = progress;
                        runOnUiThread(() -> updateStatusText.setText(
                                "Downloading " + label + "… " + progress + "%"));
                    }
                }
            }
            fos.flush();
            fos.close();
            in.close();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void installSplitApks(List<File> apkFiles) {
        if (!canInstallDownloadedApps()) {
            pendingUpdateSplitApks = apkFiles;
            updateOverlay.setVisibility(View.GONE);
            installHelpOverlay.setVisibility(View.VISIBLE);
            installHelpContinueBtn.post(() -> installHelpContinueBtn.requestFocus());
            return;
        }
        launchMultiInstaller(apkFiles);
    }

    /**
     * Installs a base APK + splits together in one atomic PackageInstaller
     * session — the only way Android will accept a lone split at all. Unlike
     * the single-file ACTION_VIEW path, committing a session DOES report back
     * whether it actually succeeded (see onNewIntent()), so a genuine failure
     * re-shows installTipOverlay with the same files ready to retry, rather
     * than just hoping the up-front tip was enough.
     */
    private void launchMultiInstaller(List<File> apkFiles) {
        currentMultiInstallApks = apkFiles;
        org.json.JSONArray savedFiles = new org.json.JSONArray();
        for (File file : apkFiles) savedFiles.put(file.getAbsolutePath());
        getSharedPreferences("installer", 0).edit().putString("pendingSplits", savedFiles.toString()).commit();
        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            long totalBytes = 0;
            for (File apk : apkFiles) totalBytes += apk.length();
            params.setSize(totalBytes);
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            int sessionId = installer.createSession(params);
            PackageInstaller.Session session = installer.openSession(sessionId);
            try {
                for (File apk : apkFiles) {
                    try (InputStream in = new FileInputStream(apk);
                         OutputStream out = session.openWrite(apk.getName(), 0, apk.length())) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                        session.fsync(out);
                    }
                }

                Intent callbackIntent = new Intent(this, InstallResultReceiver.class);
                int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) piFlags |= PendingIntent.FLAG_MUTABLE;
                PendingIntent pendingIntent = PendingIntent.getBroadcast(this, sessionId, callbackIntent, piFlags);

                updateStatusText.setText("Installing…");
                updateOverlay.setVisibility(View.VISIBLE);
                session.commit(pendingIntent.getIntentSender());
            } finally {
                session.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Multi-APK install session failed: " + e.getMessage());
            hideUpdateOverlay();
            showInstallTip(apkFiles);
        }
    }

    /**
     * PackageInstaller reports a committed session's outcome by relaunching
     * the PendingIntent passed to session.commit() — for a getActivity()
     * PendingIntent targeting this (singleTask) activity, that means a call
     * here rather than a fresh onCreate(). STATUS_PENDING_USER_ACTION carries
     * the system's own install-confirmation screen to show; anything else is
     * the final result.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInstallResult(intent);
        if(intent.getBooleanExtra("update_notification",false)&&updateCheckStarted)runManualUpdateCheck();
        if(BuildConfig.A5_SETUP_ENABLED && !intent.hasExtra(PackageInstaller.EXTRA_STATUS)
                && getSharedPreferences("a5_setup",0).getBoolean("complete",false)) {
            if(webView!=null && isCataloguePage(webView.getUrl())) openCompletedSetupDestination(intent.getStringExtra("setup_destination"));
            else if(webView!=null) webView.loadUrl(START_URL);
        }
    }

    private void handleInstallResult(Intent intent) {
        if (intent == null || !intent.hasExtra(PackageInstaller.EXTRA_STATUS)) return;

        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmIntent = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmIntent != null) {
                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivitySafely(confirmIntent);
            }
            return;
        }

        if (status == PackageInstaller.STATUS_SUCCESS) {
            currentMultiInstallApks = null;
            getSharedPreferences("installer", 0).edit().remove("pendingSplits").apply();
            updateStatusText.setText("Installed");
            updateOverlay.setVisibility(View.VISIBLE);
            updateOverlay.postDelayed(this::hideUpdateOverlay, 1500);
            return;
        }

        Log.w(TAG, "Split install failed (status=" + status + "): " + message);
        final List<File> retryApks = recoverPendingSplits();
        currentMultiInstallApks = null;
        hideUpdateOverlay();
        String detail = message == null ? "Android did not complete the installation." : message;
        android.app.AlertDialog.Builder dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Installation did not complete")
                .setMessage(detail + "\n\nYour downloaded files are kept. A signature conflict may require uninstalling the existing app; other failures do not.")
                .setNegativeButton("Close", null);
        if (retryApks != null) dialog.setPositiveButton("Retry", (d, w) -> launchMultiInstaller(retryApks));
        if (retryApks != null && (android.os.Build.DEVICE.equals("pioneer5_sdp_lr") || android.os.Build.DEVICE.equals("uiw4068pxm"))) {
            dialog.setNeutralButton("Projector install", (d, w) -> new android.app.AlertDialog.Builder(this)
                    .setTitle("Install using projector connection")
                    .setMessage("This installs the original signed APK files together. It requires debugging to be enabled and your approval of Projector Guy's connection. Existing app data is kept.")
                    .setPositiveButton("Install", (x, y) -> {
                        updateStatusText.setText("Installing using projector connection…");
                        updateOverlay.setVisibility(View.VISIBLE);
                        ProjectorSplitInstaller.install(this, retryApks, messageText -> {
                            hideUpdateOverlay();
                            new android.app.AlertDialog.Builder(this).setMessage(messageText).setPositiveButton("OK", null).show();
                        });
                    }).setNegativeButton("Cancel", null).show());
        }
        dialog.show();
    }

    private List<File> recoverPendingSplits() {
        if (currentMultiInstallApks != null) return currentMultiInstallApks;
        List<File> files = new ArrayList<>();
        try {
            String root = new File(getCacheDir(), "updates/splits").getCanonicalPath() + "/";
            org.json.JSONArray saved = new org.json.JSONArray(getSharedPreferences("installer", 0).getString("pendingSplits", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                File file = new File(saved.getString(i));
                if (!file.getCanonicalPath().startsWith(root) || !file.isFile()) return null;
                files.add(file);
            }
        } catch (Exception e) { return null; }
        return files.isEmpty() ? null : files;
    }

    private void recoverRendererIfReady() {
        if (!rendererLost || !activityResumed || recoveryQueued || isFinishing() || isDestroyed()
                || awaitingInstallerReturn || awaitingInstallPermission || installFlowBusy()) return;
        recoveryQueued = true;
        if (rendererRecoveryAttempts > 2) {
            new AlertDialog.Builder(this).setTitle("Reopen the app screen")
                    .setMessage("Android closed the screen to free memory. Your activation and settings are saved.")
                    .setPositiveButton("Try again", (d, w) -> { rendererRecoveryAttempts = 0; recreate(); })
                    .setNegativeButton("Close", (d, w) -> finish()).setCancelable(false).show();
        } else recreate();
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        if (webView != null && Projector360Optimisation.supported(this)) {
            webView.evaluateJavascript("document.documentElement.classList.add('pg-360-background')", null);
            webView.onPause();
        }
        // Do not pause global WebView timers: setup and native installation must keep running.
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        activityResumed = false;
        if (webView != null && Projector360Optimisation.supported(this)) {
            if (webView.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup) webView.getParent()).removeView(webView);
            webView.destroy();
            webView = null;
        }
        if (localRemoteServer != null) localRemoteServer.stop();
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        if (webView != null && Projector360Optimisation.supported(this)) {
            webView.onResume();
            webView.evaluateJavascript("document.documentElement.classList.remove('pg-360-background')", null);
        }
        Projector360Display.afterInstall(this);
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false;
            // Give firmware a frame to refresh its permission state after Settings closes.
            installHelpContinueBtn.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (canInstallDownloadedApps()) continuePendingInstall();
                else {
                    updateOverlay.setVisibility(View.GONE);
                    installHelpOverlay.setVisibility(View.VISIBLE);
                    installHelpContinueBtn.post(() -> installHelpContinueBtn.requestFocus());
                }
            }, 300);
        } else if (awaitingInstallerReturn) {
            // Back from the system installer with nothing left pending —
            // make sure no popup of ours is still showing over the store
            // page, in case hideUpdateOverlay() didn't fully render before
            // the installer's activity took over the screen.
            awaitingInstallerReturn = false;
            hideUpdateOverlay();
        }
        recoverRendererIfReady();
    }

    @Override
    public void onBackPressed() {
        if (installHelpOverlay != null && installHelpOverlay.getVisibility() == View.VISIBLE) {
            // Cancel the install rather than closing the whole app — this is
            // exactly the screen where someone's likely to reach for Back.
            installHelpOverlay.setVisibility(View.GONE);
            pendingUpdateApk = null;
            pendingUpdateSplitApks = null;
            hideUpdateOverlay();
        } else if (installTipOverlay != null && installTipOverlay.getVisibility() == View.VISIBLE) {
            installTipOverlay.setVisibility(View.GONE);
            stopInstallTipPulse();
            pendingInstallApks = null;
            hideUpdateOverlay();
        } else if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            if((android.os.Build.DEVICE.startsWith("pioneer5") || Projector360Optimisation.supported(this)) && getSharedPreferences("projector_optimisation",0).getBoolean("close_apps_on_exit",false)) {
                new Thread(() -> {try(ProjectorCare care=new ProjectorCare(getApplicationContext())) {care.freeRam();}catch(Exception e){Log.w(TAG,"Exit cleanup could not complete",e);}},"ExitCleanup").start();
            }
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
        outState.putBoolean("rendererLost", rendererLost);
        outState.putInt("rendererRecoveryAttempts", rendererRecoveryAttempts);
        outState.putBoolean("awaitingInstallPermission", awaitingInstallPermission);
        if (pendingUpdateApk != null) outState.putString("pendingInstallFile", pendingUpdateApk.getAbsolutePath());
        if (pendingUpdateSplitApks != null) {
            ArrayList<String> paths = new ArrayList<>();
            for (File file : pendingUpdateSplitApks) paths.add(file.getAbsolutePath());
            outState.putStringArrayList("pendingInstallSplits", paths);
        }
    }
}
