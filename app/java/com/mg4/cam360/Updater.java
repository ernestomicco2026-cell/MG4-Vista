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
            clearShared(c);   // 0.0.8: la copia per lo Store non serve più
            Store.sp(c).edit().remove("aggiornaDaStore").apply();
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
    private static volatile long installingSince;

    /**
     * 0.0.8: installazione in corso da meno di 2 minuti. Oltre, o se l'installazione fallisce, la guardia torna a
     * proteggere la schermata come sempre (mai un blocco della protezione rimasto acceso per errore).
     */
    static boolean installingNow() {
        return installing && System.currentTimeMillis() - installingSince < 120_000;
    }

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
        boolean committed = false;   // 0.0.8: prima si chiamava «installing» e copriva Updater.installing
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
            // 0.0.8: copia condivisa del file controllato, per MG4 Store se l'installazione da sola non riesce
            share(c, part, r, hex.toString());
            committed = true;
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
                installingSince = System.currentTimeMillis();
                Updater.installing = true;   // 0.0.8: ora è davvero il campo statico (nella 0.0.7 no)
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
            Updater.installing = false;
            result(c, "✗ aggiornamento " + r.version + " non riuscito: " + e.getMessage());
            // 0.0.8: se il file era già controllato, si chiede a MG4 Store
            if (committed) viaStore(c, "installazione da sola non partita: " + e.getMessage());
        } finally {
            //noinspection ResultOfMethodCallIgnored
            if (committed) part.delete();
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
            // 0.0.8: installazione da sola non riuscita (per esempio «Not allowed to install non-system apps on
            // internal storage», 0.0.4): si chiede a MG4 Store, che installa le app MG4 senza questo errore
            if (st != PackageInstaller.STATUS_SUCCESS) viaStore(c, "installazione da sola non riuscita: stato " + st + (msg == null ? "" : " · " + msg));
        }
    }

    // ---------------------------------------------------------------- 0.0.8: MG4 Store di riserva

    static final String STORE_PKG = "com.mg4.store", ACTION_STORE_INSTALL = "com.mg4.store.action.INSTALLA",
            ACTION_STORE_RESULT = "com.mg4.cam360.action.ESITO_STORE", PERM_UPDATE = "com.mg4.cam360.permission.AGGIORNA";

    static File sharedDir(Context c) {
        File d = new File(c.getFilesDir(), "aggiornamenti");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Il file controllato diventa files/aggiornamenti/MG4-Vista-<versione>.apk (uno solo alla volta). */
    private static File share(Context c, File part, Release r, String sha) {
        try {
            String name = "MG4-Vista-" + r.version + ".apk";
            if (!ApkCondiviso.validName(name)) return null;
            clearShared(c);
            File f = new File(sharedDir(c), name);
            java.nio.file.Files.copy(part.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Store.sp(c).edit().putString("aggiornamentoFile", name).putString("aggiornamentoSha", sha)
                    .putString("aggiornamentoVersione", r.version).putLong("aggiornamentoDim", f.length()).apply();
            return f;
        } catch (Throwable e) {
            Store.log(c, "aggiornamento: copia per MG4 Store non riuscita (" + e.getClass().getSimpleName() + ")");
            return null;
        }
    }

    private static void clearShared(Context c) {
        File[] fs = sharedDir(c).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    /** MG4 Store installato con il ricevitore per l'installazione per conto di MG4 Vista (Store 0.4.4 e successivi). */
    static boolean storeCanInstall(Context c) {
        try {
            Intent i = new Intent(ACTION_STORE_INSTALL).setPackage(STORE_PKG);
            return !c.getPackageManager().queryBroadcastReceivers(i, 0).isEmpty();
        } catch (Throwable e) {
            return false;
        }
    }

    static boolean storeInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(STORE_PKG, 0);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * Chiede a MG4 Store di installare l'APK già scaricato e controllato (intent esplicito, docs/STORE-INSTALLA.md).
     * Se lo Store non c'è o è troppo vecchio: avviso «Aggiorna da MG4 Store» (notifica e riga in Sistema).
     */
    static void viaStore(Context c, String why) {
        android.content.SharedPreferences sp = Store.sp(c);
        String name = sp.getString("aggiornamentoFile", ""), ver = sp.getString("aggiornamentoVersione", "");
        File f = name.isEmpty() ? null : new File(sharedDir(c), name);
        if (f == null || !f.isFile()) {
            Store.put(c, "aggiornamento.store", "✗ nessun file controllato da passare a MG4 Store (" + why + ")");
            return;
        }
        if (!storeCanInstall(c)) {
            sp.edit().putString("aggiornaDaStore", ver).apply();
            Store.put(c, "aggiornamento.store", "✗ " + (storeInstalled(c) ? "MG4 Store troppo vecchio (serve 0.4.4)" : "MG4 Store non installato")
                    + ": avviso «Aggiorna da MG4 Store» · " + why);
            notifyStore(c, ver);
            return;
        }
        try {
            PendingIntent reply = PendingIntent.getBroadcast(c, 8, new Intent(ACTION_STORE_RESULT).setClass(c, StoreEsito.class)
                    .putExtra("versione", ver), PendingIntent.FLAG_UPDATE_CURRENT);
            Intent i = new Intent(ACTION_STORE_INSTALL).setPackage(STORE_PKG)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra("pacchetto", c.getPackageName())
                    .putExtra("versione", ver)
                    .putExtra("sha256", sp.getString("aggiornamentoSha", ""))
                    .putExtra("dimensione", f.length())
                    .putExtra("uri", ApkCondiviso.uri(name).toString())
                    .putExtra("risposta", reply);
            c.sendBroadcast(i, PERM_UPDATE);
            sp.edit().remove("aggiornaDaStore").apply();
            Store.put(c, "aggiornamento.store", "richiesta a MG4 Store: installa " + ver + " (" + mb(f.length()) + ") · " + why);
        } catch (Throwable e) {
            sp.edit().putString("aggiornaDaStore", ver).apply();
            Store.put(c, "aggiornamento.store", "✗ richiesta a MG4 Store non inviata (" + e.getClass().getSimpleName() + "): avviso «Aggiorna da MG4 Store»");
            notifyStore(c, ver);
        }
    }

    /** Versione da installare da MG4 Store (avviso in Sistema), o "". */
    static String storeNeeded(Context c) {
        return Store.sp(c).getString("aggiornaDaStore", "");
    }

    /** Apre MG4 Store (pulsante dell'avviso). */
    static boolean openStore(Context c) {
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(STORE_PKG);
            if (i == null) return false;
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Store.put(c, "aggiornamento.store", "MG4 Store aperto dall'avviso");
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private static void notifyStore(Context c, String ver) {
        try {
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            nm.createNotificationChannel(new android.app.NotificationChannel("aggiornamenti", L.s(R.string.h_updates),
                    android.app.NotificationManager.IMPORTANCE_DEFAULT));
            Intent open = c.getPackageManager().getLaunchIntentForPackage(STORE_PKG);
            android.app.Notification.Builder b = new android.app.Notification.Builder(c, "aggiornamenti")
                    .setSmallIcon(R.drawable.ic_cam360).setContentTitle(L.s(R.string.u_store_title))
                    .setContentText(L.f(R.string.u_store_sub, ver)).setAutoCancel(true);
            if (open != null) b.setContentIntent(PendingIntent.getActivity(c, 9, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_UPDATE_CURRENT));
            nm.notify(362, b.build());
        } catch (Throwable ignored) {
        }
    }

    /** Risposta di MG4 Store (extra "esito": ok, in_corso, errore, rifiutato; "messaggio"). */
    public static final class StoreEsito extends android.content.BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            String e = i.getStringExtra("esito"), m = i.getStringExtra("messaggio"), v = i.getStringExtra("versione");
            boolean ok = "ok".equals(e) || "in_corso".equals(e);
            if (!ok) {
                Store.sp(c).edit().putString("aggiornaDaStore", v == null ? "" : v).apply();
                notifyStore(c, v == null ? "" : v);
            }
            Store.put(c, "aggiornamento.store", (ok ? "✓ " : "✗ ") + "MG4 Store: " + e + (m == null ? "" : " · " + m)
                    + (ok ? "" : " · avviso «Aggiorna da MG4 Store»"));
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
