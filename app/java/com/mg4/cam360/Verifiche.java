package com.mg4.cam360;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import java.io.File;
import java.util.zip.ZipFile;

/**
 * 0.0.1: controlli automatici a ogni avvio del servizio, con esito nei log (✓ / ✗ / "non disponibile"):
 * verifica.originale (0.0.4: ✓ attiva / neutra «gestita da altra app» / ✗ solo senza spiegazione), verifica.riaccensione,
 * verifica.ripiego, verifica.motore, verifica.viste, verifica.sensori, verifica.anteprima,
 * verifica.sentinella, verifica.aggiornamenti (0.0.3: verifica.vistaRuote solo "non disponibile" senza 360°: il ✓/✗ lo
 * scrivono il test automatico e la schermata). Solo letture: niente telecamere aperte (quello lo fa il test automatico).
 */
final class Verifiche {
    static volatile boolean running;

    private Verifiche() {
    }

    static void runAsync(Context c, CarData car, String why) {
        if (running) return;
        running = true;
        Context ctx = c.getApplicationContext();
        new Thread(() -> {
            try {
                run(ctx, car, why);
            } catch (Throwable e) {
                Store.log(ctx, "verifiche: errore " + e);
            } finally {
                running = false;
            }
        }, "mg4-vista-verifiche").start();
    }

    /** verifica.originale (0.0.4: usata anche subito dopo la riaccensione). */
    static void originale(Context c, int dot) {
        // originale: installata e con tutti i componenti attivi (a parte il ricevitore preso da MG4 Vista mentre è sana)
        if (dot == Dotazione.D360) {
            java.util.List<String> off = Original.disabled(c, Original.PKG);
            boolean onlyLease = off.size() == 1 && off.get(0).endsWith("CarBroadcastReceiver") && Original.leaseHeld(c);
            if (off.isEmpty()) Store.put(c, "verifica.originale", "✓ 360 originale installata, tutto attivo: la retromarcia arriva all'originale"
                    + (ReverseService.running() ? " e MG4 Vista si mette davanti" : ""));
            else if (onlyLease) Store.put(c, "verifica.originale", "✓ 360 originale installata, ricevitore preso da una versione vecchia di MG4 Vista: lo lascio subito");
            // 0.0.4: spenta da un'altra app 360 installata = riga neutra (la gestisce lei)
            else if (Convivenza.other(c) != null) Store.put(c, "verifica.originale", "spenta da un'altra app ("
                    + Convivenza.otherLabel(c) + ", " + Convivenza.other(c) + "): la gestisce lei · spenti " + off);
            // 0.0.5: spenta senza spiegazione ma MG4 Vista ascolta la marcia: in R si apre MG4 Vista (✓), proposta di riaccensione
            else if (ReverseService.running() && Store.takeover(c) && !Store.engineBlocked(c)) Store.put(c, "verifica.originale",
                    "✓ spenti " + off + " senza un'altra app che lo spieghi, ma MG4 Vista ascolta la marcia: in R si apre lei · proposta di riaccensione");
            else Store.put(c, "verifica.originale", "✗ spenti " + off + " e nessuno ascolta la marcia: proposta di riaccensione");
        } else if (dot == Dotazione.REAR) {
            java.util.List<String> off = Original.disabled(c, Original.EVS_PKG);
            Store.put(c, "verifica.originale", off.isEmpty() ? "✓ retrocamera originale installata, tutto attivo (MG4 Vista non la tocca)"
                    : Convivenza.other(c) != null ? "spenta da un'altra app (" + Convivenza.otherLabel(c) + ", " + Convivenza.other(c)
                    + "): la gestisce lei · spenti " + off
                    : "✗ retrocamera originale con spenti " + off + " senza un'altra app che lo spieghi: proposta di riaccensione");
        } else Store.put(c, "verifica.originale", "non disponibile: nessuna app delle telecamere originale");
    }

    /**
     * 0.0.5: verifica.retromarcia = chi riceve la R adesso. ✓ se arriva a qualcuno (MG4 Vista in ascolto o originale
     * accesa), neutra se la gestisce un'altra app, ✗ solo se l'originale è spenta e nessuno ascolta la marcia.
     */
    static void retromarcia(Context c) {
        try {
            int dot = Dotazione.get(c);
            boolean listening = ReverseService.running() && Store.takeover(c) && !Store.engineBlocked(c) && dot == Dotazione.D360
                    && !Convivenza.otherOwnsReverse(c);
            boolean origOn;
            String what;
            if (dot == Dotazione.REAR) {
                origOn = Original.disabled(c, Original.EVS_PKG).isEmpty();
                what = "retrocamera originale";
            } else {
                origOn = Original.installed(c) && !Original.receiverOff(c);
                what = "360 originale";
            }
            String line;
            if (Convivenza.otherOwnsReverse(c)) line = "altra app " + Convivenza.otherLabel(c) + " (" + Convivenza.other(c) + ")"
                    + (origOn ? ", " + what + " accesa" : "");
            else if (listening && origOn) line = "✓ MG4 Vista in ascolto (si mette davanti all'originale) · " + what + " accesa";
            else if (listening) line = "✓ MG4 Vista in ascolto · " + what + " spenta (proposta di riaccensione)";
            else if (origOn) line = "✓ " + what + " accesa" + (ReverseService.running() ? " (MG4 Vista non la sostituisce: "
                    + Convivenza.reverseOpens(c) + ")" : " (servizio di MG4 Vista fermo)");
            else line = "✗ NESSUNO: " + what + " spenta e MG4 Vista non ascolta la marcia";
            Store.put(c, "verifica.retromarcia", line);
        } catch (Throwable e) {
            Store.put(c, "verifica.retromarcia", "non disponibile: " + e.getClass().getSimpleName());
        }
    }

