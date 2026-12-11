package com.mg4.cam360;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Locale;

/**
 * Test automatico (0.2.3): raccoglie tutto quello che serve a capire come si comporta MG4 Vista su un'auto e lo manda
 * nel repository dei log (360-&lt;modello&gt;/…/test-automatico.txt).
 * <ol>
 *   <li>auto e software: modello, versione della 360 originale, configurazione di fabbrica (colore, tetto, guida…);</li>
 *   <li>dati dell'auto per 5 secondi: marcia, velocità, sterzo, frecce, sensori, gomme, telecamera coperta, urto,
 *       accelerazione, freno di stazionamento, rimorchio (con il manager che li fornisce);</li>
 *   <li>memoria e carico del sistema;</li>
 *   <li>prova del motore della 360 senza schermata (fotogrammi al secondo, riquadro dell'auto): solo in P, ad auto
 *       ferma, con la schermata chiusa; si interrompe subito se si mette la retromarcia o si apre la schermata.</li>
 * </ol>
 * Parte da solo una volta per versione (dal servizio) e si può rilanciare dalle impostazioni.
 */
final class AutoTest {
    static volatile boolean running;
    /** Interruzione immediata (retromarcia, schermata aperta). */
    static volatile boolean abort;

    private AutoTest() {
    }

    /** 0.0.7: test fatto per sbloccare il motore (una volta per accensione, ad auto ferma in P). */
    static final String WHY_UNBLOCK = "prova di sblocco del motore";

    static void runAsync(Context c, CarData car, String why) {
        if (running) return;
        Dashcam.pause(c, "test automatico");
        running = true;
        abort = false;
        Context ctx = c.getApplicationContext();
        new Thread(() -> {
            try {
                run(ctx, car, why);
            } catch (Throwable e) {
                Store.log(ctx, "test automatico: errore " + e);
            } finally {
                running = false;
            }
        }, "mg4-vista-test").start();
    }

