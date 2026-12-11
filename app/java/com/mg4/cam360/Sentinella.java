package com.mg4.cam360;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 0.0.1: modalità Sentinella (idea del "Car keeper → Surveillance" di MG4 Control, scritta da zero: le telecamere le
 * ha già MG4 Vista, niente app esterne).
 * <ol>
 *   <li>Si accende solo in P, ad auto ferma, dopo la conferma (batteria minima, durata massima, dove salvare).</li>
 *   <li>Conto alla rovescia di 60 s: si esce dall'auto con la chiave SENZA chiudere con la chiave (chiudere con la
 *       chiave spegne l'auto e con lei l'infotainment); poi MG4 Vista chiude le porte da sola e lo rilegge.</li>
 *   <li>Attiva: clima spento (se era acceso), schermo scuro con l'avviso grande, telecamere che registrano in memoria;
 *       una clip (30 s prima, 30 s dopo) solo per un evento: sensori di parcheggio con un ostacolo che si avvicina,
 *       urto, movimento nelle immagini.</li>
 *   <li>Si ferma da sola: auto aperta, marcia diversa da P, batteria sotto la soglia, tempo massimo, errore delle
 *       telecamere, MG4 Vista aperta a schermo. Poi tutto torna com'era: clima riacceso se era acceso (quando torni tu),
 *       schermo normale, telecamera originale libera; a tempo scaduto o con la batteria bassa l'auto si spegne (solo
 *       in P), perché non resti accesa da sola.</li>
 * </ol>
 * Log 360.sentinella (avvio, fine e motivo, eventi, spazio, batteria) e verifica.sentinella (requisiti). Le clip non
 * vanno mai nei log né in rete.
 */
public final class Sentinella extends Service {
    static final String END_UNLOCK = "auto aperta", END_GEAR = "marcia diversa da P", END_BATTERY = "batteria sotto la soglia",
            END_TIME = "tempo massimo", END_ERROR = "errore delle telecamere", END_SCREEN = "MG4 Vista aperta a schermo",
            END_USER = "fermata a mano", END_LOCK = "porte non chiuse", END_CANCEL = "annullata durante il conto alla rovescia";
    static final int COUNTDOWN_S = 60;
    static final int PHASE_OFF = 0, PHASE_COUNTDOWN = 1, PHASE_ACTIVE = 2;

    private static volatile Sentinella instance;
    private static volatile Requisiti last;
    static volatile int phase = PHASE_OFF;
    static volatile long countdownEnd, startedAt, endsAt;
    static volatile int events;
    static volatile String lastEnd = "";

    private HandlerThread thread;
    private Handler h;
    private CarData car;
    private Veicolo veicolo;
    private Registratore rec;
    private boolean rearOnly, lockConfirmed, climateWasOn, endPowerOff;
    private float socStart = Float.NaN;
    private int[] lastPdc;
    private int lastCrash = CarData.NONE, unlockReads;
    private long socAt;
    private String storage = "";

    // ---------------------------------------------------------------- requisiti

    /** Esito dei controlli: cosa c'è e cosa manca (per il log in italiano, per lo schermo con i testi tradotti). */
    static final class Requisiti {
        final List<String> ok = new ArrayList<>(), missing = new ArrayList<>(), info = new ArrayList<>(),
                notOnModel = new ArrayList<>();
        final List<Integer> missingText = new ArrayList<>();

        boolean all() {
            return missing.isEmpty();
        }

        void miss(String log, int text) {
            missing.add(log);
            if (!missingText.contains(text)) missingText.add(text);
        }

        /**
         * 0.0.8: ✗ solo se manca qualcosa che il modello dovrebbe avere; quello che il modello non ha è
         * «— non disponibile su questo modello» e non ferma la sentinella.
         */
        String line() {
            return (all() ? "✓ requisiti presenti: " + ok : "✗ mancano: " + missing + " · presenti: " + ok)
                    + (notOnModel.isEmpty() ? "" : " · — non disponibile su questo modello: " + notOnModel)
                    + (info.isEmpty() ? "" : " · " + info);
        }
    }

