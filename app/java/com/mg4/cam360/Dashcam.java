package com.mg4.cam360;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.view.Gravity;
import android.view.WindowManager;

import java.io.File;

/**
 * 0.0.2: dashcam in marcia, dentro MG4 Vista (le telecamere le ha già lei).
 * <ul>
 *   <li>Si accende da sola in marcia (D o R, oltre i 5 km/h) se è attiva nelle impostazioni (spenta di serie) e si
 *       ferma dopo 30 s in P. La decide il servizio della retromarcia ({@link #control}).</li>
 *   <li>Registrazione continua, a spezzoni di un minuto, solo sulla chiavetta USB (MG4Vista/Dashcam), con i più
 *       vecchi cancellati quando lo spazio finisce. Senza chiavetta registra solo gli eventi e lo dice.</li>
 *   <li>Eventi (urto segnalato dall'auto, pulsante "Salva evento"): clip con i 30 s prima e i 30 s dopo nella
 *       memoria interna (di serie) o sulla chiavetta, a scelta dell'utente. La registrazione continua non li cancella.</li>
 *   <li>Mai due cose sulle telecamere: si mette in pausa quando si apre la schermata di MG4 Vista, l'anteprima del
 *       launcher, la sentinella o il test automatico, e in retromarcia sulle auto con la sola retrocamera (la
 *       telecamera serve all'originale); riparte da sola dopo.</li>
 *   <li>Pulsante "Salva evento" sopra le altre app (rosso, in alto a sinistra) mentre registra; lo si può togliere.
 *       Anche il broadcast com.mg4.cam360.SALVA_EVENTO (permesso signature) salva un evento.</li>
 * </ul>
 * Log 360.dashcam (avvio, pausa e perché, fine, spezzoni, eventi, chiavetta). Le clip non vanno mai nei log né in rete.
 */
public final class Dashcam extends Service {
    static final String ACTION_SAVE = "com.mg4.cam360.SALVA_EVENTO";
    private static volatile Dashcam instance;
    private static volatile String pauseWhy = "";
    static volatile boolean recording;
    private static volatile String lastLog = "";

    private volatile Registratore rec;
    private boolean rearOnly;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private android.view.View button;
    private long startedAt;
    private int events;
    private File loopDir;

    // ---------------------------------------------------------------- decisione (dal servizio della retromarcia)

    /** Motivo per cui la dashcam non può usare le telecamere adesso, null se può. */
    static String blocker(Context c, int gear) {
        if (!Store.dashcam(c)) return "spenta";
        if (Dotazione.get(c) == Dotazione.UNKNOWN) return "telecamere non riconosciute";
        if (Dotazione.is360(c) && Store.engineBlocked(c)) return "motore bloccato";
        if (Cam360Activity.visible) return "schermata di MG4 Vista aperta";
        if (Anteprima.busy()) return "anteprima del launcher";
        if (Sentinella.active()) return "sentinella";
        if (AutoTest.running) return "test automatico";
        if (Dotazione.rearOnly(c) && gear == CarData.GEAR_REVERSE) return "retromarcia (telecamera all'originale)";
        return null;
    }

    /** Chiamato ogni mezzo secondo: accende, mette in pausa o ferma la dashcam. */
    static void control(Context c, int gear, float speed, long parkedMs) {
        boolean driving = gear == 4 || gear == CarData.GEAR_REVERSE || (gear != 1 && !Float.isNaN(speed) && Math.abs(speed) > 5f);
        String b = blocker(c, gear);
        boolean want = Store.dashcam(c) && b == null && (instance != null ? parkedMs < 30_000 : driving);
        if (want && instance == null) {
            try {
                c.startForegroundService(new Intent(c, Dashcam.class));
            } catch (Throwable e) {
                log(c, "non avviata: " + e.getClass().getSimpleName());
            }
        } else if (!want && instance != null) {
            String why = b != null ? b : "auto in P";
            Dashcam d = instance;
            d.ui.post(() -> d.stopNow(why));
        }
    }

    /** Ferma subito e libera le telecamere (schermata, anteprima, sentinella le vogliono): sincrono. */
    static void pause(Context c, String why) {
        Dashcam d = instance;
        if (d == null) return;
        d.releaseCameras(why);
        d.stopSelf();
    }

    static boolean running() {
        return instance != null;
    }

    /** "Salva evento" (pulsante, broadcast, urto). */
    static void saveEvent(Context c, String type) {
        Dashcam d = instance;
        if (d == null || d.rec == null) {
            log(c, "evento " + type + " ignorato: dashcam non attiva");
            return;
        }
        d.events++;
        d.rec.trigger(type, Archivio.eventsDir(c));
        log(c, "evento " + type + " · salvato in " + (Archivio.isUsb(c, Archivio.eventsDir(c)) ? "chiavetta" : "memoria interna"));
    }