    private static void run(Context c, CarData car, String why) {
        StringBuilder r = new StringBuilder();
        Store.log(c, "test automatico avviato (" + why + ")");
        r.append("=== TEST AUTOMATICO MG4 Vista ").append(Store.version(c)).append(" (").append(why).append(") ===\n");
        r.append("modello: ").append(Model.get(c)).append(" (").append(Model.how(c)).append(")\n");
        r.append("software: ").append(Model.software()).append('\n');
        r.append("360 originale: ").append(Original.describe(c)).append('\n');
        r.append("dotazione: ").append(Dotazione.describe(c)).append('\n');
        r.append("stato originale: ").append(Original.status(c)).append(" · presa di MG4 Vista: ").append(Original.leaseHeld(c)).append('\n');
        r.append("retromarcia apre: ").append(Convivenza.reverseOpens(c)).append('\n');

        // ---- 1. configurazione di fabbrica e immagine dell'auto
        for (int i = 0; i < 30 && !car.ready(); i++) sleep(200);
        CarLook.readConfig(c, car);
        r.append("\n[configurazione]\n").append(CarLook.configDump()).append('\n');
        r.append("codice colore: ").append(CarLook.colorCode()).append(" → ")
                .append(CarLook.knownColor() == null ? "non ancora in tabella" : CarLook.knownColor()).append('\n');
        Bitmap b = CarLook.bitmap(c);
        r.append("immagine auto dall'originale: ").append(b == null ? "NO" : b.getWidth() + "x" + b.getHeight()).append('\n');

        // ---- 2. dati dell'auto per 5 secondi
        r.append("\n[dati dell'auto, 10 letture in 5 s]\n");
        int[] ids = {CarData.GEAR, CarData.SPEED, CarData.WHEEL_ANGLE, CarData.IGNITION, CarData.TURN_LAMP,
                CarData.PDC_STATUS, CarData.PDC_FRONT[0], CarData.PDC_FRONT[1], CarData.PDC_FRONT[2], CarData.PDC_FRONT[3],
                CarData.PDC_REAR[0], CarData.PDC_REAR[1], CarData.PDC_REAR[2], CarData.PDC_REAR[3],
                CarData.PDC_FRONT_DIST, CarData.PDC_REAR_DIST, CarData.RCTA_LEFT, CarData.RCTA_RIGHT,
                CarData.TIRE_FL, CarData.TIRE_FR, CarData.TIRE_RL, CarData.TIRE_RR, CarData.CAMERA_SHELTER,
                CarData.CRASH, CarData.ACCEL, CarData.FAST_ACCEL, CarData.PARKING_BRAKE, CarData.TRAILER_MODE,
                CarData.TRAILER_CONNECTED};
        String[] names = {"marcia", "velocità", "sterzo", "accensione", "freccia", "sensori stato", "sens.ant 1",
                "sens.ant 2", "sens.ant 3", "sens.ant 4", "sens.post 1", "sens.post 2", "sens.post 3", "sens.post 4",
                "dist.ant", "dist.post", "traffico sx", "traffico dx", "gomma AS", "gomma AD", "gomma PS", "gomma PD",
                "telecamera coperta", "urto", "accelerazione", "acc. brusca", "freno staz.", "rimorchio modo",
                "rimorchio collegato"};
        boolean[] isFloat = new boolean[ids.length];
        isFloat[1] = isFloat[2] = isFloat[24] = isFloat[25] = true;
        StringBuilder[] rows = new StringBuilder[ids.length];
        for (int i = 0; i < ids.length; i++) rows[i] = new StringBuilder();
        for (int k = 0; k < 10 && !abort; k++) {
            for (int i = 0; i < ids.length; i++) {
                String v;
                if (isFloat[i]) {
                    float f = car.getFloat(ids[i]);
                    v = Float.isNaN(f) ? "-" : String.format(Locale.ROOT, "%.2f", f);
                } else {
                    int x = car.getInt(ids[i]);
                    v = x == CarData.NONE ? "-" : String.valueOf(x);
                }
                rows[i].append(k == 0 ? "" : " ").append(v);
            }
            sleep(500);
        }
        for (int i = 0; i < ids.length; i++)
            r.append(String.format(Locale.ROOT, "%-20s (%d, %s): %s%n", names[i], ids[i], car.sourceOf(ids[i]), rows[i]));

        // ---- 3. memoria e carico
        r.append("\n[sistema]\n").append(system(c)).append('\n');

        // ---- 4. motore della 360 senza schermata
        r.append("\n[motore della 360]\n");
        int gear = car.getInt(CarData.GEAR);
        float speed = car.getFloat(CarData.SPEED);
        boolean unblockRun = why.startsWith(WHY_UNBLOCK);
        if (Store.engineBlocked(c) && !unblockRun) r.append("saltato: motore bloccato (").append(Store.engineError(c)).append(")\n");
        else if (gear != 1) r.append("saltato: l'auto non è in P (marcia ").append(gear).append(")\n");
        else if (!Float.isNaN(speed) && Math.abs(speed) > 0.5f) r.append("saltato: auto in movimento\n");
        else if (Cam360Activity.visible) r.append("saltato: schermata MG4 Vista aperta\n");
        else if (Sentinella.active() || Anteprima.busy()) r.append("saltato: telecamere in uso (sentinella o anteprima)\n");
        else if (Dotazione.rearOnly(c)) r.append("sola retrocamera: ").append(RearCam.describeAll(c)).append(" (motore 360 non usato)\n");
        else if (!Dotazione.is360(c)) r.append("saltato: telecamere non riconosciute\n");
        else r.append(engineProbe(c, car));
        r.append("\n[sentinella]\n");
        Sentinella.Requisiti req = Sentinella.check(c, car);
        r.append(req.line()).append('\n');
        r.append("carico dopo il test: ").append(loadAvg()).append('\n');

        r.append("\n\n").append(Store.text(c));
        Store.setTestedVersion(c, Store.version(c));
        Store.log(c, "test automatico finito, invio del log");
        LogSend.sendText(c, "test-automatico", r.toString(), res -> Store.log(c, "test automatico: log " + res));
    }

