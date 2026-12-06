package com.mg4.cam360;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * 0.0.1: aggiornamenti (quando MG4 Vista sarà su GitHub e nello Store), regola di tutte le app MG4:
 * <ul>
 *   <li>in Wi-Fi si scaricano e si installano da soli;</li>
 *   <li>con la connessione dati dell'auto prima si chiede l'ok, con il peso e la frase che l'auto ha pochi MB di dati,
 *       anche per gli aggiornamenti obbligatori (voce "Con la connessione dati: chiedi prima", accesa di serie).</li>
 * </ul>
 * Fonte: il catalogo pubblico di MG4 Store (apps.json, voce "vista": versione, file, dimensione, sha256, note),
 * perché il repository di MG4 Vista è privato e raw.githubusercontent non lo serve. Finché la voce non c'è, il
 * controllo dice "non disponibile". Prima dell'installazione l'originale torna com'era (presa lasciata, componenti a DEFAULT).
 */
final class Updater {
    /** Repository di MG4 Vista (privato): gli APK passano dal catalogo dello Store, che è pubblico. */
    static final String REPO = "ernestomicco2026-cell/MG4-Vista";
    static final String RAW = "https://raw.githubusercontent.com/ernestomicco2026-cell/Store/main/";
    static final String STORE_ID = "vista";
    static final long EVERY_MS = 6 * 3_600_000L;

    /** Aggiornamento trovato e in attesa dell'ok (connessione dati). */
    static volatile Release pending;
    static volatile String lastResult = "";

    static final class Release {
        String version = "", apk = "", sha256 = "", notes = "";
        long size;
        boolean mandatory;
    }

    private Updater() {
    }

    /** Wi-Fi (o Ethernet) senza consumo = "wifi"; altrimenti "dati"; nessuna rete = "nessuna". */
    static String network(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            if (n == null) return "nessuna";
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc == null) return "nessuna";
            boolean wifi = nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
            return wifi && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ? "wifi" : "dati";
        } catch (Throwable e) {
            return "nessuna";
        }
    }

    static String mb(long bytes) {
        return bytes <= 0 ? "?" : String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0);
    }

    /** Controllo (in un thread). manual = dalle impostazioni, anche prima delle 6 ore. */
    static void checkAsync(Context c, boolean manual) {
        Context ctx = c.getApplicationContext();
        if (!manual && System.currentTimeMillis() - Store.updateCheckedAt(ctx) < EVERY_MS) return;
        new Thread(() -> check(ctx), "mg4-vista-aggiornamenti").start();
    }

    private static void check(Context c) {
        Store.setUpdateChecked(c, System.currentTimeMillis());
        String net = network(c);
        if ("nessuna".equals(net)) {
            result(c, "non disponibile: nessuna rete");
            return;
        }
        Release r;
        try {
            org.json.JSONArray apps = new JSONObject(new String(get(RAW + "apps.json", 512 * 1024), "UTF-8")).getJSONArray("apps");
            JSONObject o = null;
            for (int i = 0; i < apps.length(); i++) {
                if (STORE_ID.equals(apps.getJSONObject(i).optString("id"))) o = apps.getJSONObject(i);
            }
            if (o == null) throw new java.io.FileNotFoundException(STORE_ID);
            r = new Release();
            r.version = o.optString("versione", "");
            r.apk = o.optString("file", "");
            r.size = o.optLong("dimensione", 0);
            r.sha256 = o.optString("sha256", "");
            r.notes = o.optString("note", "");
            String min = o.optString("minima", "");
            r.mandatory = !min.isEmpty() && newer(min, Store.version(c));
        } catch (java.io.FileNotFoundException e) {
            result(c, "non disponibile: MG4 Vista non è ancora nel catalogo dello Store");
            return;
        } catch (Throwable e) {
            result(c, "non disponibile: " + e.getClass().getSimpleName());
            return;
        }
        if (!newer(r.version, Store.version(c))) {
            pending = null;
            result(c, "✓ aggiornata (" + Store.version(c) + ", in rete " + r.version + ") · rete " + net);
            return;
        }
        if ("dati".equals(net) && Store.askOnMobile(c)) {
            pending = r;
            result(c, "nuova versione " + r.version + (r.mandatory ? " (obbligatoria)" : "") + " · " + mb(r.size)
                    + " · connessione dati: aspetto l'ok");
            return;
        }
        install(c, r, net);
    }

    /** L'utente ha detto sì (impostazioni → Sistema). */
    static void confirm(Context c) {
        Release r = pending;
        if (r == null) return;
        pending = null;
        Context ctx = c.getApplicationContext();
        new Thread(() -> install(ctx, r, network(ctx) + " (ok dell'utente)"), "mg4-vista-aggiornamenti").start();
    }

    private static void install(Context c, Release r, String net) {
        if (r.apk.isEmpty() || !r.apk.matches("[A-Za-z0-9._/\\-]+\\.apk")) {
            result(c, "✗ nome dell'APK non valido nel catalogo");
            return;
        }
        File f = new File(c.getCacheDir(), "aggiornamento.apk");
        try {
            byte[] apk = get(RAW + r.apk, 64L * 1024 * 1024);
            if (r.size > 0 && apk.length != r.size) throw new IllegalStateException("peso diverso (" + apk.length + ")");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            StringBuilder hex = new StringBuilder();
            for (byte x : md.digest(apk)) hex.append(String.format(Locale.US, "%02x", x & 0xFF));
            if (!r.sha256.isEmpty() && !hex.toString().equalsIgnoreCase(r.sha256)) throw new IllegalStateException("sha256 diverso");
            try (OutputStream o = new FileOutputStream(f)) {
                o.write(apk);
            }
            // l'originale torna com'era prima di sostituire MG4 Vista
            Original.repair(c, "installazione dell'aggiornamento " + r.version);
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (OutputStream o = s.openWrite("mg4vista.apk", 0, f.length()); InputStream in = new FileInputStream(f)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    s.fsync(o);
                }
                PendingIntent done = PendingIntent.getBroadcast(c, 7, new Intent("com.mg4.cam360.AGGIORNATA").setPackage(c.getPackageName()), 0);
                s.commit(done.getIntentSender());
            }
            result(c, "installazione di " + r.version + " avviata · " + mb(apk.length) + " · rete " + net);
        } catch (Throwable e) {
            result(c, "✗ aggiornamento " + r.version + " non riuscito: " + e.getMessage());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    private static void result(Context c, String s) {
        lastResult = s;
        Store.put(c, "verifica.aggiornamenti", s);
    }

    /** a più nuova di b (numeri separati da punti). */
    static boolean newer(String a, String b) {
        String[] x = a.split("[.\\-]"), y = b.split("[.\\-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? num(x[i]) : 0, q = i < y.length ? num(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (Throwable e) {
            return 0;
        }
    }

    private static byte[] get(String url, long max) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "MG4-Vista");
        int code = c.getResponseCode();
        if (code == 404) throw new java.io.FileNotFoundException(url);
        if (code != 200) throw new IllegalStateException("HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[65536];
            int n;
            long tot = 0;
            while ((n = in.read(b)) > 0) {
                tot += n;
                if (tot > max) throw new IllegalStateException("file troppo grande");
                bo.write(b, 0, n);
            }
            return bo.toByteArray();
        } finally {
            c.disconnect();
        }
    }
}