    /** Controlli (da un thread di lavoro: si collega ai servizi dell'auto). */
    static Requisiti check(Context c, CarData car) {
        Requisiti r = new Requisiti();
        int dot = Dotazione.get(c);
        if (dot == Dotazione.D360) {
            if (Store.engineBlocked(c)) r.miss("motore 360 bloccato", R.string.rq_cameras);
            else r.ok.add("telecamere 360");
        } else if (dot == Dotazione.REAR) {
            if (RearCam.pick(c, null) != null) r.ok.add("retrocamera");
            else r.miss("retrocamera non esposta", R.string.rq_cameras);
        } else r.miss("telecamere non riconosciute", R.string.rq_cameras);
        String enc = Registratore.encoderName();
        if (enc != null) r.ok.add("codificatore H.264 (" + enc + ")");
        else r.miss("codificatore H.264", R.string.rq_encoder);
        File d = Archivio.dir(c);
        long free = Archivio.freeBytes(c, d);
        if (free > Archivio.CLIP_BYTES * 4) r.ok.add("spazio: " + Archivio.describe(c));
        else r.miss("spazio (" + Archivio.describe(c) + ")", R.string.rq_space);
        if (car != null && car.ready() && car.getInt(CarData.GEAR) != CarData.NONE) r.ok.add("marcia");
        else r.miss("lettura della marcia", R.string.rq_car);
        if (car != null && Veicolo.locked(car) >= 0) r.ok.add("stato delle porte");
        else r.miss("lettura della chiusura delle porte", R.string.rq_doors);
        // 0.0.7: batteria con attesa (fino a 3 s) e seconda fonte (CarBMSManager, come MG4 Energia); la fonte che
        // risponde va nel log. Clima e spegnimento solo dal servizio veicolo SAIC (SWI68/SWI133): su SWI69/SWI132 la
        // sentinella non li tocca (solo log), quindi non sono requisiti.
        CarData own = null;
        if (car == null) {
            own = new CarData(c);
            own.connect();
        }
        Veicolo v = new Veicolo(c, car != null ? car : own);
        boolean saic = v.connect();
        float soc = v.socWait(3000);
        if (!Float.isNaN(soc)) r.ok.add("batteria (" + v.socSource() + ")");
        else r.miss("lettura della batteria (" + v.socTried() + ")", R.string.rq_car);
        if (saic) {
            if (v.powerOffAvailable()) r.ok.add("spegnimento a fine sentinella");
            else r.miss("spegnimento a fine sentinella", R.string.rq_power);
            if (v.climate() >= 0) r.ok.add("clima");
            else r.miss("lettura del clima", R.string.rq_car);
        } else if (Model.saic(c)) {
            // SWI68/SWI133 senza il servizio veicolo: come prima, la sentinella resta spenta
            r.miss("servizio veicolo SAIC non collegato (clima, spegnimento)", R.string.rq_car);
        } else {
            // SWI69/SWI132: nessuna strada sicura per clima e spegnimento: non si toccano (nessun comando, solo log)
            r.notOnModel.add("clima");
            r.notOnModel.add("spegnimento a fine sentinella");
        }
        v.disconnect();
        if (own != null) own.disconnect();
        if (car != null) {
            r.info.add("sensori di parcheggio " + (car.getInt(CarData.PDC_REAR[0]) != CarData.NONE ? "leggibili" : "non leggibili"));
            r.info.add("urto " + (car.getInt(CarData.CRASH) != CarData.NONE ? "leggibile" : "non leggibile"));
        }
        last = r;
        Store.put(c, "verifica.sentinella", r.line());
        return r;
    }

    /** Sentinella disponibile su questa auto (ultimo controllo). */
    static boolean available(Context c) {
        Requisiti r = last;
        return r != null && r.all();
    }

    static Requisiti lastCheck() {
        return last;
    }

    static boolean active() {
        return phase != PHASE_OFF;
    }

    // ---------------------------------------------------------------- avvio e arresto

    /** Avvio (dalle impostazioni o dalla schermata, dopo la conferma). 0 se partita, altrimenti il testo del motivo. */
    static int start(Context c) {
        if (active()) return 0;
        if (!available(c)) return R.string.rq_title;
        if (CarState.gear != 1) return R.string.sn_err_p;
        if (!Float.isNaN(CarState.speed) && Math.abs(CarState.speed) > 0.5f) return R.string.sn_err_p;
        Dashcam.pause(c, "sentinella");
        phase = PHASE_COUNTDOWN;
        countdownEnd = System.currentTimeMillis() + COUNTDOWN_S * 1000L;
        events = 0;
        try {
            c.startForegroundService(new Intent(c, Sentinella.class));
        } catch (Throwable e) {
            phase = PHASE_OFF;
            Store.log(c, "sentinella: servizio non avviato " + e);
            return R.string.sn_err_service;
        }
        return 0;
    }