    /** Prova del motore su una superficie fuori schermo (5 secondi), con la stessa protezione dai crash della schermata. */
    private static String engineProbe(Context c, CarData car) {
        StringBuilder r = new StringBuilder();
        EGLDisplay dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        EGLSurface surf = EGL14.EGL_NO_SURFACE;
        EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        AvmEngine engine = null;
        long t0 = System.currentTimeMillis();
        try {
            int[] ver = new int[2];
            EGL14.eglInitialize(dpy, ver, 0, ver, 1);
            int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0);
            ctx = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            int w = AvmEngine.VIEW_W + AvmEngine.TOP_W, h = AvmEngine.VIEW_H;
            surf = EGL14.eglCreatePbufferSurface(dpy, cfg[0], new int[]{EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, surf, surf, ctx);

            Motore.begin(c, Motore.WHO_TEST);
            String err = AvmEngine.load(c);
            r.append("librerie: ").append(err == null ? "ok (" + AvmEngine.loadInfo() + ")" : "ERRORE " + err).append('\n');
            if (err != null) {
                fail(c, "librerie: " + err);
                return r.toString();
            }
            engine = new AvmEngine();
            long tc = System.currentTimeMillis();
            boolean cams = false;
            while (!abort && System.currentTimeMillis() - tc < 3000) {
                if (engine.openCameras(c)) {
                    cams = true;
                    break;
                }
                sleep(150);
            }
            r.append("telecamere: ").append(cams ? "aperte in " + (System.currentTimeMillis() - tc) + " ms" : "NO (" + engine.lastError + ")").append('\n');
            r.append("versione motore: ").append(engine.version).append('\n');
            if (abort) return r.append("interrotto (retromarcia o schermata aperta)\n").toString();
            if (!cams) {
                // occupate da un'altra app: non è un guasto, quindi MG4 Vista non si blocca (come nella schermata)
                r.append("telecamere occupate: motore non bloccato\n");
                return r.toString();
            }
            byte[] calib = AvmEngine.calibration(c);
            r.append("calibrazione: ").append(calib == null ? "NO" : calib.length + " byte").append('\n');
            if (calib == null || !engine.start(c, calib)) {
                String why = calib == null ? "calibrazione non trovata" : engine.lastError;
                r.append("avvio motore: ERRORE ").append(why).append('\n');
                fail(c, why);
                return r.toString();
            }
            float[] box = engine.carBox();
            r.append("riquadro auto 2D: ").append(box == null ? "-" : box[0] + "," + box[1] + "," + box[2] + "," + box[3]).append('\n');
            int ok = 0, bad = 0, lastErr = 0;
            long ts = System.currentTimeMillis();
            while (!abort && System.currentTimeMillis() - ts < 5000) {
                int res = engine.feed();
                if (res == 0) ok++;
                else {
                    bad++;
                    lastErr = res;
                }
                GLES20.glViewport(0, 0, AvmEngine.VIEW_W, AvmEngine.VIEW_H);
                engine.draw(1);
                GLES20.glViewport(AvmEngine.VIEW_W, 0, AvmEngine.TOP_W, AvmEngine.VIEW_H);
                engine.draw(512);
                GLES20.glFinish();
                if (car.getInt(CarData.GEAR) == CarData.GEAR_REVERSE) abort = true;
            }
            float secs = (System.currentTimeMillis() - ts) / 1000f;
            r.append(String.format(Locale.ROOT, "immagini: %d ok, %d errori (ultimo %d) in %.1f s → %.1f fotogrammi/s%n",
                    ok, bad, lastErr, secs, ok / Math.max(0.1f, secs)));
            if (abort) r.append("interrotto (retromarcia o schermata aperta)\n");
            else if (ok == 0) fail(c, "nessuna immagine dalle telecamere (" + lastErr + ")");
            else {
                Store.setEngineOk(c, "test automatico · " + engine.version);
                // 0.0.7: motore partito e almeno 30 immagini ad auto ferma: se era bloccato si sblocca da solo
                if (ok >= 30) Motore.unblockedByTest(c);
                else r.append("immagini meno di 30: nessuno sblocco\n");
                r.append(wheelTiles(c, engine, box)).append('\n');
            }
        } catch (Throwable e) {
            r.append("ERRORE: ").append(e).append('\n');
            fail(c, "test: " + e);
        } finally {
            if (engine != null) engine.stop();
            Motore.end(c, Motore.WHO_TEST);
            try {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
                if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
            } catch (Throwable ignored) {
            }
            r.append("durata prova: ").append(System.currentTimeMillis() - t0).append(" ms\n");
        }
        return r.toString();
    }

