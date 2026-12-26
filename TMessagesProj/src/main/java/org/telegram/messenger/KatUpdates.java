package org.telegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

import org.json.JSONObject;
import org.telegram.messenger.browser.Browser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Kat: tells when there is a newer Kat Messenger (Telegram's own check is for Telegram, so it is off here).
 * Installed from Google Play, Play says it and downloads it while the app is used ("flexible" update), then a restart
 * installs it. Installed any other way (the APK of GitHub), the latest release of the GitHub repository is compared with
 * this version, and the button opens that release.
 * The bar at the bottom of the main screen ({@link org.telegram.ui.Components.KatUpdateLayout}) shows the state.
 */
public class KatUpdates {

    public static final int NONE = 0, AVAILABLE = 1, DOWNLOADING = 2, DOWNLOADED = 3;

    private static final String RELEASES = "https://api.github.com/repos/PlayKncino/Kat/releases/latest";
    private static final String RELEASE_BY_TAG = "https://api.github.com/repos/PlayKncino/Kat/releases/tags/v";
    private static final long GITHUB_EVERY = 6 * 60 * 60 * 1000L;
    private static final int REQUEST_CODE = 7421;

    private static int state = NONE;
    private static float progress;
    private static boolean fromPlay;
    private static String releaseUrl;
    private static AppUpdateManager manager;
    private static AppUpdateInfo playInfo;
    private static boolean checking;

    private static final InstallStateUpdatedListener listener = s -> {
        switch (s.installStatus()) {
            case InstallStatus.PENDING:
            case InstallStatus.DOWNLOADING:
                final long total = s.totalBytesToDownload();
                progress = total > 0 ? s.bytesDownloaded() / (float) total : 0;
                setState(DOWNLOADING);
                break;
            case InstallStatus.DOWNLOADED:
                setState(DOWNLOADED);
                break;
            case InstallStatus.FAILED:
            case InstallStatus.CANCELED:
                setState(playInfo != null ? AVAILABLE : NONE);
                break;
        }
    };

    public static int getState() {
        return state;
    }

    public static float getProgress() {
        return progress;
    }

    public static boolean isFromPlay() {
        return fromPlay;
    }

    private static void setState(int next) {
        if (state == next && next != DOWNLOADING) {
            return;
        }
        state = next;
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable));
    }

    static boolean installedFromPlay(Context context) {
        try {
            final String installer;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                installer = context.getPackageManager().getInstallSourceInfo(context.getPackageName()).getInstallingPackageName();
            } else {
                installer = context.getPackageManager().getInstallerPackageName(context.getPackageName());
            }
            return "com.android.vending".equals(installer);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Looks for a newer version.
     * @param done (may be null) called on the UI thread when known: true if there is one
     */
    public static void check(Activity activity, boolean force, Utilities.Callback<Boolean> done) {
        if (activity == null || checking) {
            if (done != null) done.run(state != NONE);
            return;
        }
        final Context context = activity.getApplicationContext();
        if (installedFromPlay(context)) {
            fromPlay = true;
            try {
                if (manager == null) {
                    manager = AppUpdateManagerFactory.create(context);
                    manager.registerListener(listener);
                }
                checking = true;
                manager.getAppUpdateInfo().addOnSuccessListener(info -> {
                    checking = false;
                    playInfo = info;
                    if (info.installStatus() == InstallStatus.DOWNLOADED) {
                        setState(DOWNLOADED);
                    } else if (info.installStatus() == InstallStatus.DOWNLOADING || info.installStatus() == InstallStatus.PENDING) {
                        setState(DOWNLOADING);
                    } else if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
                        setState(AVAILABLE);
                    } else {
                        setState(NONE);
                    }
                    if (state != NONE) {
                        loadPlayNotes(context, info.availableVersionCode());
                    }
                    if (done != null) done.run(state != NONE);
                }).addOnFailureListener(e -> {
                    checking = false;
                    FileLog.e(e);
                    if (done != null) done.run(state != NONE);
                });
            } catch (Throwable e) {
                checking = false;
                FileLog.e(e);
                if (done != null) done.run(state != NONE);
            }
            return;
        }
        fromPlay = false;
        final SharedPreferences prefs = MessagesController.getGlobalMainSettings();
        final long last = prefs.getLong("kat_update_check2", 0);
        if (!force && Math.abs(System.currentTimeMillis() - last) < GITHUB_EVERY) {
            // (between checks, what the last one found)
            final String known = prefs.getString("kat_update_url", null);
            final String knownVersion = prefs.getString("kat_update_version", null);
            if (known != null && knownVersion != null && newer(knownVersion, currentVersion(context))) {
                releaseUrl = known;
                setNotes(knownVersion, prefs.getString("kat_update_notes", null));
                setState(AVAILABLE);
            }
            if (done != null) done.run(state != NONE);
            return;
        }
        checking = true;
        Utilities.globalQueue.postRunnable(() -> {
            String version = null, url = null, body = null;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(RELEASES).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "KatMessenger");
                if (connection.getResponseCode() == 200) {
                    final InputStream in = connection.getInputStream();
                    final ByteArrayOutputStream out = new ByteArrayOutputStream();
                    final byte[] buffer = new byte[8192];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                    }
                    in.close();
                    final JSONObject release = new JSONObject(out.toString("UTF-8"));
                    if (!release.optBoolean("draft") && !release.optBoolean("prerelease")) {
                        version = release.optString("tag_name", null);
                        url = release.optString("html_url", null);
                        body = notesIn(release.optString("body", null));
                    }
                }
                connection.disconnect();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final String foundVersion = version, foundUrl = url, foundNotes = body;
            AndroidUtilities.runOnUIThread(() -> {
                checking = false;
                prefs.edit().putLong("kat_update_check2", System.currentTimeMillis())
                    .putString("kat_update_version", foundVersion)
                    .putString("kat_update_url", foundUrl)
                    .putString("kat_update_notes", foundNotes).apply();
                if (foundVersion != null && foundUrl != null && foundUrl.startsWith("https://github.com/") && newer(foundVersion, currentVersion(context))) {
                    releaseUrl = foundUrl;
                    setNotes(foundVersion, foundNotes);
                    setState(AVAILABLE);
                } else {
                    setState(NONE);
                }
                if (done != null) done.run(state != NONE);
            });
        });
    }

    /** The bar was tapped. */
    public static void onClick(Activity activity) {
        if (fromPlay) {
            if (manager == null) {
                return;
            }
            if (state == DOWNLOADED) {
                manager.completeUpdate();
            } else if (state == AVAILABLE && playInfo != null) {
                try {
                    manager.startUpdateFlowForResult(playInfo, activity, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(), REQUEST_CODE);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        } else if (state == AVAILABLE && releaseUrl != null) {
            Browser.openUrl(activity, releaseUrl);
        }
    }

    // ---- What is new in the version found ----
    // Each release of GitHub carries it, hidden in its text, as
    // <!-- kat-changelog {"es": ["…", "…"], "en": [...], "ar": [...], "pt": [...], "ru": [...], "zh": [...]} -->
    // (Play doesn't give its notes to the app: for an update from Play, the release of the same version is read.)

    private static String notesVersion;
    private static JSONObject notes;

    // (the JSON of the changelog in a release's text, or null)
    private static String notesIn(String body) {
        if (body == null) {
            return null;
        }
        final int start = body.indexOf("<!-- kat-changelog");
        if (start < 0) {
            return null;
        }
        final int end = body.indexOf("-->", start);
        if (end < 0) {
            return null;
        }
        return body.substring(start + "<!-- kat-changelog".length(), end).trim();
    }

    private static void setNotes(String version, String json) {
        try {
            notes = json != null ? new JSONObject(json) : null;
            notesVersion = version != null ? version.replaceFirst("^[vV]", "") : null;
        } catch (Throwable e) {
            notes = null;
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable));
    }

    /** The version found, as 13.4.6.4 (null if not known). */
    public static String getNewVersion() {
        return notesVersion;
    }

    /** What is new in the version found, in the language of the app (null if not known). */
    public static String[] getNotes() {
        if (notes == null) {
            return null;
        }
        String language = "en";
        try {
            language = LocaleController.getInstance().getCurrentLocale().getLanguage();
        } catch (Throwable ignore) {
        }
        org.json.JSONArray list = notes.optJSONArray(language);
        if (list == null || list.length() == 0) {
            list = notes.optJSONArray("en");
        }
        if (list == null || list.length() == 0) {
            return null;
        }
        final String[] result = new String[list.length()];
        for (int i = 0; i < result.length; i++) {
            result[i] = list.optString(i, "");
        }
        return result;
    }

    // From Play: the version is the one of this app with the number of Kat in its code (code = …KAT digit + flavor digit).
    private static void loadPlayNotes(Context context, int versionCode) {
        final int[] current = numbers(currentVersion(context));
        if (current.length < 3 || versionCode <= 0) {
            return;
        }
        final String version = current[0] + "." + current[1] + "." + current[2] + "." + (versionCode % 100) / 10;
        if (version.equals(notesVersion) && notes != null) {
            return;
        }
        final SharedPreferences prefs = MessagesController.getGlobalMainSettings();
        if (version.equals(prefs.getString("kat_play_notes_version", null))) {
            setNotes(version, prefs.getString("kat_play_notes", null));
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            String found = null;
            boolean answered = false;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(RELEASE_BY_TAG + version).openConnection();
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                connection.setRequestProperty("User-Agent", "KatMessenger");
                final int code = connection.getResponseCode();
                answered = code == 200 || code == 404;
                if (code == 200) {
                    final InputStream in = connection.getInputStream();
                    final ByteArrayOutputStream out = new ByteArrayOutputStream();
                    final byte[] buffer = new byte[8192];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        out.write(buffer, 0, n);
                    }
                    in.close();
                    found = notesIn(new JSONObject(out.toString("UTF-8")).optString("body", null));
                }
                connection.disconnect();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final String json = found;
            if (answered && json != null) {
                prefs.edit().putString("kat_play_notes_version", version).putString("kat_play_notes", json).apply();
            }
            setNotes(version, json);
        });
    }

    private static String currentVersion(Context context) {
        try {
            final PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    // (versions as 13.4.6.2, or a tag as v13.4.6.2: compared number by number)
    static boolean newer(String candidate, String current) {
        final int[] a = numbers(candidate), b = numbers(current);
        if (a.length == 0) {
            return false;
        }
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            final int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }

    private static int[] numbers(String version) {
        if (version == null) {
            return new int[0];
        }
        final java.util.ArrayList<Integer> list = new java.util.ArrayList<>();
        final java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(version);
        while (m.find() && list.size() < 6) {
            try {
                list.add(Integer.parseInt(m.group()));
            } catch (NumberFormatException e) {
                list.add(0);
            }
        }
        final int[] result = new int[list.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = list.get(i);
        }
        return result;
    }
}
