package com.mg4.cam360;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import java.util.List;

/**
 * Sempre attivo (parte all'accensione): quando si mette la retromarcia apre MG4 Vista al posto dell'originale.
 * <ul>
 *   <li>marcia R sotto i 15 km/h → vista posteriore (come l'originale);</li>
 *   <li>freccia sotto i 15 km/h (solo se attivato nelle impostazioni) → vista laterale;</li>
 *   <li>se la 360 originale va in primo piano (tasto 360 del launcher o del sistema) → si apre MG4 Vista al suo posto;</li>
 *   <li>se il motore è bloccato da un errore, l'opzione è spenta, la dotazione non è 360° o c'è un'altra app scelta per
 *       la retromarcia, non fa nulla: lavora l'originale.</li>
 * </ul>
 * 0.0.1 — presa temporanea sull'originale ({@link Original}): il ricevitore della retromarcia dell'originale è spento
 * solo mentre questo servizio è vivo e sano (guardia collegata, dati dell'auto letti, motore non bloccato). All'avvio
 * prima si lascia (DEFAULT) e solo dopo i controlli si riprende; si lascia allo spegnimento, all'arresto, con la
 * schermata di disinstallazione o di "Informazioni app" davanti. Ripiego a tempo: se dopo la retromarcia MG4 Vista
 * non è partita entro 2 s si apre l'originale (riga 360.ripiego).
 * <p>
 * Auto con la sola retrocamera: niente presa (l'app originale com.saicmotor.evs non si tocca) e niente apertura in
 * retromarcia: lì resta l'originale; se MG4 Vista è aperta quando si mette la R, si chiude e lascia la telecamera
 * all'originale.
 */
public final class ReverseService extends Service {
    private static final long TICK_MS = 120;
    /** Ripiego: tempo massimo perché la schermata parta dopo la richiesta (retromarcia, freccia). */
    static final long START_TIMEOUT_MS = 2000;
    /** 0.0.5: attesa massima dell'originale in retromarcia prima di aprire comunque MG4 Vista. */
    static final long AWAIT_ORIGINAL_MS = 1500;
    private long awaitOriginalAt;
    /** La 360 originale aperta apposta (ripiego o pulsante nelle impostazioni): non va sostituita. */
    static volatile boolean originalAllowed;
    private static volatile boolean recheck;
    private static volatile ReverseService instance;

    private HandlerThread thread;
    private Handler h;
    private CarData car;
    private Guardia.Link guard;
    static final String ACTION_TEST = "com.mg4.cam360.TEST";
    private int lastGear = CarData.NONE, lastLamp = 0, tick;
    private long parkedSince, lastObstacleOpen;
    private boolean obstacleBefore;
    private volatile boolean testRequested;
    private boolean originalOnTop, guardScreenOnTop;
    private boolean originalInstalled;
    private long installedCheckedAt, healthAt, statusAt, startedAt;
    private boolean leaseWanted;
    /** Richiesta di apertura in attesa della schermata (ripiego a 2 s). */
    private long pendingOpenAt;
    private int pendingMode;
    private String pendingWhy = "";
    private boolean verifiedOnce;
    private long updateTickAt, parkedAt;
    private int lastCrash = CarData.NONE;

