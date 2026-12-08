package com.mg4.cam360;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Le app originali delle telecamere: com.saicmotor.hmi.aroundview (360°, SWI68 R46…R69, SWI133 R36) e
 * com.saicmotor.evs (sola retrocamera, SWI69 R45, SWI132 R43).
 * <p>
 * 0.0.1 (MG4 Vista) — l'originale non resta MAI bloccata. Il 01/12 sulla SWI68, dopo aver disinstallato la vecchia MG4 360 (stesso pacchetto),
 * retromarcia e tasto 360 non aprivano più niente: il ricevitore della retromarcia dell'originale era rimasto spento
 * (lo stato dei componenti sopravvive alla disinstallazione di chi l'ha cambiato).
 * <p>
 * Strada scelta (la meno invasiva che funziona): resta lo spegnimento del SOLO ricevitore
 * (.car.CarBroadcastReceiver, con DONT_KILL_APP), perché in retromarcia il servizio dell'originale manda il suo
 * broadcast soltanto a lui (broadcast esplicito: non si può intercettare in altro modo), ma diventa una "presa"
 * temporanea:
 * <ul>
 *   <li>si prende solo con il servizio di MG4 Vista vivo e sano (motore non bloccato, dotazione 360°, nessuna altra
 *       app scelta per la retromarcia, guardia collegata) e si registra in un file ({@link #LEASE_FILE});</li>
 *   <li>si lascia (componente a DEFAULT) a ogni spegnimento dell'auto, a ogni arresto del servizio, a ogni crash
 *       (Java: gestore dei crash; nativo: la Guardia nel processo ":guardia" si accorge che il processo principale
 *       è morto), all'avvio prima di riprenderla, all'aggiornamento, con la schermata di disinstallazione o di
 *       "Informazioni app" davanti, e prima del pulsante Disinstalla;</li>
 *   <li>così una disinstallazione dalle impostazioni di Android (che non avvisa l'app) trova quasi sempre la presa già
 *       lasciata; nel caso peggiore (adb, o processo ucciso insieme alla guardia) la ripara il launcher MG4
 *       (rete di sicurezza dalla SWI68 1.0.9) e la riparazione a ogni avvio di MG4 Vista.</li>
 * </ul>
 * L'app della sola retrocamera (com.saicmotor.evs) in questa versione NON si tocca mai: si rimettono a DEFAULT solo
 * componenti spenti trovati alla riparazione (per esempio da versioni vecchie), e solo se non c'è un'altra app delle
 * telecamere che li spegne apposta.
 */
final class Original {
    static final String PKG = "com.saicmotor.hmi.aroundview";
    static final String EVS_PKG = "com.saicmotor.evs";
    static final String ACTIVITY = PKG + ".AVMActivity";
    static final String RECEIVER = PKG + ".car.CarBroadcastReceiver";
    static final String SERVICE = PKG + ".car.CarManagerServer";
    static final String ACTION_SERVICE = "com.saicmotor.hmi.aroundview.carmanagerserver";
    static final String EXTRA_MODE = "com.saicmotor.hmi.aroundview.startAVMActivityMsg";
    /** Presa del ricevitore registrata da MG4 Vista (file, leggibile anche dal processo della guardia). */
    static final String LEASE_FILE = "presa-originale";

    private static volatile String lastStatus = "";

    private Original() {
    }

    static boolean installed(Context c) {
        return appInfo(c) != null;
    }

    static boolean evsInstalled(Context c) {
        try {
            c.getPackageManager().getApplicationInfo(EVS_PKG, PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    static ApplicationInfo appInfo(Context c) {
        try {
            return c.getPackageManager().getApplicationInfo(PKG, PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Per la diagnostica: versione e cartella dell'app originale. */
    static String describe(Context c) {
        return describe(c, PKG);
    }

    static String describeEvs(Context c) {
        return describe(c, EVS_PKG);
    }

    private static String describe(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            ApplicationInfo ai = pi.applicationInfo;
            return pi.versionName + " (" + pi.versionCode + ") " + (ai != null ? ai.sourceDir : "");
        } catch (Throwable e) {
            return "non installata";
        }
    }

    /** true se il ricevitore della retromarcia dell'originale è spento. */
    static boolean receiverOff(Context c) {
        try {
            int s = c.getPackageManager().getComponentEnabledSetting(new ComponentName(PKG, RECEIVER));
            return s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- presa temporanea del ricevitore

    private static File leaseFile(Context c) {
        return new File(c.getApplicationContext().createDeviceProtectedStorageContext().getFilesDir(), LEASE_FILE);
    }

    /** La presa è di MG4 Vista (ricevitore spento da lei). */
    static boolean leaseHeld(Context c) {
        return leaseFile(c).exists();
    }

    /** Prende la presa: spegne il solo ricevitore della retromarcia dell'originale. */
    static synchronized boolean take(Context c, String why) {
        // 0.0.5 (strada sicura): MG4 Vista non spegne più il ricevitore della retromarcia dell'originale. Un processo
        // ucciso di colpo (sospensione dell'infotainment, 08/12 sull'auto di Ernesto) non può riaccenderlo, e allora in R
        // non compariva niente. Ora l'originale resta sempre accesa e MG4 Vista si mette davanti a lei.
        if (TAKE_DISABLED) {
            once(c, "ricevitore dell'originale lasciato acceso: MG4 Vista si mette davanti all'originale (" + why + ")");
            return false;
        }
        if (!installed(c)) return false;
        if (receiverOff(c) && !leaseHeld(c)) {
            // 0.0.4: spento da qualcun altro (un'altra app 360, o rimasto spento da un'app tolta): non lo si fa proprio,
            // così al rilascio non lo si riaccende di nascosto. MG4 Vista si apre lo stesso in retromarcia.
            once(c, "ricevitore già spento da altri: non lo prendo (la retromarcia apre MG4 Vista lo stesso)");
            return false;
        }
        try {
            File f = leaseFile(c);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write((System.currentTimeMillis() + " " + why).getBytes("UTF-8"));
            }
            if (!receiverOff(c)) {
                c.getPackageManager().setComponentEnabledSetting(new ComponentName(PKG, RECEIVER),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            }
            Store.put(c, "360.originale", "ricevitore della retromarcia spento da MG4 Vista finché è sana (" + why + ")");
            return true;
        } catch (Throwable e) {
            Store.put(c, "360.originale", "presa non riuscita: " + e);
            release(c, "presa non riuscita");
            return false;
        }
    }

    /**
     * Lascia la presa: ricevitore a DEFAULT (come di fabbrica). Lo rimette a DEFAULT se l'aveva spento MG4 Vista,
     * oppure se è spento senza che ci sia un'altra app delle telecamere a volerlo così (avanzo di versioni vecchie).
     */
    static synchronized void release(Context c, String why) {
        release(c, why, false);
    }

    /**
     * force = richiesta esplicita dell'utente (pulsante Disinstalla): il ricevitore spento senza un'altra app che lo
     * spieghi si rimette a DEFAULT anche se non l'aveva spento MG4 Vista. Senza force (0.0.4, scelta di Ernesto del
     * 07/12) non si tocca: si propone la riaccensione ({@link Riaccensione}) e si riaccende solo con l'ok.
     */
    static synchronized void release(Context c, String why, boolean force) {
        boolean ours = leaseHeld(c);
        //noinspection ResultOfMethodCallIgnored
        leaseFile(c).delete();
        if (!installed(c)) return;
        boolean off = receiverOff(c);
        if (!off) {
            if (ours) Store.put(c, "360.originale", "presa lasciata (" + why + "): ricevitore già a DEFAULT");
            return;
        }
        if (!ours && Convivenza.other(c) != null) {
            once(c, "ricevitore spento da un'altra app (" + Convivenza.other(c) + "): non lo tocco");
            return;
        }
        if (!ours && !force) {
            once(c, "ricevitore spento senza un'altra app che lo spieghi: lo riaccendo solo con l'ok (" + why + ")");
            Riaccensione.request(c);
            return;
        }
        try {
            c.getPackageManager().setComponentEnabledSetting(new ComponentName(PKG, RECEIVER),
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
            Store.put(c, "360.originale", "ricevitore della retromarcia rimesso a DEFAULT (" + why + ")");
        } catch (Throwable e) {
            Store.put(c, "360.originale", "ERRORE nel rimettere il ricevitore a DEFAULT (" + why + "): " + e);
        }
    }

    /**
     * Riparazione completa (avvio, aggiornamento, pulsante Disinstalla, verifica): app e TUTTI i componenti delle due
     * app originali a DEFAULT. Non si fa se c'è un'altra app delle telecamere (spegne dei pezzi apposta: rimetterli
     * faceva "la guerra" tra le app, come ha visto il launcher 1.1.0), tranne il ricevitore preso da MG4 Vista.
     * Restituisce quanti componenti ha rimesso.
     */
    static synchronized int repair(Context c, String why) {
        return repair(c, why, false);
    }

    /**
     * 0.0.4: senza force la riparazione rilascia solo la presa di MG4 Vista; se restano pezzi dell'originale spenti
     * senza un'altra app installata che lo spieghi (per esempio un'app 360 tolta) si propone la riaccensione e si
     * aspetta l'ok dell'utente. Con force (pulsante Disinstalla, scelta esplicita) si rimette tutto a DEFAULT.
     */
    static synchronized int repair(Context c, String why, boolean force) {
        release(c, why, force);
        if (Convivenza.other(c) != null) {
            once(c, "riparazione saltata (" + why + "): c'è " + Convivenza.other(c));
            return 0;
        }
        if (!force) {
            if (!disabled(c, PKG).isEmpty() || !disabled(c, EVS_PKG).isEmpty()) Riaccensione.request(c);
            return 0;
        }
        int n = repairPackage(c, PKG) + repairPackage(c, EVS_PKG);
        if (n > 0) Store.put(c, "360.originale", n + " componenti delle app originali rimessi a DEFAULT (" + why + ")");
        return n;
    }

    /** 0.0.4: riaccensione dopo l'ok dell'utente: app e componenti delle due app originali a DEFAULT. */
    static synchronized int relight(Context c) {
        return repairPackage(c, PKG) + repairPackage(c, EVS_PKG);
    }

    /** 0.0.4: la schermata dell'originale è attiva (app e AVMActivity non spente). */
    static boolean screenOn(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            int app = pm.getApplicationEnabledSetting(PKG);
            if (app != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && app != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return false;
            return pm.getComponentEnabledSetting(new ComponentName(PKG, ACTIVITY)) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable e) {
            return false;
        }
    }

    private static volatile String lastOnce = "";

    /** 0.0.5: la presa del ricevitore non si fa più (strada sicura). Il codice resta per rilasciare quella vecchia. */
    static final boolean TAKE_DISABLED = true;

    /** Riga 360.originale scritta solo quando cambia (release e take si chiamano spesso). */
    private static void once(Context c, String line) {
        if (line.equals(lastOnce)) return;
        lastOnce = line;
        Store.put(c, "360.originale", line);
    }

    private static int repairPackage(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        int n = 0;
        try {
            int app = pm.getApplicationEnabledSetting(pkg);
            if (app == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || app == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || app == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
                pm.setApplicationEnabledSetting(pkg, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
                n++;
            }
        } catch (Throwable ignored) {
            return 0;   // non installata
        }
        for (ComponentName cn : components(pm, pkg)) {
            try {
                if (pm.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    pm.setComponentEnabledSetting(cn, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
                    n++;
                }
            } catch (Throwable ignored) {
            }
        }
        return n;
    }

    private static List<ComponentName> components(PackageManager pm, String pkg) {
        List<ComponentName> out = new ArrayList<>();
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                    | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS | PackageManager.MATCH_DISABLED_COMPONENTS);
            ComponentInfo[][] all = {pi.activities, pi.services, pi.receivers, pi.providers};
            for (ComponentInfo[] group : all) {
                if (group == null) continue;
                for (ComponentInfo ci : group) out.add(new ComponentName(pkg, ci.name));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Componenti spenti di un'app originale (per il log e la verifica). */
    static List<String> disabled(Context c, String pkg) {
        List<String> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        try {
            int app = pm.getApplicationEnabledSetting(pkg);
            if (app != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && app != PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
                out.add("app");
        } catch (Throwable e) {
            return out;
        }
        for (ComponentName cn : components(pm, pkg)) {
            try {
                if (pm.getComponentEnabledSetting(cn) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
                    out.add(cn.getClassName().replace(pkg, ""));
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** Stato delle app originali per la riga 360.originale (si scrive solo quando cambia). */
    static String status(Context c) {
        StringBuilder sb = new StringBuilder();
        if (installed(c)) {
            List<String> off = disabled(c, PKG);
            sb.append("360: installata, ");
            if (off.isEmpty()) sb.append("tutto attivo");
            else sb.append("spenti ").append(off).append(leaseHeld(c) ? " (presa di MG4 Vista)" : "");
        } else sb.append("360: non installata");
        if (evsInstalled(c)) {
            List<String> off = disabled(c, EVS_PKG);
            sb.append(" · retrocamera: installata, ").append(off.isEmpty() ? "tutto attivo" : "spenti " + off);
        }
        return sb.toString();
    }

    /** Scrive 360.originale se lo stato è cambiato. */
    static void logStatus(Context c) {
        String s = status(c);
        if (!s.equals(lastStatus)) {
            lastStatus = s;
            Store.put(c, "360.originale", s);
        }
    }

    /** Vecchio nome (0.2.x–0.3.1): ora decide la salute del servizio ({@link ReverseService}). */
    static void applyTakeover(Context c) {
        if (!Store.takeover(c) || Store.engineBlocked(c) || !Dotazione.is360(c) || Convivenza.otherOwnsReverse(c)) release(c, "impostazione o motore");
        else ReverseService.requestCheck(c);
    }

    /** Avvia il servizio dell'originale (la sua schermata non si apre se il servizio non è partito). */
    static void startService(Context c) {
        try {
            Intent i = new Intent(ACTION_SERVICE);
            i.setComponent(new ComponentName(PKG, SERVICE));
            c.startForegroundService(i);
        } catch (Throwable e) {
            Store.log(c, "servizio originale: " + e);
        }
    }

    /**
     * Ripiego: apre la 360 originale. mode come l'originale: 1 retro, 2 sinistra, 3 destra, altro = come decide lei.
     * Prima lascia la presa (ricevitore a DEFAULT: da qui in poi la retromarcia va comunque all'originale finché il
     * servizio non ha ricontrollato la salute) e avvia il servizio dell'originale. Riga 360.ripiego con il motivo.
     */
    static void open(Context c, int mode, String why) {
        open(c, mode, why, false);
    }

    /** now = true: tutto subito, senza attesa sul thread principale (gestore dei crash: il thread può essere morto). */
    static void open(Context c, int mode, String why, boolean now) {
        Context app = c.getApplicationContext();
        Store.put(app, "360.ripiego", "apro la telecamera originale: " + why + " (vista " + mode + ")");
        if (!installed(app)) {
            Store.put(app, "360.ripiego", "app 360 originale non installata: niente da aprire");
            return;
        }
        release(app, "ripiego: " + why);
        startService(app);
        Runnable go = () -> {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(PKG, ACTIVITY));
                if (mode == 1 || mode == 2 || mode == 3) i.putExtra(EXTRA_MODE, mode);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
            } catch (Throwable e) {
                Store.put(app, "360.ripiego", "apertura originale fallita: " + e);
            }
        };
        if (now) {
            go.run();
            return;
        }
        // 0.0.2: l'originale si apre solo a telecamere libere (al massimo 2,5 s di attesa), altrimenti fallirebbe
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                Thread.sleep(450);   // il suo servizio deve partire
                while (AvmEngine.camerasOpen() > 0 && System.currentTimeMillis() - t0 < 2500) Thread.sleep(50);
            } catch (InterruptedException ignored) {
            }
            if (AvmEngine.camerasOpen() > 0) Store.put(app, "360.ripiego", "telecamere ancora occupate dopo 2,5 s: apro lo stesso");
            new Handler(Looper.getMainLooper()).post(go);
        }, "mg4-vista-ripiego").start();
    }

    // ---------------------------------------------------------------- come AVMActivity dell'originale

    static final String ACTION_360_START = PKG + ".ACTION_START", ACTION_360_STOP = PKG + ".ACTION_STOP";

    /** Avviso a tutto il sistema che la 360 usa le telecamere (true) o le ha lasciate (false), come l'originale. */
    static void announce(Context c, boolean start) {
        try {
            c.sendBroadcast(new Intent(start ? ACTION_360_START : ACTION_360_STOP));
            Store.log(c, "avviso di sistema: " + (start ? "ACTION_START" : "ACTION_STOP"));
        } catch (Throwable e) {
            Store.log(c, "avviso di sistema non inviato: " + e);
        }
    }

    /** persist.sys.screen_360: true quando la schermata 360 è aperta, false quando si chiude (come l'originale). */
    static void screen360(Context c, boolean on) {
        try {
            Class.forName("android.os.SystemProperties").getMethod("set", String.class, String.class)
                    .invoke(null, "persist.sys.screen_360", on ? "true" : "false");
        } catch (Throwable e) {
            Store.log(c, "persist.sys.screen_360 non impostata: " + e.getCause());
        }
    }

    /** Chiamata di emergenza in primo piano: l'originale in quel caso non chiude le telecamere. */
    static boolean eCallOnTop(Context c) {
        try {
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t =
                    ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(5);
            return t != null && !t.isEmpty() && t.get(0).topActivity != null
                    && "com.saicmotor.hmi.btcall.ECallActivity".equals(t.get(0).topActivity.getClassName());
        } catch (Throwable e) {
            return false;
        }
    }

}