    /**
     * 0.0.3: prova della vista "Ruote" con la stessa strada della schermata: vista dall'alto disegnata dal motore,
     * copia dei quattro pezzi intorno alle ruote in texture (TileBlit), schermo pulito, texture rimesse e luminosità
     * misurata. 0.0.4: tolta la chiamata GL_LINE_SMOOTH (la schermata non la fa più): se in coda c'è ancora un errore
     * vecchio lo lascia il motore, e la riga lo dice. Scrive verifica.vistaRuote.
     */
    private static String wheelTiles(Context c, AvmEngine engine, float[] box) {
        try {
            int tw = AvmEngine.TOP_W, th = AvmEngine.TOP_H;
            float l = 171, t = 194, rr = 279, bb = 446;   // riquadro tipico della MG4 (log 0.0.2), se il motore non lo dà
            if (box != null && box[2] > box[0] && box[3] > box[1] && box[2] <= tw && box[3] <= th) {
                l = box[0]; t = box[1]; rr = box[2]; bb = box[3];
            }
            int s = 100;
            // pezzi (x, y dall'alto) accanto alle ruote: fuori dalla zona cieca, metà sopra e metà sotto l'asse
            float[][] at = {{l - s, t + 20}, {rr, t + 20}, {l - s, bb - 20 - s}, {rr, bb - 20 - s}};
            TileBlit tb = new TileBlit();
            int[][] gl = new int[4][];
            boolean copied = true;
            for (int i = 0; i < 4; i++) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
                GLES20.glViewport(0, 0, tw, th);
                engine.draw(512);
                int x = Math.max(0, Math.round(at[i][0])), y = Math.max(0, Math.round(th - at[i][1] - s));
                gl[i] = new int[]{x, y, s, s};
                if (!tb.copy(i, x, y, s, s)) copied = false;
            }
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            if (!copied) {
                Store.put(c, "verifica.vistaRuote", "✗ copia nei riquadri non riuscita (" + tb.error + "): la schermata mostra le telecamere laterali intere");
                return "vista ruote: copia ERRORE " + tb.error;
            }
            StringBuilder lum = new StringBuilder();
            int dark = 0;
            for (int i = 0; i < 4; i++) {
                tb.draw(i, gl[i][0], gl[i][1], s, s, AvmEngine.VIEW_W + AvmEngine.TOP_W, AvmEngine.VIEW_H);
            }
            GLES20.glFinish();
            for (int i = 0; i < 4; i++) {
                java.nio.ByteBuffer px = java.nio.ByteBuffer.allocateDirect(s * 4);
                GLES20.glReadPixels(gl[i][0], gl[i][1] + s / 2, s, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px);
                long sum = 0;
                for (int k = 0; k < s; k++) sum += (px.get(k * 4) & 0xFF) + (px.get(k * 4 + 1) & 0xFF) + (px.get(k * 4 + 2) & 0xFF);
                int v = (int) (sum / (s * 3));
                if (v < Cam360Activity.WHEEL_MIN_LUMA) dark++;
                lum.append(i == 0 ? "" : ", ").append(v);
            }
            String stale = tb.staleError != 0 ? " · errore GL " + tb.staleError + " in coda tolto prima della copia" : "";
            Store.put(c, "verifica.vistaRuote", dark == 0 ? "✓ immagine nei 4 riquadri (luminosità " + lum + ")" + stale
                    : "✗ " + dark + " riquadri scuri (luminosità " + lum + ", soglia " + Cam360Activity.WHEEL_MIN_LUMA + ")" + stale);
            return "vista ruote: luminosità " + lum + stale;
        } catch (Throwable e) {
            Store.put(c, "verifica.vistaRuote", "non disponibile: " + e.getClass().getSimpleName());
            return "vista ruote: ERRORE " + e;
        }
    }

    /** Errore del motore nel test: come nella schermata, la retromarcia torna alla 360 originale. */
    private static void fail(Context c, String why) {
        Store.blockEngine(c, "test automatico: " + why);
        Original.applyTakeover(c);
    }

    private static String system(Context c) {
        try {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return "memoria: " + mi.availMem / 1048576 + " MB libera su " + mi.totalMem / 1048576 + " MB, poca=" + mi.lowMemory
                    + "\ncarico: " + loadAvg() + "\nprocessori: " + Runtime.getRuntime().availableProcessors();
        } catch (Throwable e) {
            return "errore: " + e;
        }
    }

    private static String loadAvg() {
        try {
            return new String(Files.readAllBytes(Paths.get("/proc/loadavg")), "UTF-8").trim();
        } catch (Throwable e) {
            return "-";
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