    private final BroadcastReceiver shutdown = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Original.release(c, "spegnimento (" + i.getAction() + ")");
            Motore.endAll(c, "spegnimento");   // 0.0.7: un avvio interrotto dallo spegnimento non è un crash
            Sterzo.newTrip();   // 0.0.6: la prova del verso dello sterzo si rifà al prossimo viaggio
        }
    };

    /** 0.0.7: schermo spento (sospensione in arrivo): via un segno di avvio rimasto senza nessuno che avvii il motore. */
    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Motore.sweep(c, "schermo spento");
        }
    };

    static void start(Context c) {
        start(c, "");
    }

    /** 0.0.5: avvio con il motivo (accensione, risveglio, controllo periodico…), scritto in 360.risveglio. */
    static void start(Context c, String why) {
        try {
            c.startForegroundService(new Intent(c, ReverseService.class).putExtra(EXTRA_WHY, why));
        } catch (Throwable e) {
            Store.log(c, "servizio retromarcia non avviato: " + e);
            Risveglio.note(c, why, false);
        }
    }

    static final String EXTRA_WHY = "perche";
    private boolean firstCommand = true;

    static boolean running() {
        return instance != null;
    }

    /** Ricontrolla subito la salute e la presa (cambio di un'impostazione). */
    static void requestCheck(Context c) {
        recheck = true;
        if (instance == null) start(c);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        startedAt = System.currentTimeMillis();
        Sterzo.newTrip();
        L.init(this, Store.language(this));
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("retro", L.s(R.string.app_name), NotificationManager.IMPORTANCE_MIN));
        Notification n = new Notification.Builder(this, "retro")
                .setSmallIcon(R.drawable.ic_cam360)
                .setContentTitle(L.s(R.string.app_name))
                .setContentText(L.s(R.string.n_watch))
                .setOngoing(true)
                .build();
        startForeground(360, n);
        // 0.0.1: a ogni avvio prima si lascia la presa (e si ripara l'originale), poi si riprende solo se tutto è sano
        Original.repair(this, "avvio del servizio");
        // 0.0.1: il processo è ripartito dopo un crash durante l'avvio del motore (crash nativo): si blocca subito,
        // prima di riprendere la presa (0.3.1 lo faceva solo alla prossima apertura della schermata). Lo sblocco dopo un
        // crash avviene solo alla nuova accensione o all'aggiornamento (BootReceiver), non a ogni ripartenza.
        // 0.0.7: solo con una prova vera (tombstone/DropBox o due volte di fila, nello stesso avvio): Motore.check
        if (Motore.check(this, "avvio del servizio")) LogSend.send(this, "crash-motore", null);
        if (Dotazione.is360(this)) OriginalSettings.importOnce(this);
        IntentFilter f = new IntentFilter(Intent.ACTION_SHUTDOWN);
        f.addAction(Intent.ACTION_REBOOT);
        registerReceiver(shutdown, f);
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        // 0.0.4: quando si toglie un'altra app 360 si controlla subito se ha lasciato spenta l'originale
        IntentFilter pf = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED);
        pf.addDataScheme("package");
        registerReceiver(removed, pf);
        guard = new Guardia.Link(this);
        guard.bind();
        car = new CarData(this);
        thread = new HandlerThread("mg4-vista-retro");
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(() -> car.connect());
        h.postDelayed(this::loop, 500);
        Store.log(this, "servizio retromarcia avviato (modello " + Model.get(this) + ", dotazione " + Dotazione.describe(this) + ")");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_TEST.equals(intent.getAction())) testRequested = true;
        if (firstCommand) {
            // 0.0.5: perché il servizio è (ri)partito; senza intent = ripartito da Android dopo un'uccisione (START_STICKY)
            firstCommand = false;
            String why = intent == null ? "ripartito da Android dopo la chiusura del processo" : intent.getStringExtra(EXTRA_WHY);
            Risveglio.note(this, why == null || why.isEmpty() ? "apertura di MG4 Vista o richiesta interna" : why, true);
        }
        return START_STICKY;
    }

    /** Test automatico dalle impostazioni (la schermata si chiude prima, per liberare le telecamere). */
    static void requestTest(Context c) {
        try {
            c.startForegroundService(new Intent(c, ReverseService.class).setAction(ACTION_TEST));
        } catch (Throwable e) {
            Store.log(c, "test: " + e);
        }
    }

    private void loop() {
        try {
            step();
        } catch (Throwable e) {
            Store.log(this, "retromarcia: " + e);
        }
        h.postDelayed(this::loop, TICK_MS);
    }

    /** Condizioni per tenere la presa sull'originale (oltre a: servizio vivo, che è implicito). */
    private boolean healthy() {
        return Store.takeover(this) && !Store.engineBlocked(this) && originalInstalled && Dotazione.is360(this)
                && !Convivenza.otherOwnsReverse(this) && guard != null && guard.ready() && car.ready()
                && !guardScreenOnTop && System.currentTimeMillis() - startedAt > 1500;
    }

    private long relightAt;
    private volatile String relightWhy = "avvio";

    /** 0.0.4: un'altra app 360 è stata tolta: controllo della riaccensione tra pochi secondi. */
    private final BroadcastReceiver removed = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String pkg = i.getData() == null ? "" : i.getData().getSchemeSpecificPart();
            if (i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;   // aggiornamento, non disinstallazione
            for (String o : Convivenza.OTHERS) {
                if (o.equals(pkg)) {
                    Store.put(c, "360.convivenza", pkg + " disinstallata: controllo l'originale");
                    relightWhy = pkg + " disinstallata";
                    Riaccensione.request(c);
                    return;
                }
            }
        }
    };

    private void health(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - healthAt < 1000) return;
        healthAt = now;
        boolean want = healthy();
        boolean held = Original.leaseHeld(this);
        // 0.0.5: la presa non si prende più; se ne è rimasta una della 0.0.4 si lascia subito
        if (held) Original.release(this, "0.0.5: MG4 Vista non spegne più il ricevitore dell'originale");
        leaseWanted = want;
        if (now - statusAt > 10_000) {
            statusAt = now;
            Original.logStatus(this);
        }
    }

    private String reasonNotHealthy() {
        if (!Store.takeover(this)) return "retromarcia a MG4 Vista spenta nelle impostazioni";
        if (Store.engineBlocked(this)) return "motore bloccato: " + Store.engineError(this);
        if (!originalInstalled) return "app originale non installata";
        if (!Dotazione.is360(this)) return "dotazione " + Dotazione.name(Dotazione.get(this));
        if (Convivenza.otherOwnsReverse(this)) return "retromarcia all'altra app";
        if (guard == null || !guard.ready()) return "guardia non collegata";
        if (!car.ready()) return "dati dell'auto non pronti";
        if (guardScreenOnTop) return "schermata di disinstallazione o Informazioni app davanti";
        return "avvio del servizio";
    }

    private void step() {
        long now = System.currentTimeMillis();
        // l'installazione dell'originale si controlla ogni 10 s, non a ogni giro (è una chiamata al sistema)
        if (now - installedCheckedAt > 10_000) {
            installedCheckedAt = now;
            originalInstalled = Original.installed(this);
        }
        if (!verifiedOnce && car.ready() && now - startedAt > 5000) {
            verifiedOnce = true;
            Verifiche.runAsync(this, car, "avvio");
        }
        if (verifiedOnce && now - updateTickAt > 60_000) {
            updateTickAt = now;
            Updater.checkAsync(this, false);   // ogni 6 ore (il controllo vero lo fa solo se è ora)
        }
        health(recheck);
        recheck = false;
        // 0.0.6: senza l'avviso di sicurezza accettato MG4 Vista non si mette davanti a niente (resta l'originale)
        boolean active = Store.takeover(this) && !Store.engineBlocked(this) && originalInstalled && Dotazione.is360(this)
                && !Convivenza.otherOwnsReverse(this) && Avviso.accepted(this);
        watchdog(now);
        if (!car.ready()) return;
        int gear = car.getInt(CarData.GEAR);
        float speed = car.getFloat(CarData.SPEED);
        CarState.gear = gear;
        CarState.speed = speed;
        // 0.0.4: originale rimasta spenta da un'app tolta: proposta di riaccensione (ogni minuto, all'avvio dopo 8 s,
        // subito dopo una richiesta o la disinstallazione di un'altra app 360). Solo letture: nessun comando all'auto.
        if (now - startedAt > 8000 && (now - relightAt > 60_000 || (Riaccensione.requested && now - relightAt > 3000))) {
            relightAt = now;
            try {
                Riaccensione.check(this, relightWhy);
            } catch (Throwable e) {
                Store.log(this, "riaccensione: controllo non riuscito " + e);
            }
            relightWhy = "controllo periodico";
        }
        boolean slow = Float.isNaN(speed) || Math.abs(speed) < 15f;
        // retromarcia durante il test automatico: il test libera subito le telecamere
        if (gear == CarData.GEAR_REVERSE && AutoTest.running) AutoTest.abort = true;
        autoTest(gear, speed);
        if (active && Store.obstacle(this)) obstacle(gear, speed);
        if (gear != lastGear) {
            Store.log(this, "marcia " + lastGear + " → " + gear + ", velocità " + speed);
            if (gear == CarData.GEAR_REVERSE) {
                // mai due cose sulle telecamere: l'anteprima del launcher si chiude da sola
                Anteprima.closeAll(this, "retromarcia");
                // sola retrocamera: la telecamera serve subito all'originale
                if (Dotazione.rearOnly(this)) Dashcam.pause(this, "retromarcia (telecamera all'originale)");
                if (Dotazione.rearOnly(this) && Cam360Activity.visible) {
                    Store.log(this, "retromarcia su auto con sola retrocamera: MG4 Vista lascia la telecamera all'originale");
                    Cam360Activity.closeForOriginal();
                }
            }
            if (active && gear == CarData.GEAR_REVERSE && slow) {
                // telecamera rapida di sistema all'accensione (fastrvc): tiene lei le telecamere, MG4 Vista aspetta
                if (fastRvc()) Store.log(this, "retromarcia durante la telecamera rapida di sistema: non apro MG4 Vista");
                else if (Original.receiverOff(this) || Cam360Activity.visible) open(Cam360Activity.VIEW_BACK, "retromarcia");
                else {
                    // 0.0.5: l'originale è accesa e si apre da sola: MG4 Vista aspetta che compaia (al massimo 1,5 s) e
                    // poi si mette davanti; così le telecamere passano una volta sola, dall'originale a MG4 Vista
                    awaitOriginalAt = now;
                }
            }
            if (gear != CarData.GEAR_REVERSE) awaitOriginalAt = 0;
            lastGear = gear;
        }
        if (awaitOriginalAt > 0) {
            boolean origTop = Original.PKG.equals(topPackage());
            if (origTop || now - awaitOriginalAt > AWAIT_ORIGINAL_MS) {
                long waited = now - awaitOriginalAt;
                awaitOriginalAt = 0;
                originalOnTop = origTop;   // il controllo "originale in primo piano" non la riapre una seconda volta
                open(Cam360Activity.VIEW_BACK, origTop ? "retromarcia (davanti all'originale dopo " + waited + " ms)"
                        : "retromarcia (originale non comparsa in " + waited + " ms)");
            }
        }
        // la freccia si segue sempre, così dopo una retromarcia non si apre per una freccia già accesa
        int lamp = car.getInt(CarData.TURN_LAMP);
        // 0.0.6: prova del verso dello sterzo, una volta per viaggio (solo lettura)
        if (!Sterzo.checked()) Sterzo.check(this, lamp, car.getFloat(CarData.WHEEL_ANGLE), speed);
        if (lamp != CarData.NONE && lamp != lastLamp) {
            if (active && Store.turnSignal(this) && slow && gear != CarData.GEAR_REVERSE && !Anteprima.busy()) {
                if (lamp == 1) open(Cam360Activity.VIEW_LEFT, "freccia sinistra");
                else if (lamp == 2) open(Cam360Activity.VIEW_RIGHT, "freccia destra");
            }
            lastLamp = lamp;
        }
        // 0.0.2: dashcam (ogni ~0,5 s) e urto segnalato dall'auto
        if (gear == 1) {
            if (parkedAt == 0) parkedAt = now;
        } else parkedAt = 0;
        if (tick % 4 == 0 && Avviso.accepted(this)) Dashcam.control(this, gear, speed, parkedAt == 0 ? 0 : now - parkedAt);
        if (tick % 4 == 2 && Dashcam.running()) {
            int crash = car.getInt(CarData.CRASH);
            if (crash != CarData.NONE && lastCrash != CarData.NONE && crash != lastCrash && crash != 0) Dashcam.saveEvent(this, "urto");
            lastCrash = crash;
        }
        // ogni ~0,5 s: chi c'è in primo piano?
        if (++tick % 4 == 0) {
            String topPkg = topPackage();
            boolean top = Original.PKG.equals(topPkg);
            boolean guardScreen = isGuardScreen(topPkg);
            if (guardScreen != guardScreenOnTop) {
                guardScreenOnTop = guardScreen;
                if (guardScreen) {
                    Store.log(this, "davanti " + topPkg + ": lascio la presa finché resta aperta");
                    health(true);
                }
            }
            if (top && !originalOnTop) {
                Anteprima.closeAll(this, "telecamera originale aperta");
                if (active && !originalAllowed && Store.takeover(this) && awaitOriginalAt == 0) {
                    Store.log(this, "360 originale in primo piano: apro MG4 Vista al suo posto");
                    open(gear == CarData.GEAR_REVERSE ? Cam360Activity.VIEW_BACK : Cam360Activity.VIEW_FRONT, "360 originale aperta");
                }
            } else if (!top && originalOnTop) {
                originalAllowed = false;
                recheck = true;
            }
            originalOnTop = top;
        }
    }

    /** Schermate dove l'utente può disinstallare o fermare MG4 Vista: lì la presa si lascia prima. */
    private static boolean isGuardScreen(String pkg) {
        return pkg != null && (pkg.equals("com.android.packageinstaller") || pkg.equals("com.google.android.packageinstaller")
                || pkg.equals("com.android.settings"));
    }

    /**
     * Ripiego a tempo: la schermata deve essere davanti entro 2 s dalla richiesta. Il resto (crash, nessuna immagine,
     * errore del motore) lo gestisce la schermata stessa, la guardia e il gestore dei crash.
     */
    private void watchdog(long now) {
        if (pendingOpenAt == 0) return;
        if (Cam360Activity.resumedAt >= pendingOpenAt || Cam360Activity.visible) {   // 0.0.5: anche se già visibile
            Store.log(this, pendingWhy + ": MG4 Vista davanti in " + Math.max(0, Cam360Activity.resumedAt - pendingOpenAt) + " ms");
            pendingOpenAt = 0;
            return;
        }
        if (now - pendingOpenAt > START_TIMEOUT_MS) {
            String why = pendingWhy;
            int mode = pendingMode;
            pendingOpenAt = 0;
            originalAllowed = true;
            Cam360Activity.closeForOriginal();
            Original.open(this, mode, "MG4 Vista non partita entro 2 s (" + why + ")");
        }
    }

    /**
     * Test automatico: una volta per versione, dopo 60 secondi in P ad auto ferma con la schermata chiusa;
     * oppure quando lo chiedono le impostazioni (dopo 2 secondi, il tempo di chiudere la schermata).
     */
    private void autoTest(int gear, float speed) {
        // 0.0.6: senza l'avviso accettato MG4 Vista non tocca le telecamere, neanche per il test in P
        boolean parked = Avviso.accepted(this) && gear == 1 && (Float.isNaN(speed) || Math.abs(speed) < 0.5f) && !Cam360Activity.visible
                && !Sentinella.active() && !Anteprima.busy();
        long now = System.currentTimeMillis();
        if (!parked) {
            parkedSince = 0;
            return;
        }
        if (parkedSince == 0) parkedSince = now;
        if (AutoTest.running) return;
        boolean due = !Store.version(this).equals(Store.testedVersion(this)) && now - parkedSince > 60_000;
        // 0.0.7: motore bloccato → una prova di sblocco per accensione, ad auto ferma in P da un minuto (mai in R:
        // il test si interrompe da solo con la retromarcia e in R resta sempre l'originale)
        boolean unblock = Dotazione.is360(this) && Motore.unblockTestDue(this) && now - parkedSince > 60_000;
        if (testRequested && now - parkedSince > 2000) {
            testRequested = false;
            AutoTest.runAsync(this, car, "dalle impostazioni");
        } else if (unblock) {
            Motore.unblockTestStarted(this);
            AutoTest.runAsync(this, car, AutoTest.WHY_UNBLOCK);
        } else if (due) {
            AutoTest.runAsync(this, car, "automatico dopo l'installazione");
        }
    }

    /** Ostacolo davanti a passo d'uomo (in D o N, sotto i 5 km/h): si apre la vista anteriore (al massimo una volta al minuto). */
    private void obstacle(int gear, float speed) {
        boolean slow = !Float.isNaN(speed) && Math.abs(speed) < 5f;
        boolean near = false;
        for (int id : CarData.PDC_FRONT) {
            int l = car.getInt(id);
            if (l >= 1 && l <= 6) near = true;
        }
        long now = System.currentTimeMillis();
        if (near && !obstacleBefore && slow && (gear == 4 || gear == 3) && !Cam360Activity.visible
                && now - lastObstacleOpen > 60_000) {
            lastObstacleOpen = now;
            open(Cam360Activity.VIEW_FRONT, "ostacolo davanti");
        }
        obstacleBefore = near;
    }

    /** Telecamera rapida di sistema (all'accensione, vendor.fastrvc.running), come la controlla la 360 originale. */
    static boolean fastRvc() {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("getInt", String.class, int.class)
                    .invoke(null, "vendor.fastrvc.running", 0);
            return v instanceof Integer && (Integer) v != 0 && android.os.SystemClock.elapsedRealtime() < 90_000;
        } catch (Throwable e) {
            return false;
        }
    }

    private String topPackage() {
        try {
            ActivityManager am = getSystemService(ActivityManager.class);
            List<ActivityManager.RunningTaskInfo> t = am.getRunningTasks(1);
            if (t == null || t.isEmpty()) return null;
            ComponentName c = t.get(0).topActivity;
            return c == null ? null : c.getPackageName();
        } catch (Throwable e) {
            return null;
        }
    }

    private void open(int view, String why) {
        // già aperta: la schermata cambia vista da sola (marcia R → posteriore). Riaprirla la metterebbe in pausa per
        // consegnare la richiesta, e alla pausa la telecamera si libera e si chiude (come l'originale)
        if (Cam360Activity.visible) {
            Store.log(this, why + ": MG4 Vista già aperta, nessuna nuova apertura");
            return;
        }
        if (Sentinella.active()) Sentinella.stop(this, Sentinella.END_SCREEN);
        Anteprima.closeAll(this, "schermata aperta");
        Dashcam.pause(this, "schermata di MG4 Vista");
        int mode = view == Cam360Activity.VIEW_BACK ? 1 : view == Cam360Activity.VIEW_LEFT ? 2 : view == Cam360Activity.VIEW_RIGHT ? 3 : 0;
        Intent i = new Intent(this, Cam360Activity.class)
                .putExtra(Cam360Activity.EXTRA_VIEW, view)
                .putExtra(Cam360Activity.EXTRA_AUTO, true)
                .putExtra(Cam360Activity.EXTRA_WHY, why)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        pendingOpenAt = System.currentTimeMillis();
        pendingMode = mode;
        pendingWhy = why;
        Guardia.markSession(this, mode == 0 ? 1 : mode);
        try {
            startActivity(i);
        } catch (Throwable e) {
            pendingOpenAt = 0;
            Original.open(this, mode, "MG4 Vista non apribile: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public void onDestroy() {
        instance = null;
        Original.release(this, "servizio fermato");
        try {
            unregisterReceiver(shutdown);
        } catch (Throwable ignored) {
        }
        try {
            unregisterReceiver(screenOff);
        } catch (Throwable ignored) {
        }
        try {
            unregisterReceiver(removed);
        } catch (Throwable ignored) {
        }
        if (guard != null) guard.closeClean();
        if (h != null) h.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (car != null) car.disconnect();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
