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

    /** 0.0.4: la rete è passata alla connessione dati durante lo scaricamento (senza l'ok dell'utente). */
    private static final class MeteredException extends Exception {
    }

    /** 0.0.4: dopo una caduta di rete il controllo successivo si fa tra 10 minuti (non tra 6 ore). */
    static final long RETRY_MS = 10 * 60_000L;

    /** 0.0.7: installazione in corso (la schermata non rimette la sessione per la guardia). */
    static volatile boolean installing;

    private static void install(Context c, Release r, String net) {
        if (r.apk.isEmpty() || !r.apk.matches("[A-Za-z0-9._/\\-]+\\.apk")) {
            result(c, "✗ nome dell'APK non valido nel catalogo");
            return;
        }
        // 0.0.4: lo scaricamento va in un file parziale per versione e riprende da dove si era fermato (Range)
        String safe = r.version.replaceAll("[^0-9A-Za-z.]", "_");
        File part = new File(c.getCacheDir(), "aggiornamento-" + safe + ".part");
        File[] old = c.getCacheDir().listFiles((d, n) -> n.startsWith("aggiornamento-") && n.endsWith(".part"));
        if (old != null) for (File o : old) if (!o.equals(part)) //noinspection ResultOfMethodCallIgnored
            o.delete();
        // in Wi-Fi senza l'ok per i dati: se la rete passa ai dati ci si ferma e si chiede (regola Wi-Fi/dati)
        boolean meteredOk = net.contains("ok dell'utente") || !Store.askOnMobile(c);
        long started = part.length();
        boolean installing = false;
        try {
            int attempt = 0;
            while (true) {
                try {
                    download(c, RAW + r.apk, part, 64L * 1024 * 1024, meteredOk);
                    break;
                } catch (java.io.FileNotFoundException nf) {
                    throw new IllegalStateException("APK non trovato: " + r.apk);
                } catch (MeteredException me) {
                    pending = r;
                    result(c, "scaricamento di " + r.version + " fermato: la rete è passata ai dati · " + mb(part.length())
                            + " su " + mb(r.size) + " già scaricati · aspetto l'ok, poi riprende da lì");
                    return;
                } catch (java.io.IOException io) {
                    // caduta di rete: al massimo 3 tentativi distanziati (15 s, 45 s), poi il prossimo controllo tra 10 min
                    if (++attempt >= 3 || "nessuna".equals(network(c)) && attempt >= 2) throw io;
                    Store.log(c, "aggiornamento " + r.version + ": rete caduta (" + io.getClass().getSimpleName() + ") a "
                            + mb(part.length()) + ", riprovo tra " + (attempt == 1 ? 15 : 45) + " s");
                    Thread.sleep(attempt == 1 ? 15_000 : 45_000);
                    if (!"wifi".equals(network(c)) && !meteredOk) {
                        pending = r;
                        result(c, "scaricamento di " + r.version + " fermato: niente Wi-Fi · " + mb(part.length()) + " già scaricati · aspetto l'ok");
                        return;
                    }
                }
            }
            long len = part.length();
            if (r.size > 0 && len != r.size) throw new IllegalStateException("peso diverso (" + len + ")");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(part)) {
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) md.update(b, 0, n);
            }
            StringBuilder hex = new StringBuilder();
            for (byte x : md.digest()) hex.append(String.format(Locale.US, "%02x", x & 0xFF));
            if (!r.sha256.isEmpty() && !hex.toString().equalsIgnoreCase(r.sha256)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();   // file rovinato: la prossima volta si riparte da zero
                throw new IllegalStateException("sha256 diverso");
            }
            installing = true;
            // l'originale torna com'era prima di sostituire MG4 Vista
            Original.repair(c, "installazione dell'aggiornamento " + r.version);
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            sp.setSize(len);
            // 0.0.5: «Not allowed to install non-system apps on internal storage». Il firmware MG non permette le app
            // non di sistema sull'archivio scelto "in automatico": si chiede la memoria interna in modo esplicito, come
            // fa MG4 Store (che installa MG4 Vista senza errori): INTERNAL_ONLY + INSTALL_REPLACE_EXISTING (0x2) +
            // INSTALL_INTERNAL (0x10), come "adb install -r". Se il campo non si può impostare si va avanti come prima.
            sp.setInstallLocation(android.content.pm.PackageInfo.INSTALL_LOCATION_INTERNAL_ONLY);
            try {
                java.lang.reflect.Field f = PackageInstaller.SessionParams.class.getField("installFlags");
                f.setInt(sp, f.getInt(sp) | 0x2 | 0x10);
            } catch (Throwable fe) {
                Store.log(c, "aggiornamento: opzioni di installazione non impostate (" + fe.getClass().getSimpleName() + ")");
            }
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (OutputStream o = s.openWrite("mg4vista.apk", 0, len); InputStream in = new FileInputStream(part)) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    s.fsync(o);
                }
                // 0.0.5: l'esito vero arriva a Updater.Esito (prima non lo leggeva nessuno)
                PendingIntent done = PendingIntent.getBroadcast(c, 7, new Intent(ACTION_RESULT).setClass(c, Esito.class)
                        .putExtra("versione", r.version), PendingIntent.FLAG_UPDATE_CURRENT);
                // 0.0.7: l'installazione chiude il processo di proposito: la guardia non deve aprire la telecamera
                // originale come dopo un crash (log f101e6ae del 10/12 12:38: «MG4 Vista si è chiusa mentre mostrava la
                // telecamera»). Il segno del motore si toglie: non è un crash.
                installing = true;
                Guardia.markSession(c, 0);
                Motore.endAll(c, "installazione dell'aggiornamento");
                s.commit(done.getIntentSender());
            }
            result(c, "installazione di " + r.version + " avviata · " + mb(len) + (started > 0 ? " (ripreso da " + mb(started) + ")" : "")
                    + " · rete " + net);
        } catch (java.io.IOException e) {
            // rete caduta: il pezzo resta, il prossimo controllo tra 10 minuti riprende da lì
            Store.setUpdateChecked(c, System.currentTimeMillis() - EVERY_MS + RETRY_MS);
            result(c, "✗ aggiornamento " + r.version + " interrotto (rete): " + mb(part.length()) + " scaricati, riprende tra 10 minuti");
        } catch (Throwable e) {
            result(c, "✗ aggiornamento " + r.version + " non riuscito: " + e.getMessage());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (installing) part.delete();
        }
    }

    /**
     * 0.0.4: scaricamento in un file, ripreso da dove era arrivato (intestazione Range; se il server risponde 200
     * si riparte da zero). Ogni MB controlla la rete: niente rete = IOException, dati senza ok = MeteredException.
     */
    private static void download(Context c, String url, File part, long max, boolean meteredOk) throws Exception {
        long have = part.exists() ? part.length() : 0;
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(60000);
        h.setRequestProperty("User-Agent", "MG4-Vista");
        if (have > 0) h.setRequestProperty("Range", "bytes=" + have + "-");
        try {
            int code = h.getResponseCode();
            if (code == 416 && have > 0) return;              // già tutto scaricato
            if (code == 404) throw new java.io.FileNotFoundException(url);
            boolean append = code == 206 && have > 0;
            if (code != 200 && code != 206) throw new IllegalStateException("HTTP " + code);
            if (!append) have = 0;
            try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(part, append)) {
                byte[] b = new byte[65536];
                int n;
                long tot = have, nextCheck = have + 1_000_000;
                while ((n = in.read(b)) > 0) {
                    tot += n;
                    if (tot > max) throw new IllegalStateException("file troppo grande");
                    o.write(b, 0, n);
                    if (tot >= nextCheck) {
                        nextCheck = tot + 1_000_000;
                        String net = network(c);
                        if ("nessuna".equals(net)) throw new java.io.IOException("rete persa");
                        if ("dati".equals(net) && !meteredOk) throw new MeteredException();
                    }
                }
            }
        } finally {
            h.disconnect();
        }
    }

    static final String ACTION_RESULT = "com.mg4.cam360.AGGIORNATA";

    /** 0.0.5: esito dell'installazione dal sistema: log aggiornamento.esito con il motivo vero. */
    public static final class Esito extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st != PackageInstaller.STATUS_PENDING_USER_ACTION) installing = false;
            String v = i.getStringExtra("versione");
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                Store.put(c, "aggiornamento.esito", (v == null ? "" : v + ": ") + "serve la conferma dell'utente");
                if (confirm != null) try {
                    c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable ignored) {
                }
                return;
            }
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            String out = st == PackageInstaller.STATUS_SUCCESS ? "✓ " + (v == null ? "" : v + " ") + "installata"
                    : "✗ " + (v == null ? "" : v + " ") + "non installata: stato " + st + (msg == null ? "" : " · " + msg);
            Store.put(c, "aggiornamento.esito", out);
            result(c, out);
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