    private static void run(Context c, CarData car, String why) {
        Store.log(c, "verifiche (" + why + ")");
        int dot = Dotazione.get(c);

        originale(c, dot);
        // 0.0.4: riaccensione dell'originale (ultima proposta ed esito)
        Store.put(c, "verifica.riaccensione", Riaccensione.verify(c));
        // 0.0.5: chi riceve la retromarcia adesso
        retromarcia(c);
        // 0.0.6: avviso di sicurezza
        Avviso.check(c);

        // ripiego: l'originale si può aprire (attività esportata e servizio presenti)
        if (dot == Dotazione.D360) {
            boolean act = false, svc = false;
            try {
                c.getPackageManager().getActivityInfo(new android.content.ComponentName(Original.PKG, Original.ACTIVITY), 0);
                act = true;
                c.getPackageManager().getServiceInfo(new android.content.ComponentName(Original.PKG, Original.SERVICE), 0);
                svc = true;
            } catch (Throwable ignored) {
            }
            Store.put(c, "verifica.ripiego", act && svc ? "✓ schermata e servizio dell'originale apribili · guardia e gestore dei crash attivi"
                    : "✗ originale non apribile (schermata " + act + ", servizio " + svc + ")");
        } else Store.put(c, "verifica.ripiego", dot == Dotazione.REAR ? "✓ in retromarcia lavora sempre l'originale (sola retrocamera)" : "non disponibile");

        // motore: librerie e calibrazione presenti (senza caricarle)
        if (dot == Dotazione.D360) {
            String m = engineFiles(c);
            Store.put(c, "verifica.motore", (Store.engineBlocked(c) ? "✗ bloccato: " + Store.engineError(c) : m) + " · " + Motore.describe(c));
        } else if (dot == Dotazione.REAR) {
            Store.put(c, "verifica.motore", "✓ retrocamera Camera2: " + RearCam.describeAll(c));
        } else Store.put(c, "verifica.motore", "non disponibile");

        // viste
        Store.put(c, "verifica.viste", dot == Dotazione.D360 ? "✓ 360°: anteriore, posteriore, sinistra, destra, dall'alto, ruote"
                : dot == Dotazione.REAR ? "✓ solo posteriore: immagine posteriore, linee, sensori (nascoste: dall'alto, laterali, ruote, anteprima)"
                : "non disponibile: telecamera non riconosciuta, resta l'originale");
        // 0.0.3: la vista ruote si verifica davvero (con le immagini) nel test automatico e all'apertura della vista
        if (dot != Dotazione.D360) Store.put(c, "verifica.vistaRuote", "non disponibile: serve la 360°");

        // sensori
        int st = car.ready() ? car.getInt(CarData.PDC_STATUS) : CarData.NONE;
        int r0 = car.ready() ? car.getInt(CarData.PDC_REAR[0]) : CarData.NONE;
        int f0 = car.ready() ? car.getInt(CarData.PDC_FRONT[0]) : CarData.NONE;
        Store.put(c, "verifica.sensori", r0 == CarData.NONE && f0 == CarData.NONE ? "non disponibile: sensori non leggibili"
                : "✓ stato " + st + " · posteriori " + (r0 != CarData.NONE ? "sì" : "no") + " · anteriori " + (f0 != CarData.NONE ? "sì" : "no"));

        // anteprima
        Store.put(c, "verifica.anteprima", dot != Dotazione.D360 ? "non disponibile: serve la 360°"
                : !Store.preview(c) ? "non disponibile: spenta nelle impostazioni"
                : "✓ servizio pronto (API " + Anteprima.API_VERSION + ", permesso com.mg4.cam360.permission.ANTEPRIMA)");

        // 0.0.8: presa sul ricevitore dell'originale e «lascia la presa» per Store e Task Manager
        if (dot == Dotazione.D360) Store.put(c, "verifica.presa", Presa.describe(c));
        // 0.0.8: aggiornamento in attesa di MG4 Store
        if (!Updater.storeNeeded(c).isEmpty()) Store.put(c, "aggiornamento.store", "in attesa: " + Updater.storeNeeded(c)
                + " da installare da MG4 Store · " + (Updater.storeCanInstall(c) ? "lo Store sa installare per conto di MG4 Vista"
                : Updater.storeInstalled(c) ? "MG4 Store troppo vecchio (serve 0.4.4)" : "MG4 Store non installato"));
        // sentinella (requisiti) e aggiornamenti
        Sentinella.check(c, car);
        Updater.checkAsync(c, true);
        Original.logStatus(c);
        Convivenza.otherOwnsReverse(c);
    }

    private static String engineFiles(Context c) {
        ApplicationInfo ai = Original.appInfo(c);
        if (ai == null) return "✗ app 360 originale non installata";
        StringBuilder miss = new StringBuilder();
        try (ZipFile z = new ZipFile(ai.sourceDir)) {
            for (String n : new String[]{"libArcSoftAVM.so", "libavmJni.so"}) {
                boolean in = z.getEntry("lib/arm64-v8a/" + n) != null
                        || (ai.nativeLibraryDir != null && new File(ai.nativeLibraryDir, n).exists());
                if (!in) miss.append(n).append(' ');
            }
        } catch (Throwable e) {
            return "✗ APK originale non leggibile: " + e.getClass().getSimpleName();
        }
        boolean calib = new File("/configure/camera_calibdata.bin").canRead();
        if (miss.length() > 0) return "✗ mancano " + miss.toString().trim();
        return "✓ librerie dell'originale presenti · calibrazione dell'auto " + (calib ? "leggibile" : "non leggibile (si usa quella di fabbrica)")
                + (Store.engineOk(c).isEmpty() ? "" : " · ultimo avvio riuscito " + Store.engineOk(c));
    }
}
