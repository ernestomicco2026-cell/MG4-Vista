package com.mg4.cam360;

import android.app.Application;
import android.content.Context;

/**
 * 0.0.1: gestore dei crash Java del processo principale. Prima che il processo muoia: presa sull'originale lasciata
 * (ricevitore della retromarcia a DEFAULT) e, se MG4 Vista stava mostrando la telecamera aperta dall'auto, apertura
 * della telecamera originale. Poi il crash prosegue come sempre (il servizio riparte da solo e ricontrolla la salute).
 * I crash nativi (motore delle telecamere) non passano di qui: li vede la {@link Guardia}.
 */
public final class VistaApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (processName().endsWith(":guardia")) return;
        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                Context c = getApplicationContext();
                Store.put(c, "360.ripiego", "crash di MG4 Vista (" + e.getClass().getSimpleName() + " in " + t.getName() + ")");
                Original.release(c, "crash");
                Motore.end(c, null);   // 0.0.7: un crash Java ha la sua regola (2 in 10 minuti), non vale come crash del motore
                // due crash in 10 minuti: MG4 Vista si ferma fino alla prossima accensione (in retromarcia l'originale)
                if (Store.noteCrash(c) >= 2) Store.blockEngine(c, "arresto ripetuto di MG4 Vista (" + e.getClass().getSimpleName() + ")");
                // 0.0.2: l'originale non si apre da qui (le telecamere sono ancora di questo processo e la troverebbe
                // occupate): la apre la Guardia appena il processo è morto, leggendo la sessione rimasta aperta
                if (Guardia.recentSession(c) > 0) Store.put(c, "360.ripiego", "crash durante la telecamera: la apre la guardia");
            } catch (Throwable ignored) {
            }
            if (before != null) before.uncaughtException(t, e);
        });
        // 0.0.5: risveglio dell'infotainment senza BOOT_COMPLETED (sospensione): schermo acceso o sbloccato → il
        // servizio riparte se manca. E il controllo periodico (JobScheduler, ogni 15 minuti).
        Risveglio.register(this);
        Sterzo.migrate(this);   // 0.0.6: una volta sola
        Risveglio.schedule(this);
    }

    private static String processName() {
        try {
            byte[] b = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("/proc/self/cmdline"));
            int n = 0;
            while (n < b.length && b[n] != 0) n++;
            return new String(b, 0, n, "UTF-8");
        } catch (Throwable e) {
            return "";
        }
    }
}
