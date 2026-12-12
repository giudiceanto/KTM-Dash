package it.antoniogiudice.ktm690dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;

final class DashUpdates {
    static final String APK_TYPE = "application/vnd.android.package-archive";
    static final String FILE = "dashos-update.apk";
    private static final String GALAXY_PACKAGE = "it.antoniogiudice.ktm690dash";
    private static final String GLOBAL_PACKAGE = GALAXY_PACKAGE + ".stock";
    private static final String GLOBAL_SUFFIX = "-global";
    private static final String REPO = "giudiceanto/KTM-Dash";
    private static final String API = "https://api.github.com/repos/" + REPO;
    private static final String RELEASES = "https://github.com/" + REPO + "/releases";
    private static final long MAX_APK = 50L * 1024 * 1024;
    private static final String VERSION = "[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}";
    private final Activity activity;
    private static final java.util.concurrent.ExecutorService IO =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean busy, checkingNotice;
    private long checkedNoticeAt;
    private Release notice;
    private static final long NOTICE_TTL = 15 * 60 * 1000L;
    private java.util.function.Consumer<Release> noticeCallback;

    void lookupNotice(java.util.function.Consumer<Release> onResult) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (checkedNoticeAt != 0 && now - checkedNoticeAt < NOTICE_TTL) {
            onResult.accept(noticeIgnored(notice) ? null : notice);
            return;
        }
        noticeCallback = onResult;
        if (checkingNotice) return;
        checkingNotice = true;
        IO.execute(() -> {
            Release candidate = null;
            boolean found = false;
            try {
                String installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
                candidate = latest(baseVersion(installed, global()));
                found = true;
            } catch (Exception ignored) { }
            final Release result = candidate;
            final boolean checked = found;
            activity.runOnUiThread(() -> {
                checkingNotice = false;
                if (checked) {
                    notice = result;
                    checkedNoticeAt = android.os.SystemClock.elapsedRealtime();
                }
                java.util.function.Consumer<Release> callback = noticeCallback;
                noticeCallback = null;
                if (callback != null && !activity.isFinishing() && !activity.isDestroyed())
                    callback.accept(noticeIgnored(result) ? null : result);
            });
        });
    }

    private boolean noticeIgnored(Release release) {
        return release == null || release.version.equals(activity.getSharedPreferences("dash_update_notice", 0)
                .getString("ignore_version", ""));
    }

    String noticeVersion(Release release) { return displayVersion(release.version); }

    void openNotice(Release release) {
        if (!busy) showResult("Vuoi scaricare l'aggiornamento? Installa solo a moto ferma.", release);
    }

    void ignoreNotice(Release release) {
        activity.getSharedPreferences("dash_update_notice", 0).edit().putString("ignore_version", release.version).apply();
    }

    DashUpdates(Activity activity) { this.activity = activity; }

    static boolean supportsPackage(String id) { return GALAXY_PACKAGE.equals(id) || GLOBAL_PACKAGE.equals(id); }

    private boolean global() { return GLOBAL_PACKAGE.equals(activity.getPackageName()); }

    static String baseVersion(String installed, boolean global) {
        if (installed == null) return null;
        if (global && installed.endsWith(GLOBAL_SUFFIX))
            installed = installed.substring(0, installed.length() - GLOBAL_SUFFIX.length());
        return installed.matches(VERSION) ? installed : null;
    }

    private String displayVersion(String version) { return variantVersion(version, global()); }

    static String variantVersion(String version, boolean global) { return version + (global ? GLOBAL_SUFFIX : ""); }

    void check() {
        if (!supportsPackage(activity.getPackageName())) {
            message("Build di sviluppo: per aggiornare l'app, ricompila e installa il tuo APK.");
            return;
        }
        if (busy) return;
        busy = true;
        AlertDialog progress = progress("Controllo aggiornamenti su GitHub…");
        IO.execute(() -> {
            try {
                PackageInfo installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
                Release release = latest(baseVersion(installed.versionName, global()));
                done(progress, () -> showResult(release == null ? "Nessun aggiornamento disponibile."
                        : "Vuoi scaricare l'aggiornamento? Installa solo a moto ferma.", release));
            } catch (Exception e) {
                done(progress, () -> showResult("Impossibile controllare gli aggiornamenti. Verifica la connessione a Internet e riprova.", null));
            }
        });
    }

    private void showResult(String text, Release release) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle(release == null ? "Cerca aggiornamenti" : "DashOS " + displayVersion(release.version))
                .setMessage(text)
                .setNeutralButton("Release precedenti", (d, w) -> openHistory());
        if (release == null) dialog.setPositiveButton("OK", null);
        else dialog.setNegativeButton("Annulla", null)
                .setPositiveButton("Scarica", (d, w) -> download(release));
        dialog.show();
    }

    private void openHistory() {
        if (busy) return;
        busy = true;
        AlertDialog progress = progress("Caricamento delle release precedenti.");
        IO.execute(() -> {
            try {
                String installed = activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(), 0).versionName;
                List<Release> archive = history(baseVersion(installed, global()));
                done(progress, () -> showHistory(archive));
            } catch (Exception e) {
                done(progress, () -> new AlertDialog.Builder(activity).setTitle("Release precedenti")
                        .setMessage("Impossibile caricare le release. Riprova.")
                        .setNegativeButton("Chiudi", null)
                        .setPositiveButton("Riprova", (d, w) -> openHistory()).show());
            }
        });
    }

    private List<Release> history(String installed) throws Exception {
        List<Release> archive = new ArrayList<>();
        boolean hasNext;
        int page = 1;
        do {
            HttpsURLConnection c = connect(new URL(API + "/releases?per_page=30&page=" + page++));
            try {
                int status = c.getResponseCode();
                if (status != 200) throw new IOException("GitHub " + status);
                JSONArray releases = new JSONArray(readJson(c, 4 * 1024 * 1024));
                for (int i = 0; i < releases.length(); i++) {
                    Release release = publishedApk(releases.getJSONObject(i), global());
                    if (release != null && newer(installed, release.version)) archive.add(release);
                }
                String links = c.getHeaderField("Link");
                hasNext = links != null && links.contains("rel=\"next\"");
            } finally { c.disconnect(); }
        } while (hasNext);
        archive.sort((a, b) -> compareVersions(b.version, a.version));
        return archive;
    }

    private void showHistory(List<Release> archive) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle("Release precedenti")
                .setPositiveButton("Chiudi", null);
        if (archive.isEmpty()) {
            dialog.setMessage("Nessuna release precedente con APK disponibile.").show();
            return;
        }
        ScrollView scroll = new ScrollView(activity);
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        rows.setPadding(pad, 0, pad, 0);
        scroll.addView(rows);
        for (Release release : archive) {
            LinearLayout row = new LinearLayout(activity);
            Button download = new Button(activity);
            download.setText(displayVersion(release.version));
            download.setContentDescription("Scarica DashOS " + displayVersion(release.version));
            download.setOnClickListener(v -> downloadHistoricalApk(release));
            row.addView(download, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            Button link = new Button(activity);
            link.setAllCaps(false);
            link.setText("Link");
            link.setContentDescription("Apri la pagina GitHub della release " + release.version);
            link.setOnClickListener(v -> openReleasePage(release));
            row.addView(link);
            rows.addView(row);
        }
        dialog.setMessage("Tocca una versione per salvare l'APK in Download.").setView(scroll).show();
    }

    private void downloadHistoricalApk(Release release) {
        DownloadManager manager = activity.getSystemService(DownloadManager.class);
        if (manager == null) {
            message("Download non disponibili.");
            return;
        }
        String name = apkName(release.version, global());
        try {
            manager.enqueue(new DownloadManager.Request(Uri.parse(release.url.toString()))
                    .setTitle(name).setMimeType(APK_TYPE)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name));
            Toast.makeText(activity, "Download avviato", Toast.LENGTH_SHORT).show();
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            message("Impossibile avviare il download dell'APK.");
        }
    }

    private void openReleasePage(Release release) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES + "/tag/" + release.tag))
                    .addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException e) {
            message("Nessun browser disponibile per aprire la release.");
        }
    }

    private Release latest(String current) throws Exception {
        HttpsURLConnection c = connect(new URL(API + "/releases/latest"));
        try {
            int code = c.getResponseCode();
            if (code == 404) {
                HttpsURLConnection repo = connect(new URL(API));
                try {
                    if (repo.getResponseCode() == 200) return null;
                } finally { repo.disconnect(); }
            }
            if (code != 200) throw new IOException("GitHub " + code);
            Release release = publishedApk(new JSONObject(readJson(c, 1024 * 1024)), global());
            if (usable(release) && newer(release.version, current)) return release;
            if (release != null && !newer(release.version, current)) return null;
            // A newer standard release may ship only one variant. Find the newest compatible candidate.
            return newerCompatible(current);
        } finally { c.disconnect(); }
    }

    private static boolean usable(Release release) {
        return release != null && release.sha != null && release.size > 0 && release.size <= MAX_APK;
    }

    private Release newerCompatible(String current) throws Exception {
        Release best = null;
        for (int page = 1; page <= 5; page++) {
            HttpsURLConnection c = connect(new URL(API + "/releases?per_page=30&page=" + page));
            try {
                if (c.getResponseCode() != 200) throw new IOException("GitHub " + c.getResponseCode());
                JSONArray releases = new JSONArray(readJson(c, 4 * 1024 * 1024));
                for (int i = 0; i < releases.length(); i++) {
                    Release candidate = publishedApk(releases.getJSONObject(i), global());
                    if (usable(candidate) && newer(candidate.version, current)
                            && (best == null || newer(candidate.version, best.version))) best = candidate;
                }
                String links = c.getHeaderField("Link");
                if (links == null || !links.contains("rel=\"next\"")) break;
            } finally { c.disconnect(); }
        }
        return best;
    }

    private static String readJson(HttpsURLConnection connection, long limit) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        try (InputStream in = connection.getInputStream()) { copy(in, data, limit, null); }
        return new String(data.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Release publishedApk(JSONObject json, boolean global) throws Exception {
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null;
        String tag = json.optString("tag_name");
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        if (!version.matches(VERSION)) return null;
        JSONArray assets = json.optJSONArray("assets");
        if (assets == null) return null;
        String name = apkName(version, global);
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if (!name.equals(asset.optString("name")) || !"uploaded".equals(asset.optString("state"))) continue;
            String digest = asset.optString("digest");
            String sha = digest.matches("sha256:[a-f0-9]{64}") ? digest.substring(7) : null;
            URL url = new URL(RELEASES + "/download/" + tag + "/" + name);
            return new Release(version, tag, url, asset.optLong("size"), sha);
        }
        return null;
    }

    static String apkName(String version, boolean global) { return "KTMDashOS-" + variantVersion(version, global) + ".apk"; }

    static boolean newer(String candidate, String installed) {
        return candidate != null && installed != null && candidate.matches(VERSION)
                && installed.matches(VERSION) && compareVersions(candidate, installed) > 0;
    }

    private static int compareVersions(String candidate, String installed) {
        String[] a = candidate.split("\\."), b = installed.split("\\.");
        for (int i = 0; i < 3; i++) {
            int cmp = Integer.compare(Integer.parseInt(a[i]), Integer.parseInt(b[i]));
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private void download(Release release) {
        if (busy) return;
        busy = true;
        AlertDialog progress = progress("Download e verifica dell’APK…");
        IO.execute(() -> {
            File apk = new File(activity.getCacheDir(), FILE);
            try {
                fetch(release, apk);
                PackageManager pm = activity.getPackageManager();
                PackageInfo expected = pm.getPackageInfo(activity.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                PackageInfo candidate = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
                if (candidate == null || !expected.packageName.equals(candidate.packageName) ||
                        !displayVersion(release.version).equals(candidate.versionName) ||
                        candidate.getLongVersionCode() <= expected.getLongVersionCode() ||
                        expected.signingInfo == null || candidate.signingInfo == null ||
                        !Arrays.equals(expected.signingInfo.getApkContentsSigners(), candidate.signingInfo.getApkContentsSigners()))
                    throw new IOException("APK incompatibile");
                done(progress, this::offerInstall);
            } catch (Exception e) {
                apk.delete();
                done(progress, () -> message("APK non scaricato o non valido. Nessun aggiornamento è stato installato."));
            }
        });
    }

    private static void fetch(Release release, File apk) throws Exception {
        URL url = release.url;
        for (int i = 0; i < 5; i++) {
            String host = url.getHost();
            if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null ||
                    !(host.equals("github.com") || host.equals("release-assets.githubusercontent.com") ||
                        host.equals("objects.githubusercontent.com"))) throw new IOException("Host non autorizzato");
            HttpsURLConnection c = connect(url);
            try {
                int status = c.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String target = c.getHeaderField("Location");
                    if (target == null) throw new IOException("Reindirizzamento non valido");
                    url = new URL(url, target);
                    continue;
                }
                if (status != 200) throw new IOException("Download " + status);
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long count;
                try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(apk)) {
                    count = copy(in, out, release.size, digest);
                }
                StringBuilder hex = new StringBuilder();
                for (byte x : digest.digest()) hex.append(Character.forDigit((x >>> 4) & 15, 16))
                        .append(Character.forDigit(x & 15, 16));
                if (count != release.size || !hex.toString().equals(release.sha)) throw new IOException("Digest non valido");
                return;
            } finally { c.disconnect(); }
        }
        throw new IOException("Troppi reindirizzamenti");
    }

    private static HttpsURLConnection connect(URL url) throws IOException {
        HttpsURLConnection c = (HttpsURLConnection) url.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", "KTM-DashOS-Update");
        if ("api.github.com".equals(url.getHost())) c.setRequestProperty("Accept", "application/vnd.github+json");
        return c;
    }

    private static long copy(InputStream in, OutputStream out, long limit, MessageDigest digest) throws IOException {
        byte[] buffer = new byte[16384];
        long count = 0;
        for (int n; (n = in.read(buffer)) != -1;) {
            count += n;
            if (count > limit) throw new IOException("File troppo grande");
            if (digest != null) digest.update(buffer, 0, n);
            out.write(buffer, 0, n);
        }
        return count;
    }

    private void offerInstall() {
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity).setTitle("Autorizzazione Android")
                    .setMessage("Consenti l’installazione di app da DashOS nelle impostazioni di Android, poi ripeti il controllo.")
                    .setNegativeButton("Annulla", null)
                    .setPositiveButton("Impostazioni", (d, w) -> {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (android.content.ActivityNotFoundException e) { message("Impostazioni non disponibili."); }
                    }).show();
            return;
        }
        Uri uri = Uri.parse("content://" + activity.getPackageName() + ".update/" + FILE);
        Intent install = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { activity.startActivity(install); }
        catch (android.content.ActivityNotFoundException | SecurityException e) { message("Installatore Android non disponibile."); }
    }

    private AlertDialog progress(String text) {
        return new AlertDialog.Builder(activity).setTitle("Cerca aggiornamenti").setMessage(text)
                .setCancelable(false).show();
    }

    private void done(AlertDialog progress, Runnable next) {
        activity.runOnUiThread(() -> {
            busy = false;
            if (activity.isFinishing() || activity.isDestroyed()) return;
            progress.dismiss();
            next.run();
        });
    }

    private void message(String text) {
        new AlertDialog.Builder(activity).setTitle("Cerca aggiornamenti").setMessage(text)
                .setPositiveButton("OK", null).show();
    }

    static final class Release {
        final String version, tag, sha;
        final URL url;
        final long size;
        Release(String version, String tag, URL url, long size, String sha) {
            this.version = version; this.tag = tag; this.url = url; this.size = size; this.sha = sha;
        }
    }
}