    static void stop(Context c, String why) {
        Sentinella s = instance;
        if (s != null) s.h.post(() -> s.end(why));
        else phase = PHASE_OFF;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        L.init(this, Store.language(this));
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("sentinella", L.s(R.string.sn_title), NotificationManager.IMPORTANCE_LOW));
        startForeground(361, new Notification.Builder(this, "sentinella").setSmallIcon(R.drawable.ic_cam360)
                .setContentTitle(L.s(R.string.sn_title)).setOngoing(true).build());
        rearOnly = Dotazione.rearOnly(this);
        car = new CarData(this);
        veicolo = new Veicolo(this, car);
        thread = new HandlerThread("mg4-vista-sentinella");
        thread.start();
        h = new Handler(thread.getLooper());
        h.post(() -> {
            car.connect();
            veicolo.connect();
        });
        h.postDelayed(this::tick, 500);
        Store.put(this, "360.sentinella", "conto alla rovescia " + COUNTDOWN_S + " s · " + (rearOnly ? "solo retrocamera" : "360°")
                + " · soglia " + Store.sentinelMinSoc(this) + "% · durata massima " + Store.sentinelHours(this) + " h");
        SentinellaActivity.show(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    private void tick() {
        if (phase == PHASE_OFF) return;
        try {
            if (phase == PHASE_COUNTDOWN) countdown();
            else watch();
        } catch (Throwable e) {
            end(END_ERROR + " (" + e.getClass().getSimpleName() + ")");
            return;
        }
        if (phase != PHASE_OFF) h.postDelayed(this::tick, 500);
    }

    private void countdown() {
        int gear = car.ready() ? car.getInt(CarData.GEAR) : CarData.NONE;
        if (gear != CarData.NONE && gear != 1) {
            end(END_CANCEL);
            return;
        }
        if (System.currentTimeMillis() < countdownEnd) return;
        // auto da chiudere: comando e rilettura (una seconda prova dopo 3 s)
        socStart = veicolo.socWait(3000);
        // 0.0.7: batteria non leggibile = non si parte (prima con NaN la soglia non scattava)
        if (Float.isNaN(socStart)) {
            end("batteria non leggibile (" + veicolo.socTried() + ")");
            return;
        }
        if (socStart < Store.sentinelMinSoc(this)) {
            end(END_BATTERY);
            return;
        }
        int clim = veicolo.climate();
        climateWasOn = clim == 1;
        if (climateWasOn) Store.log(this, "sentinella: clima spento " + (veicolo.setClimate(false) ? "✓" : "✗"));
        Veicolo.lock(car);
        sleep(3000);
        if (Veicolo.locked(car) != 1) {
            Veicolo.lock(car);
            sleep(3000);
        }
        lockConfirmed = Veicolo.locked(car) == 1;
        if (!lockConfirmed) {
            endPowerOff = true;
            end(END_LOCK);
            return;
        }
        File dir = Archivio.dir(this);
        storage = Archivio.describe(this);
        startedAt = System.currentTimeMillis();
        endsAt = startedAt + Store.sentinelHours(this) * 3_600_000L;
        phase = PHASE_ACTIVE;
        Store.put(this, "360.sentinella", "avvio · " + (rearOnly ? "solo retrocamera" : "360°") + " · batteria "
                + Math.round(socStart) + "% (soglia " + Store.sentinelMinSoc(this) + "%) · durata massima " + Store.sentinelHours(this)
                + " h · " + storage + " · clima " + (climateWasOn ? "spento (era acceso)" : "già spento") + " · " + lights());
        rec = new Registratore(this, rearOnly, true, null, new Registratore.Listener() {
            @Override
            public void motion() {
                event("movimento");
            }

            @Override
            public void error(String why) {
                Store.log(Sentinella.this, "sentinella: " + why);
                h.post(() -> end(END_ERROR));
            }

            @Override
            public void clip(File f, String type) {
                Store.log(Sentinella.this, "sentinella: clip salvata (" + type + ", " + (f.length() / 1024) + " kB)");
            }
        });
        rec.start();
    }

    private void watch() {
        long now = System.currentTimeMillis();
        int gear = car.getInt(CarData.GEAR);
        if (gear != CarData.NONE && gear != 1) {
            end(END_GEAR);
            return;
        }
        int lk = Veicolo.locked(car);
        unlockReads = lk == 0 ? unlockReads + 1 : 0;
        if (unlockReads >= 2) {   // due letture di fila: niente falsi allarmi
            end(END_UNLOCK);
            return;
        }
        if (now > endsAt) {
            endPowerOff = true;
            end(END_TIME);
            return;
        }
        if (now - socAt > 10_000) {   // ogni 10 s
            socAt = now;
            float soc = veicolo.soc();
            if (!Float.isNaN(soc) && soc < Store.sentinelMinSoc(this)) {
                endPowerOff = true;
                end(END_BATTERY);
                return;
            }
        }
        // sensori di parcheggio: un settore che passa a "vicino" (1..6) da più lontano
        int[] pdc = new int[8];
        for (int i = 0; i < 4; i++) {
            pdc[i] = car.getInt(CarData.PDC_FRONT[i]);
            pdc[4 + i] = car.getInt(CarData.PDC_REAR[i]);
        }
        if (lastPdc != null) {
            for (int i = 0; i < 8; i++) {
                int a = lastPdc[i], b = pdc[i];
                boolean nearNow = b >= 1 && b <= 6, wasFar = a == CarData.NONE || a == 0 || a > b;
                if (nearNow && wasFar) {
                    event("sensori");
                    break;
                }
            }
        }
        lastPdc = pdc;
        int crash = car.getInt(CarData.CRASH);
        if (crash != CarData.NONE && lastCrash != CarData.NONE && crash != lastCrash && crash != 0) event("urto");
        lastCrash = crash;
    }

    /**
     * 0.0.2: luci durante la sentinella (Ernesto, 06/12: le diurne si accendono appena l'auto è accesa di giorno,
     * altrimenti i fari). Non c'è un comando per spegnerle (nel servizio delle impostazioni dell'auto SWI68 R69 ci sono
     * solo luci d'ambiente, fari automatici, luci di benvenuto e di cortesia): qui si misura soltanto, per decidere dopo
     * la prova. Proprietà SAIC lette dal launcher: luci di posizione (3 = accese) e anabbaglianti.
     */
    private String lights() {
        int side = car.getInt(557880099), beam = car.getInt(555782944);
        return "luci: posizione " + (side == CarData.NONE ? "?" : side) + ", anabbaglianti " + (beam == CarData.NONE ? "?" : beam)
                + " (diurne non leggibili)";
    }

    private void event(String type) {
        if (phase != PHASE_ACTIVE || rec == null) return;
        events++;
        Store.log(this, "sentinella: evento " + type + " (" + events + ")");
        rec.trigger(type, Archivio.dir(this));
    }

    private boolean ended;

    private void end(String why) {
        if (ended) return;   // una volta sola (stop a mano, poi onDestroy …)
        ended = true;
        int was = phase;
        phase = PHASE_OFF;
        lastEnd = why;
        Registratore r = rec;
        rec = null;
        if (r != null) r.stop();
        long dur = startedAt > 0 ? System.currentTimeMillis() - startedAt : 0;
        float soc = veicolo.soc();
        int clipCount = r == null ? 0 : r.clips;
        // tutto come prima: clima riacceso se era acceso e chi era via è tornato
        boolean back = END_UNLOCK.equals(why) || END_SCREEN.equals(why) || END_USER.equals(why) || END_CANCEL.equals(why);
        if (climateWasOn && back) Store.log(this, "sentinella: clima riacceso " + (veicolo.setClimate(true) ? "✓" : "✗"));
        String off = "";
        if ((endPowerOff && was == PHASE_ACTIVE) || END_LOCK.equals(why)) off = " · spegnimento dell'auto " + veicolo.powerOff();
        Store.put(this, "360.sentinella", "fine · motivo " + why + " · eventi " + events + " · clip " + clipCount
                + " · durata " + (dur / 60000) + " min · batteria " + (Float.isNaN(socStart) ? "?" : Math.round(socStart) + "%")
                + " → " + (Float.isNaN(soc) ? "?" : Math.round(soc) + "%") + (storage.isEmpty() ? "" : " · " + storage) + " · " + lights() + off);
        if (was == PHASE_ACTIVE) {
            L.init(this, Store.language(this));
            Store.setSentinelSummary(this, L.f(R.string.sn_summary, events, clipCount));
        }
        Original.logStatus(this);
        ReverseService.requestCheck(this);   // la presa sull'originale torna come prima (se tutto è sano)
        SentinellaActivity.finished(back && was == PHASE_ACTIVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (!ended) end(END_ERROR + " (servizio fermato)");
        instance = null;
        if (h != null) h.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        if (car != null) car.disconnect();
        if (veicolo != null) veicolo.disconnect();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
