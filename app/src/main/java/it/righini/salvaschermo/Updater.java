package it.righini.salvaschermo;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Controlla la release "latest" su GitHub e, se piu' nuova, scarica e avvia l'installazione. */
final class Updater {
    private static final String API =
            "https://api.github.com/repos/CriTheSurveyor/Salvaschermo/releases/tags/latest";

    private Updater() { }

    static void checkAndInstall(Activity act) {
        if (!act.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(act, "Consenti \"Installa app sconosciute\" per questa app, poi riprova",
                    Toast.LENGTH_LONG).show();
            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName())));
            return;
        }
        Handler ui = new Handler(Looper.getMainLooper());
        toast(act, "Controllo aggiornamenti...");
        new Thread(() -> {
            try {
                JSONObject rel = new JSONObject(readString(API));
                Matcher m = Pattern.compile("versionCode=(\\d+)").matcher(rel.optString("body"));
                long remote = m.find() ? Long.parseLong(m.group(1)) : -1;
                long local = act.getPackageManager()
                        .getPackageInfo(act.getPackageName(), 0).getLongVersionCode();
                if (remote <= local) {
                    ui.post(() -> toast(act, "Sei gia' alla versione piu' recente"));
                    return;
                }
                String url = null;
                JSONArray assets = rel.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.getString("name").endsWith(".apk")) {
                        url = a.getString("browser_download_url");
                    }
                }
                if (url == null) throw new Exception("APK non trovato nella release");
                ui.post(() -> toast(act, "Scarico l'aggiornamento..."));
                File dir = new File(act.getCacheDir(), "update");
                dir.mkdirs();
                File apk = new File(dir, "update.apk");
                download(url, apk);
                Uri uri = FileProvider.getUriForFile(act, act.getPackageName() + ".fileprovider", apk);
                Intent i = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ui.post(() -> act.startActivity(i));
            } catch (Exception e) {
                ui.post(() -> toast(act, "Aggiornamento non riuscito: " + e.getMessage()));
            }
        }).start();
    }

    private static void toast(Activity a, String s) {
        Toast.makeText(a, s, Toast.LENGTH_LONG).show();
    }

    private static String readString(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }

    private static void download(String url, File dest) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(dest)) {
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
    }
}
