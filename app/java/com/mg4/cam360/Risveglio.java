package com.mg4.cam360;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

/**
 * 0.0.5: il servizio della retromarcia riparte sempre.
 * <ul>
 *   <li>accensione: BOOT_COMPLETED / LOCKED_BOOT_COMPLETED, aggiornamento: MY_PACKAGE_REPLACED ({@link BootReceiver});</li>
 *   <li>risveglio dalla sospensione senza BOOT_COMPLETED: SCREEN_ON e USER_PRESENT, registrati dal processo
 *       ({@link VistaApp}; non si possono mettere nel manifest);</li>
 *   <li>controllo periodico leggero: JobScheduler ogni 15 minuti (il minimo di Android), che lo riavvia se manca;</li>
 *   <li>servizio in primo piano con START_STICKY (c'era già).</li>
 * </ul>
 * Se il processo viene chiuso di colpo nessuno di questi può aiutare subito: per questo dalla 0.0.5 il ricevitore
 * dell'originale resta sempre acceso ({@link Original#TAKE_DISABLED}) e la retromarcia apre comunque una telecamera.
 * Log 360.risveglio, verifica.risveglio.
 */
final class Risveglio {
    static final int JOB_ID = 3605;

    private Risveglio() {
    }

    private static boolean registered;

    static synchronized void register(Context c) {
        if (registered) return;
        registered = true;
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_USER_PRESENT);
            c.getApplicationContext().registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context cc, Intent i) {
                    String a = i.getAction() == null ? "" : i.getAction();
                    wake(cc, a.substring(a.lastIndexOf('.') + 1));
                }
            }, f);
        } catch (Throwable e) {
            Store.log(c, "risveglio: ricevitore dello schermo non registrato " + e);
        }
    }

    /** Schermo acceso, sbloccato o controllo periodico: il servizio riparte se manca. */
    static void wake(Context c, String why) {
        if (ReverseService.running()) {
            if (why.startsWith("controllo")) return;   // il controllo periodico non scrive niente se va tutto bene
            // servizio vivo: una riga sola, senza riavvio (lo schermo si accende a ogni risveglio)
            Store.put(c, "360.risveglio", why + ": servizio già attivo · ricevitore dell'originale " + receiver(c));
            return;
        }
        ReverseService.start(c, why);
    }

    /** Scritta dal servizio al suo avvio (o se l'avvio non riesce). */
    static void note(Context c, String why, boolean started) {
        String line = why + ": servizio " + (started ? "ripartito" : "NON ripartito") + " · ricevitore dell'originale " + receiver(c);
        Store.put(c, "360.risveglio", line);
        Store.put(c, "verifica.risveglio", (started ? "✓ " : "✗ ") + "ultimo risveglio " + Riaccensione.when(System.currentTimeMillis()) + " (" + line + ")");
        if (started) Verifiche.retromarcia(c);
    }

    static String receiver(Context c) {
        if (!Original.installed(c)) return "assente";
        return Original.receiverOff(c) ? "SPENTO" : "acceso";
    }

    /** Controllo periodico (una volta: se il lavoro c'è già non si riprogramma). */
    static void schedule(Context c) {
        try {
            JobScheduler js = c.getSystemService(JobScheduler.class);
            if (js == null || js.getPendingJob(JOB_ID) != null) return;
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, Controllo.class))
                    .setPeriodic(15 * 60_000L)
                    .setPersisted(true)
                    .build();
            int r = js.schedule(job);
            Store.log(c, "risveglio: controllo periodico " + (r == JobScheduler.RESULT_SUCCESS ? "programmato (15 min)" : "non programmato"));
        } catch (Throwable e) {
            Store.log(c, "risveglio: controllo periodico non programmato " + e);
        }
    }

    /** Lavoro periodico: riavvia il servizio se manca. Non fa altro (nessun comando all'auto). */
    public static final class Controllo extends JobService {
        @Override
        public boolean onStartJob(JobParameters p) {
            wake(this, "controllo periodico");
            return false;
        }

        @Override
        public boolean onStopJob(JobParameters p) {
            return false;
        }
    }
}