    private static void log(Context c, String s) {
        if (!s.equals(lastLog)) {
            lastLog = s;
            Store.put(c, "360.dashcam", s);
        }
    }

    // ---------------------------------------------------------------- servizio

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        L.init(this, Store.language(this));
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("dashcam", L.s(R.string.h_dashcam), NotificationManager.IMPORTANCE_LOW));
        startForeground(362, new Notification.Builder(this, "dashcam").setSmallIcon(R.drawable.ic_cam360)
                .setContentTitle(L.s(R.string.dc_recording)).setOngoing(true).build());
        rearOnly = Dotazione.rearOnly(this);
        loopDir = Archivio.loopDir(this);
        startedAt = System.currentTimeMillis();
        rec = new Registratore(this, rearOnly, false, loopDir, new Registratore.Listener() {
            @Override
            public void motion() {
            }

            @Override
            public void error(String why) {
                log(Dashcam.this, "errore: " + why);
                ui.post(() -> stopNow("errore delle telecamere"));
            }

            @Override
            public void clip(File f, String type) {
                Store.log(Dashcam.this, "dashcam: clip " + type + " salvata (" + (f.length() / 1024) + " kB)");
            }
        });
        rec.start();
        recording = true;
        log(this, "avvio · " + (rearOnly ? "retrocamera" : "360°") + " · " + (loopDir != null
                ? "registrazione continua sulla chiavetta" : "senza chiavetta: solo eventi") + " · eventi in "
                + (Archivio.isUsb(this, Archivio.eventsDir(this)) ? "chiavetta" : "memoria interna"));
        if (Store.saveButton(this)) showButton();
        ui.postDelayed(usbCheck, 15_000);
    }

    /** Chiavetta inserita o tolta durante la marcia. */
    private final Runnable usbCheck = new Runnable() {
        @Override
        public void run() {
            if (rec == null) return;
            File now = Archivio.loopDir(Dashcam.this);
            boolean was = loopDir != null, is = now != null;
            if (was != is) {
                loopDir = now;
                rec.setLoopDir(now);
                log(Dashcam.this, is ? "chiavetta inserita: registrazione continua" : "chiavetta tolta: solo eventi");
            }
            ui.postDelayed(this, 15_000);
        }
    };

    private void showButton() {
        try {
            WindowManager wm = getSystemService(WindowManager.class);
            float d = getResources().getDisplayMetrics().density;
            SaveButton v = new SaveButton(this);
            v.setContentDescription(L.s(R.string.dc_save));
            v.setOnClickListener(x -> saveEvent(this, "evento"));
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(Math.round(64 * d), Math.round(64 * d),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | (Store.controlsLeft(this) ? Gravity.LEFT : Gravity.RIGHT);
            lp.x = Math.round(16 * d);
            lp.y = Math.round(96 * d);
            wm.addView(v, lp);
            button = v;
        } catch (Throwable e) {
            Store.log(this, "dashcam: pulsante Salva evento non mostrato (" + e.getClass().getSimpleName() + ")");
        }
    }

    private void hideButton() {
        if (button == null) return;
        try {
            getSystemService(WindowManager.class).removeView(button);
        } catch (Throwable ignored) {
        }
        button = null;
    }

    private synchronized void releaseCameras(String why) {
        Registratore r = rec;
        rec = null;
        recording = false;
        if (r == null) return;
        r.stop();
        pauseWhy = why;
        long min = (System.currentTimeMillis() - startedAt) / 60000;
        log(this, "fine (" + why + ") · " + min + " min · spezzoni " + r.segments + " · eventi " + events + " · clip " + r.clips);
    }

    private void stopNow(String why) {
        releaseCameras(why);
        stopSelf();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        hideButton();
        releaseCameras(pauseWhy.isEmpty() ? "servizio fermato" : pauseWhy);
        instance = null;
        pauseWhy = "";
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Pulsante tondo rosso "REC": un tocco salva l'evento (breve conferma visiva). */
    private static final class SaveButton extends android.view.View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private long flashUntil;

        SaveButton(Context c) {
            super(c);
            setClickable(true);
        }

        @Override
        public boolean performClick() {
            flashUntil = System.currentTimeMillis() + 1200;
            invalidate();
            postDelayed(this::invalidate, 1300);
            return super.performClick();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
            boolean flash = System.currentTimeMillis() < flashUntil;
            p.setColor(0xD915171B);
            c.drawCircle(w / 2, h / 2, r, p);
            p.setColor(flash ? 0xFF34C77B : 0xFFE5484D);
            c.drawCircle(w / 2, h / 2, r * 0.42f, p);
        }
    }

    /** Broadcast com.mg4.cam360.SALVA_EVENTO (launcher, tasti del volante, MG4 Collaudo). */
    public static final class SaveReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            saveEvent(c.getApplicationContext(), "evento");
        }
    }
}
