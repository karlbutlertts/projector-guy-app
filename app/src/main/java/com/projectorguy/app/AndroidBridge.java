package com.projectorguy.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native bridge exposed to the WebView as window.AndroidBridge.
 *
 * Handles USB detection, formatting, and streaming firmware files straight to
 * the USB drive so the fix.html page can automate the whole process.
 *
 * IMPORTANT: formatUsbFat32() shells out to umount / mkfs.fat / mount. Those
 * commands only succeed if the app runs with root or system/platform privileges.
 * On a normal installed APK they will fail and the method returns false.
 */
public class AndroidBridge {

    private static final String TAG = "AndroidBridge";

    private final Context context;
    private ProjectorOptimisation optimisation;

    @JavascriptInterface
    public void showUpdateNotifications() {
      if(!(context instanceof android.app.Activity))return;
      android.app.Activity a=(android.app.Activity)context;
      a.runOnUiThread(()->{
        android.widget.LinearLayout panel=new android.widget.LinearLayout(a);panel.setOrientation(1);panel.setPadding(32,24,32,24);
        android.widget.TextView text=new android.widget.TextView(a);text.setText("Checks installed apps and Projector Guy about every six hours while connected, and after reboot. Alerts appear only on your Home screen and wait while another app is open. Installation stays under your control.");text.setTextSize(18);panel.addView(text);
        android.widget.Switch toggle=new android.widget.Switch(a);toggle.setText("Background update notifications");toggle.setTextSize(20);toggle.setPadding(0,24,0,24);toggle.setChecked(UpdateNotifications.prefs(a).getBoolean("enabled",true));panel.addView(toggle);
        toggle.setOnCheckedChangeListener((v,on)->{UpdateNotifications.setEnabled(a,on);});
        if(!LauncherUpdateSetup.enabled(a)){android.widget.Button setup=new android.widget.Button(a);setup.setText("Finish Home-screen alert setup");panel.addView(setup);setup.setOnClickListener(v->a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));}
        android.widget.Button bannerButton=new android.widget.Button(a);bannerButton.setText(UpdateBanner.allowed(a)?"On-screen banner allowed":"Allow on-screen update banner");panel.addView(bannerButton);bannerButton.setOnClickListener(v->{try{a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,android.net.Uri.parse("package:"+a.getPackageName())));}catch(Exception ignored){}});
        new android.app.AlertDialog.Builder(a).setTitle("Update notifications").setView(panel).setPositiveButton("Done",null).show();
      });
    }

    @JavascriptInterface
    public void startA5Setup(String username) {
        if(!BuildConfig.A5_SETUP_ENABLED || !Build.DEVICE.startsWith("pioneer5") || !(context instanceof android.app.Activity) || context.getSharedPreferences("a5_setup",0).getBoolean("complete",false))return;
        android.app.Activity a=(android.app.Activity)context;
        a.runOnUiThread(()->{a.startActivity(new Intent(a,A5SetupActivity.class).putExtra("setup_username",username).putExtra("setup_after_selection",true));a.finish();});
    }
    @JavascriptInterface public boolean has360Optimisation(){return Projector360Optimisation.supported(context);}
    @JavascriptInterface public void start360Setup(String username){open360Setup(username,false);}
    @JavascriptInterface public void restart360Setup(String username){open360Setup(username,true);}
    private void open360Setup(String username,boolean restart){
      if(!has360Optimisation() || !(context instanceof android.app.Activity) || (!restart&&context.getSharedPreferences("360_setup",0).getBoolean("complete",false)))return;
      android.app.Activity a=(android.app.Activity)context;
      a.runOnUiThread(()->{a.startActivity(new Intent(a,A5SetupActivity.class).putExtra("setup_username",username).putExtra("setup_after_selection",true).putExtra("setup_restart",restart));a.finish();});
    }
    @JavascriptInterface
    public boolean canRestartA5Setup() {
        return BuildConfig.A5_SETUP_ENABLED && Build.DEVICE.startsWith("pioneer5");
    }

    @JavascriptInterface
    public void restartA5Setup(String username) {
        if (!canRestartA5Setup() || !(context instanceof android.app.Activity)) return;
        android.app.Activity a = (android.app.Activity) context;
        a.runOnUiThread(() -> {
            a.startActivity(new Intent(a, A5SetupActivity.class)
                    .putExtra("setup_username", username)
                    .putExtra("setup_after_selection", true)
                    .putExtra("setup_restart", true));
            a.finish();
        });
    }

    @JavascriptInterface
    public boolean hasNavigationSoundControl() {
        return android.os.Build.DEVICE.startsWith("pioneer5");
    }

    @JavascriptInterface
    public void showProjectorOptimisation(String model) {
        if (context instanceof android.app.Activity) {
            android.app.Activity a=(android.app.Activity)context;
            a.runOnUiThread(() -> {
                if (optimisation == null) optimisation=new ProjectorOptimisation(a);
                optimisation.show(model);
            });
        }
    }

    @JavascriptInterface
    public boolean openProjectorCare() {
        if (!(context instanceof android.app.Activity)) return false;
        android.app.Activity a=(android.app.Activity)context;
        a.runOnUiThread(()->a.startActivity(new Intent(a,ProjectorCareActivity.class)));
        return true;
    }

    @JavascriptInterface
    public boolean openNetworkSpeedChecker() {
        if (!(context instanceof android.app.Activity)) return false;
        android.app.Activity a=(android.app.Activity)context;
        a.runOnUiThread(()->a.startActivity(new Intent(a,NetworkSpeedActivity.class)));
        return true;
    }

    @JavascriptInterface
    public boolean hasFactoryTranslation() {try{context.getPackageManager().getPackageInfo("com.newlink.factorymenu",0);return true;}catch(Exception e){return false;}}
    @JavascriptInterface
    public boolean openFactoryTranslation() {
        if (!(context instanceof android.app.Activity)) return false;
        android.app.Activity a=(android.app.Activity)context;
        a.runOnUiThread(()->a.startActivity(new Intent(a,FactoryTranslationActivity.class)));
        return true;
    }

    // Shared streaming write sessions (used by both uota and root writers)
    private final ConcurrentHashMap<String, FileOutputStream> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, File> sessionFiles = new ConcurrentHashMap<>();

    // Native download jobs: token -> [received, total, state]  (state 0=downloading,1=done,2=error)
    private final ConcurrentHashMap<String, long[]> downloads = new ConcurrentHashMap<>();

    public AndroidBridge(Context context) {
        this.context = context;
    }

    // ───────────────────────────────────────────────────────────────────────
    //  ACCESS-CODE UNLOCK NOTIFICATION
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Called by the web page once its own 6-digit-code lock screen grants
     * access (fresh code entry, or an already-valid saved session). Triggers
     * the native "check for app update" splash. JavascriptInterface callbacks
     * run on a WebView worker thread, not the UI thread, so hop over before
     * touching any views.
     */
    @JavascriptInterface
    public void onUnlocked() {
        FactoryTranslationSetup.ensureDefault(context);
        if (context instanceof MainActivity) {
            ((MainActivity) context).runOnUiThread(((MainActivity) context)::onUserUnlocked);
        }
    }

    /**
     * Called by the "Check for Updates" hub tile so a user can re-check on
     * demand, instead of only ever checking once automatically at launch.
     */
    @JavascriptInterface
    public void checkForUpdates() {
        if (context instanceof MainActivity) {
            ((MainActivity) context).runOnUiThread(((MainActivity) context)::runManualUpdateCheck);
        }
    }

    // ───────────────────────────────────────────────────────────────────────
    //  IN-APP STORE DOWNLOADS
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Called by the store page when a user taps an app tile's Download
     * button. Downloads the APK and hands it straight to the system
     * installer without ever leaving the app for the browser/Downloads app.
     */
    @JavascriptInterface
    public void downloadApp(String url, String displayName) {
        if (context instanceof MainActivity) {
            MainActivity activity = (MainActivity) context;
            activity.runOnUiThread(() -> activity.startAppDownload(url, displayName));
        }
    }

    /**
     * Called by the store page for apps that ship as a split APK bundle
     * (base + arch/locale/density splits) instead of one file — urlsJson is
     * a JSON array of download URLs, e.g. ["…/base.apk","…/split_en.apk"].
     * Downloads all of them, then installs them together in a single atomic
     * PackageInstaller session rather than one-by-one — a standalone split
     * APK isn't installable on its own outside of that session.
     */
    @JavascriptInterface
    public void downloadAppSplits(String urlsJson, String displayName) {
        if (context instanceof MainActivity) {
            MainActivity activity = (MainActivity) context;
            activity.runOnUiThread(() -> activity.startSplitAppDownload(urlsJson, displayName));
        }
    }

    // ───────────────────────────────────────────────────────────────────────
    //  USB DETECTION
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Finds the mount point of the first removable USB drive, or null.
     * Reads /proc/mounts and picks a removable vfat/exfat/ntfs/fuse mount that
     * is not internal/emulated storage.
     */
    private String findUsbPath() {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/mounts"));
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.split(" ");
                if (p.length < 3) continue;
                String dev = p[0];
                String mp = p[1];
                String fs = p[2];

                if (mp.contains("emulated") || mp.equals("/") || mp.startsWith("/system")
                        || mp.startsWith("/vendor") || mp.startsWith("/data")) {
                    continue;
                }

                boolean usbish = mp.startsWith("/storage/")
                        || mp.startsWith("/mnt/usb")
                        || mp.startsWith("/mnt/media")
                        || mp.toLowerCase().contains("usb");

                boolean fsOk = fs.equals("vfat") || fs.equals("exfat")
                        || fs.equals("ntfs") || fs.startsWith("fuse");

                boolean devOk = dev.startsWith("/dev/")
                        || dev.startsWith("/dev/block")
                        || dev.contains("fuse");

                if (usbish && fsOk && devOk) {
                    File f = new File(mp);
                    if (f.exists() && f.canRead()) {
                        return mp;
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "findUsbPath failed: " + e.getMessage());
        } finally {
            if (br != null) try { br.close(); } catch (IOException ignored) {}
        }
        return null;
    }

    @JavascriptInterface
    public String getUsbPath() {
        return findUsbPath();
    }

    @JavascriptInterface
    public boolean isUsbMounted() {
        return findUsbPath() != null;
    }

    /**
     * Ensures a "uota" folder exists at the USB root and returns its absolute
     * path, or null on failure.
     */
    @JavascriptInterface
    public String ensureUotaFolder() {
        String usbPath = findUsbPath();
        if (usbPath == null) return null;
        File uota = new File(usbPath, "uota");
        if (!uota.exists() && !uota.mkdirs()) {
            Log.e(TAG, "Could not create uota folder");
            return null;
        }
        return uota.getAbsolutePath();
    }

    // ───────────────────────────────────────────────────────────────────────
    //  STREAMING WRITE SESSIONS
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Opens a streaming write session into the USB /uota folder.
     */
    @JavascriptInterface
    public String openWriteSession(String filename) {
        String uota = ensureUotaFolder();
        if (uota == null) return null;
        return openSessionInto(new File(uota), filename);
    }

    /**
     * Opens a streaming write session directly into the USB ROOT (no subfolder).
     */
    @JavascriptInterface
    public String openWriteSessionRoot(String filename) {
        String usbPath = findUsbPath();
        if (usbPath == null) return null;
        return openSessionInto(new File(usbPath), filename);
    }

    private String openSessionInto(File dir, String filename) {
        String safeName = new File(filename).getName();
        if (safeName.isEmpty()) return null;
        File out = new File(dir, safeName);
        if (out.exists()) out.delete();
        try {
            FileOutputStream fos = new FileOutputStream(out);
            String token = UUID.randomUUID().toString();
            sessions.put(token, fos);
            sessionFiles.put(token, out);
            Log.d(TAG, "Opened session → " + out.getAbsolutePath());
            return token;
        } catch (IOException e) {
            Log.e(TAG, "openSession failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Appends a base64-encoded chunk to an open session.
     */
    @JavascriptInterface
    public boolean appendChunk(String token, String base64Chunk) {
        FileOutputStream fos = sessions.get(token);
        if (fos == null) return false;
        try {
            byte[] data = Base64.decode(base64Chunk, Base64.DEFAULT);
            fos.write(data);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "appendChunk failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Flushes and closes a write session. Returns true on success.
     */
    @JavascriptInterface
    public boolean closeWriteSession(String token) {
        FileOutputStream fos = sessions.remove(token);
        File f = sessionFiles.remove(token);
        if (fos == null) return false;
        try {
            fos.flush();
            fos.getFD().sync();
            fos.close();
            Log.d(TAG, "Closed session → " + (f != null ? f.getAbsolutePath() : "?"));
            return true;
        } catch (IOException e) {
            Log.e(TAG, "closeWriteSession failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Aborts a write session and deletes the partial file.
     */
    @JavascriptInterface
    public boolean abortWriteSession(String token) {
        FileOutputStream fos = sessions.remove(token);
        File f = sessionFiles.remove(token);
        try {
            if (fos != null) fos.close();
        } catch (IOException ignored) {
        }
        if (f != null && f.exists()) f.delete();
        return true;
    }

    // ───────────────────────────────────────────────────────────────────────
    //  USB INFO / FORMATTING / CLEANUP
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Returns the current filesystem type of the USB drive (e.g. "vfat",
     * "exfat", "ntfs"). Returns null if unknown or not mounted.
     */
    @JavascriptInterface
    public String getUsbFilesystem() {
        String usbPath = findUsbPath();
        if (usbPath == null) return null;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/mounts"));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split(" ");
                if (parts.length >= 3 && parts[1].equals(usbPath)) {
                    return parts[2];
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "getUsbFilesystem failed: " + e.getMessage());
        } finally {
            if (br != null) try { br.close(); } catch (IOException ignored) {}
        }
        return null;
    }

    /**
     * Returns total and free space on USB in bytes as "total,free".
     * e.g. "8053063680,7932215296"
     */
    @JavascriptInterface
    public String getUsbSpaceInfo() {
        String usbPath = findUsbPath();
        if (usbPath == null) return null;
        try {
            android.os.StatFs stat = new android.os.StatFs(usbPath);
            long total = stat.getTotalBytes();
            long free = stat.getAvailableBytes();
            return total + "," + free;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Gets the block device path for a given mount point by reading /proc/mounts.
     */
    private String getBlockDeviceForPath(String mountPath) {
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader("/proc/mounts"));
            String line;
            while ((line = br.readLine()) != null) {
                String[] parts = line.split(" ");
                if (parts.length >= 2 && parts[1].equals(mountPath)) {
                    return parts[0]; // e.g. /dev/block/sda1
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "getBlockDeviceForPath failed: " + e.getMessage());
        } finally {
            if (br != null) try { br.close(); } catch (IOException ignored) {}
        }
        return null;
    }

    /**
     * Many USB sticks (exFAT/NTFS) are mounted via a FUSE passthrough on this
     * firmware, so /proc/mounts reports the source as "/dev/fuse" — not the
     * real partition. Scan /dev/block for typical USB mass-storage partitions
     * (sdXN, as opposed to the internal mmcblk0 eMMC) so we can format the
     * actual device instead of the fuse pseudo-device.
     */
    private String findUsbBlockDeviceFallback() {
        File blockDir = new File("/dev/block");
        File[] files = blockDir.listFiles();
        if (files == null) return null;
        // Prefer numbered partitions (sda1, sdb1...) over the whole-disk node
        for (File f : files) {
            if (f.getName().matches("sd[a-z][0-9]+")) return f.getAbsolutePath();
        }
        for (File f : files) {
            if (f.getName().matches("sd[a-z]")) return f.getAbsolutePath();
        }
        return null;
    }

    /**
     * Runs a shell command as root, waits for it to finish and returns its
     * exit code, or -1 if "su" itself couldn't be executed.
     *
     * This firmware's /system/xbin/su is a minimal toybox-style binary —
     * "su [WHO [COMMAND...]]", not the SuperSU/Magisk "su -c COMMAND" form —
     * so "su -c command" fails outright ("invalid uid/gid '-c'"). Confirmed
     * against a real device (pioneer5_sdp_lr) that "su root sh -c command"
     * is what this su actually accepts.
     */
    private int runAsRoot(String command) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "root", "sh", "-c", command});
            return p.waitFor();
        } catch (Exception e) {
            Log.e(TAG, "runAsRoot failed (" + command + "): " + e.getMessage());
            return -1;
        }
    }

    /**
     * Formats the mounted USB drive to FAT32. Uses mkfs.fat (falls back to
     * newfs_msdos), running as root via runAsRoot() since this firmware
     * exposes a working su binary over adb/shell. Falls back to running the
     * commands unprivileged if su is unavailable. Returns true on success,
     * false on failure. WIPES ALL DATA on the drive.
     */
    @JavascriptInterface
    public boolean formatUsbFat32() {
        String usbPath = findUsbPath();
        if (usbPath == null) return false;
        try {
            String blockDevice = getBlockDeviceForPath(usbPath);
            // /dev/fuse is a passthrough, not a real partition we can format
            if (blockDevice == null || blockDevice.contains("fuse")) {
                String fallback = findUsbBlockDeviceFallback();
                if (fallback != null) blockDevice = fallback;
            }
            if (blockDevice == null) return false;

            // Unmount (root first, falls back to unprivileged)
            if (runAsRoot("umount " + usbPath) != 0) {
                Process unmount = Runtime.getRuntime().exec(new String[]{"umount", usbPath});
                unmount.waitFor();
            }

            // Format to FAT32 — try root first
            int result = runAsRoot("mkfs.fat -F 32 -I " + blockDevice);
            if (result != 0) result = runAsRoot("newfs_msdos -F 32 " + blockDevice);
            if (result != 0) {
                // su unavailable or failed — try unprivileged as a last resort
                Process format = Runtime.getRuntime().exec(
                        new String[]{"mkfs.fat", "-F", "32", "-I", blockDevice}
                );
                result = format.waitFor();
                if (result != 0) {
                    format = Runtime.getRuntime().exec(
                            new String[]{"newfs_msdos", "-F", "32", blockDevice}
                    );
                    result = format.waitFor();
                }
            }

            // Remount
            Thread.sleep(1000);
            if (runAsRoot("mount -t vfat " + blockDevice + " " + usbPath) != 0) {
                Process mount = Runtime.getRuntime().exec(
                        new String[]{"mount", "-t", "vfat", blockDevice, usbPath}
                );
                mount.waitFor();
            }

            return result == 0;
        } catch (Exception e) {
            Log.e(TAG, "formatUsbFat32 failed: " + e.getMessage());
            return false;
        }
    }

    // ───────────────────────────────────────────────────────────────────────
    //  NATIVE DOWNLOAD → USB  (no CORS, handles big files + Drive confirm page)
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Starts a background download of a URL straight onto the USB root.
     * Returns a token to poll with getDownloadProgress(), or null on failure.
     * Runs server-side over HttpURLConnection, so it is NOT subject to browser
     * CORS and copes with files of any size (e.g. the ~1 GB DY image).
     */
    @JavascriptInterface
    public String startDownloadToUsb(final String url, final String filename) {
        final String usbPath = findUsbPath();
        if (usbPath == null) return null;
        final String safeName = new File(filename).getName();
        if (safeName.isEmpty()) return null;

        final String token = UUID.randomUUID().toString();
        downloads.put(token, new long[]{0, -1, 0});
        final File out = new File(usbPath, safeName);

        new Thread(new Runnable() {
            @Override public void run() { doDownload(token, url, out); }
        }, "dl-" + safeName).start();

        return token;
    }

    /**
     * Returns "received,total,state" for a download token (state 0=downloading,
     * 1=done, 2=error). total is -1 until known. Returns null for bad token.
     */
    @JavascriptInterface
    public String getDownloadProgress(String token) {
        long[] p = downloads.get(token);
        if (p == null) return null;
        return p[0] + "," + p[1] + "," + p[2];
    }

    private void doDownload(String token, String urlStr, File out) {
        long[] prog = downloads.get(token);
        HttpURLConnection conn = null;
        try {
            if (out.exists()) out.delete();

            CookieManager cm = new CookieManager();
            cm.setCookiePolicy(CookiePolicy.ACCEPT_ALL);
            CookieHandler.setDefault(cm);

            String id = extractParam(urlStr, "id");
            conn = openFollowing(urlStr);

            // Google Drive may return an HTML "can't scan for viruses" warning page
            String ct = conn.getContentType();
            if (ct != null && ct.toLowerCase().contains("text/html")) {
                String body = readAll(conn.getInputStream());
                conn.disconnect();
                String confirm = firstMatch(body, "confirm=([0-9A-Za-z_-]+)");
                String uuid = firstMatch(body, "name=\"uuid\"\\s+value=\"([^\"]+)\"");
                StringBuilder u = new StringBuilder("https://drive.usercontent.google.com/download?export=download");
                if (id != null) u.append("&id=").append(id);
                u.append("&confirm=").append(confirm != null ? confirm : "t");
                if (uuid != null) u.append("&uuid=").append(uuid);
                conn = openFollowing(u.toString());
            }

            long total = Build.VERSION.SDK_INT >= 24 ? conn.getContentLengthLong() : conn.getContentLength();
            prog[1] = total;

            InputStream in = conn.getInputStream();
            FileOutputStream fos = new FileOutputStream(out);
            byte[] buf = new byte[262144]; // 256 KB
            long received = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                if (findUsbPath() == null) throw new IOException("USB removed");
                fos.write(buf, 0, n);
                received += n;
                prog[0] = received;
            }
            fos.flush();
            fos.getFD().sync();
            fos.close();
            in.close();

            prog[2] = 1; // done
            Log.d(TAG, "Downloaded " + out.getName() + " (" + received + " bytes)");
        } catch (Exception e) {
            prog[2] = 2; // error
            if (out.exists()) out.delete();
            Log.e(TAG, "doDownload failed: " + e.getMessage());
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private HttpURLConnection openFollowing(String urlStr) throws IOException {
        String current = urlStr;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(30000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 ProjectorGuyApp");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Redirect with no Location");
                current = loc.startsWith("http") ? loc : new URL(new URL(current), loc).toString();
                continue;
            }
            return c;
        }
        throw new IOException("Too many redirects");
    }

    private String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        int cap = 2 * 1024 * 1024; // only need the small HTML warning page
        while ((n = in.read(b)) != -1 && bos.size() < cap) bos.write(b, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }

    private String extractParam(String url, String key) {
        String m = firstMatch(url, "[?&]" + Pattern.quote(key) + "=([^&]+)");
        return m;
    }

    private String firstMatch(String text, String regex) {
        if (text == null) return null;
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /**
     * Deletes all files from the USB root (not recursive into folders).
     */
    @JavascriptInterface
    public boolean clearUsbRoot() {
        String usbPath = findUsbPath();
        if (usbPath == null) return false;
        File root = new File(usbPath);
        File[] files = root.listFiles();
        if (files == null) return true;
        for (File f : files) {
            if (f.isFile()) f.delete();
        }
        return true;
    }

    // ───────────────────────────────────────────────────────────────────────
    //  ENGINEERING / HIDDEN MENU LAUNCHER
    // ───────────────────────────────────────────────────────────────────────

    /**
     * Opens the standard Android Settings app.
     */
    @JavascriptInterface
    public boolean openAndroidSettings() {
        return openSettingsAction(Settings.ACTION_SETTINGS);
    }

    /**
     * Opens any android.settings.* (or other) intent action, e.g.
     * "android.settings.ACCESSIBILITY_SETTINGS" or
     * "android.settings.APPLICATION_SETTINGS".
     */
    @JavascriptInterface
    public boolean openSettingsAction(String action) {
        Intent intent = new Intent(action);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startActivitySafely(intent, action);
    }

    /**
     * Reads an arbitrary system property (e.g. "persist.sys.debug") via
     * reflection on the hidden android.os.SystemProperties API — the same
     * trick most Android apps use to read OEM/vendor flags that don't have
     * a public getter. Returns "" if the property can't be read at all.
     */
    @JavascriptInterface
    public String getSystemProperty(String key) {
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            return (String) cls.getMethod("get", String.class).invoke(null, key);
        } catch (Exception e) {
            Log.w(TAG, "getSystemProperty(" + key + ") failed: " + e.getMessage());
            return "";
        }
    }

    /**
     * Starts an activity, swallowing any failure (package/activity not
     * present on this firmware, missing permission, etc.) so a bad
     * engineering-menu shortcut never crashes the app. Returns true on
     * success.
     */
    private boolean startActivitySafely(Intent intent, String description) {
        try {
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "startActivity failed for " + description + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Returns true if a package is installed on this device.
     */
    @JavascriptInterface
    public long installedVersionCode(String packageName) {
        try { PackageInfo p=context.getPackageManager().getPackageInfo(packageName,0);return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode; }
        catch(Exception e) { return -1; }
    }

    @JavascriptInterface
    public boolean isPackageInstalled(String packageName) {
        try {
            context.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Launches a package's normal launcher activity (if it has one).
     * Returns false if the package has no launcher (common for factory/hidden
     * menu apps) — use listActivities()/launchActivity() instead in that case.
     *
     * Falls back to the TV-specific leanback launcher intent if the package
     * has no regular CATEGORY_LAUNCHER activity — confirmed on-device that
     * Prime Video (com.amazon.amazonvideo.livingroom) only declares
     * CATEGORY_LEANBACK_LAUNCHER, which getLaunchIntentForPackage() doesn't
     * match, making an installed app look exactly like it wasn't found.
     */
    @JavascriptInterface
    public boolean launchApp(String packageName) {
        PackageManager pm = context.getPackageManager();
        Intent intent = pm.getLaunchIntentForPackage(packageName);
        if (intent == null) intent = pm.getLeanbackLaunchIntentForPackage(packageName);
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startActivitySafely(intent, packageName);
    }

    /**
     * Lists every activity declared by a package as JSON:
     * [{"name":"com.foo.BarActivity","exported":true}, ...]
     * Returns "[]" if the package isn't found or can't be read.
     */
    @JavascriptInterface
    public String listActivities(String packageName) {
        JSONArray arr = new JSONArray();
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(packageName,
                    PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS);
            if (info.activities != null) {
                for (ActivityInfo a : info.activities) {
                    JSONObject o = new JSONObject();
                    o.put("name", a.name);
                    o.put("exported", a.exported);
                    o.put("enabled", a.enabled);
                    arr.put(o);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "listActivities failed for " + packageName + ": " + e.getMessage());
        }
        return arr.toString();
    }

    /**
     * Launches a specific activity by package + activity class name.
     * activityName may be the fully-qualified class, or start with "." to be
     * shorthand for packageName + activityName.
     */
    @JavascriptInterface
    public boolean launchActivity(String packageName, String activityName) {
        if ("com.newlink.factorymenu".equals(packageName)) FactoryTranslationSetup.ensureDefault(context);
        String cls = activityName.startsWith(".") ? packageName + activityName : activityName;
        Intent intent = new Intent();
        intent.setClassName(packageName, cls);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return startActivitySafely(intent, packageName + "/" + activityName);
    }

    @JavascriptInterface
    public boolean hasPictureSettings() {
        return PictureMenuShortcutService.isSupported(context);
    }

    @JavascriptInterface
    public boolean openPictureAndSoundSettings() {
        return hasPictureSettings() && startActivitySafely(
                PictureMenuShortcutService.panelIntent(), "Picture and Sound Settings");
    }

    @JavascriptInterface
    public boolean openPictureShortcutSetup() {
        return hasPictureSettings() && startActivitySafely(
                new Intent(context, PictureShortcutSetupActivity.class), "Picture shortcut setup");
    }

    // ───────────────────────────────────────────────────────────────────────
    //  PICTURE PRESETS — see PictureModeBridge for how this actually talks
    //  to the vendor's picture-mode service. Also used by the native
    //  double-menu-press overlay (PictureOverlayService).
    // ───────────────────────────────────────────────────────────────────────

    @JavascriptInterface
    public boolean applyPicturePreset(String preset) {
        return PictureModeBridge.applyPreset(context, preset);
    }

    // ───────────────────────────────────────────────────────────────────────
    //  XBJ REMOTE CONTROL — see remote.html, LocalRemoteServer and
    //  ProjectorControlBridge (which explains why this isn't just
    //  "input keyevent" — that needs INJECT_EVENTS, which this app's UID
    //  can't get, root or not, on this firmware).
    // ───────────────────────────────────────────────────────────────────────

    // Verified against a real A5 Pro (pioneer5_sdp_lr) via `pm list packages`.
    // Netflix is com.netflix.mediaclient here, NOT com.netflix.ninja — the
    // latter is what apps.json's store catalogue lists, which is either a
    // different Netflix build or simply stale; don't copy from there blind.
    private static final Map<String, String> HOTKEY_PACKAGES = new HashMap<>();
    static {
        HOTKEY_PACKAGES.put("netflix", "com.netflix.mediaclient");
        HOTKEY_PACKAGES.put("disney", "com.disney.disneyplus");
        HOTKEY_PACKAGES.put("prime", "com.amazon.amazonvideo.livingroom");
        HOTKEY_PACKAGES.put("youtube", "com.google.android.youtube.tv");
    }

    /**
     * Entry point for the Remote Control page (remote.html). Called directly
     * when remote.html runs in this app's own WebView, and internally by
     * LocalRemoteServer when a phone loads it over the LAN instead. Returns
     * "ok" or "fail" (remote.html checks for exactly "ok").
     *
     * up/down/left/right/ok move real input focus / click via
     * RemoteAccessibilityService — see its class comment for how and why.
     * That needs the user to manually enable "Projector Guy" once under
     * Settings > Accessibility; sendProjectorCommand reports "fail" until
     * they do, rather than pretending it worked.
     *
     * menu/pause are NOT implemented and likely never will be without
     * vendor sign-off: they need system-wide key injection
     * (INJECT_EVENTS), which on this firmware only the vendor's own
     * system-signed NewLinkAccessibilityService holds — confirmed by
     * decompiling it (sharedUserId="android.uid.system"). Root doesn't help:
     * /system/xbin/su is mode 750 root:shell, so this app's own UID gets
     * EACCES just trying to exec "su", before su's own permission model even
     * enters into it. There's no vendor command-set fallback for these
     * either (checked every CMD_ID_EX_CUS_* in NLProjector.jar), and no
     * accessibility action corresponds to a generic "menu" press either.
     */
    @JavascriptInterface
    public String sendProjectorCommand(String target, String command) {
        if (command == null) return "fail";
        if ("remoteModel".equals(command)) return "uiw4068pxm".equals(Build.DEVICE)?"360":"a5pro";
        if ("uiw4068pxm".equals(Build.DEVICE) && !HOTKEY_PACKAGES.containsKey(command)) {
            return ProjectorRemote360.send(context,command);
        }
        try {
            String hotkeyPackage = HOTKEY_PACKAGES.get(command);
            if (hotkeyPackage != null) {
                return launchApp(hotkeyPackage) ? "ok" : "fail";
            }
            switch (command) {
                case "power":
                    return ProjectorControlBridge.sleep(context) ? "ok" : "fail";
                case "focusUp":
                    return ProjectorControlBridge.pulseFocusMotor(context, true) ? "ok" : "fail";
                case "focusDown":
                    return ProjectorControlBridge.pulseFocusMotor(context, false) ? "ok" : "fail";
                case "volumeUp":
                    return adjustVolume(true) ? "ok" : "fail";
                case "volumeDown":
                    return adjustVolume(false) ? "ok" : "fail";
                case "up":
                    return RemoteAccessibilityService.moveFocus(RemoteAccessibilityService.DIRECTION_UP) ? "ok" : "fail";
                case "down":
                    return RemoteAccessibilityService.moveFocus(RemoteAccessibilityService.DIRECTION_DOWN) ? "ok" : "fail";
                case "left":
                    return RemoteAccessibilityService.moveFocus(RemoteAccessibilityService.DIRECTION_LEFT) ? "ok" : "fail";
                case "right":
                    return RemoteAccessibilityService.moveFocus(RemoteAccessibilityService.DIRECTION_RIGHT) ? "ok" : "fail";
                case "ok":
                    return RemoteAccessibilityService.activateFocused() ? "ok" : "fail";
                case "checkAccessibility":
                    return RemoteAccessibilityService.isConnected() ? "ok" : "fail";
                default:
                    Log.w(TAG, "sendProjectorCommand: unsupported command '" + command + "'");
                    return "fail";
            }
        } catch (Exception e) {
            Log.e(TAG, "sendProjectorCommand failed for '" + command + "': " + e.getMessage());
            return "fail";
        }
    }

    /** Adjusts system media volume — no special permission needed for this one. */
    private boolean adjustVolume(boolean up) {
        android.media.AudioManager audio =
                (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio == null) return false;
        audio.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                up ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                android.media.AudioManager.FLAG_SHOW_UI);
        return true;
    }

    /**
     * This device's own LAN address for the embedded Remote Control server
     * (e.g. "http://192.168.1.42:8899/remote.html"), or null if no WiFi/
     * Ethernet IPv4 address is currently up. remote.html uses this to build
     * a QR code/link a phone can actually reach — a phone can't fetch() this
     * server's plain-HTTP endpoint from the GitHub-hosted HTTPS copy of this
     * page (mixed-content blocking), so the shareable link must point here.
     */
    @JavascriptInterface
    public String getLocalRemoteUrl() {
        String ip = getLocalIpAddress();
        if (ip == null) return null;
        if ("uiw4068pxm".equals(Build.DEVICE)) return "http://" + ip + ":8086/";
        return "http://" + ip + ":" + LocalRemoteServer.PORT + "/remote.html";
    }

    private String getLocalIpAddress() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress addr : Collections.list(ni.getInetAddresses())) {
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            Log.e(TAG, "getLocalIpAddress failed: " + e.getMessage());
        }
        return null;
    }
}
