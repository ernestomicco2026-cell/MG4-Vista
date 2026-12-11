package com.mg4.cam360;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.view.Surface;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 0.0.1: anteprima per il riquadro del launcher MG4 (telecamera laterale quando si mette la freccia), solo sulle auto
 * con la 360°.
 * <p>
 * Il launcher si collega a questo servizio (permesso signature {@code com.mg4.cam360.permission.ANTEPRIMA}: solo app
 * con la firma platform), gli presta la superficie della sua TextureView e chiede il lato; MG4 Vista apre il motore
 * delle telecamere già installato in auto e ci disegna la telecamera laterale. API scritta da zero, documentata in
 * docs/ANTEPRIMA_API.md (nomi, transazioni e codici sono di MG4 Vista).
 * <p>
 * Mai due cose sulle telecamere insieme: l'anteprima si chiude da sola (e non si apre) in retromarcia, col tasto 360,
 * quando MG4 Vista è davanti, durante la sentinella e durante il test automatico. Riga di log 360.anteprima.
 */
public final class Anteprima extends Service {
    // ---------------------------------------------------------------- contratto (docs/ANTEPRIMA_API.md)
    static final String DESCRIPTOR = "com.mg4.vista.anteprima";
    static final int API_VERSION = 1;
    static final int T_VERSIONE = IBinder.FIRST_CALL_TRANSACTION, T_MOSTRA = IBinder.FIRST_CALL_TRANSACTION + 1,
            T_NASCONDI = IBinder.FIRST_CALL_TRANSACTION + 2, T_STATO = IBinder.FIRST_CALL_TRANSACTION + 3;
    static final int LATO_SINISTRO = 1, LATO_DESTRO = 2;
    static final int OK = 0, E_OCCUPATA = 1, E_NON_DISPONIBILE = 2, E_LATO = 3, E_SUPERFICIE = 4, E_MOTORE = 5;
    static final int S_FERMA = 0, S_AVVIO = 1, S_PRONTA = 2, S_OCCUPATA = 3, S_NON_DISPONIBILE = 4, S_ERRORE = 5;
    /** "Pronta": l'ultimo fotogramma è più giovane di così. */
    static final long FRESH_MS = 1500;

    private static final Object LOCK = new Object();
    private static volatile Session session;
    private static volatile String lastLog = "";

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // il launcher si è staccato (anche se è morto): niente telecamere accese senza nessuno che le guarda
        closeAll(this, "launcher scollegato");
        return false;
    }

    private final Binder binder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case T_VERSIONE:
                    data.enforceInterface(DESCRIPTOR);
                    reply.writeNoException();
                    reply.writeInt(API_VERSION);
                    return true;
                case T_MOSTRA: {
                    data.enforceInterface(DESCRIPTOR);
                    int side = data.readInt();
                    Surface surface = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                    int w = data.readInt(), h = data.readInt();
                    int r = show(getApplicationContext(), side, surface, w, h);
                    reply.writeNoException();
                    reply.writeInt(r);
                    return true;
                }
                case T_NASCONDI:
                    data.enforceInterface(DESCRIPTOR);
                    closeAll(getApplicationContext(), "richiesta del launcher");
                    reply.writeNoException();
                    reply.writeInt(OK);
                    return true;
                case T_STATO: {
                    data.enforceInterface(DESCRIPTOR);
                    Session s = session;
                    int st = stateNow(getApplicationContext());
                    long age = s == null || s.lastFrameAt == 0 ? -1 : System.currentTimeMillis() - s.lastFrameAt;
                    reply.writeNoException();
                    reply.writeInt(st);
                    reply.writeInt(s == null ? 0 : s.side);
                    reply.writeLong(age);
                    reply.writeLong(s == null ? 0 : s.frames);
                    return true;
                }
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    };

    // ---------------------------------------------------------------- regole

    /** Motivo per cui l'anteprima non si può aprire adesso, null se si può. */
    static String blocker(Context c) {
        if (!Dotazione.is360(c)) return "dotazione " + Dotazione.name(Dotazione.get(c));
        if (!Store.preview(c)) return "anteprima spenta nelle impostazioni";
        if (Store.engineBlocked(c)) return "motore bloccato: " + Store.engineError(c);
        if (Cam360Activity.visible) return "MG4 Vista davanti";
        if (Sentinella.active()) return "sentinella attiva";
        if (AutoTest.running) return "test automatico";
        if (CarState.gear == CarData.GEAR_REVERSE) return "retromarcia";
        return null;
    }

    static int stateNow(Context c) {
        Session s = session;
        if (s != null) {
            if (s.failed) return S_ERRORE;
            if (s.lastFrameAt > 0 && System.currentTimeMillis() - s.lastFrameAt < FRESH_MS) return S_PRONTA;
            return S_AVVIO;
        }
        String b = blocker(c);
        if (b == null) return S_FERMA;
        return Dotazione.is360(c) && Store.preview(c) && !Store.engineBlocked(c) ? S_OCCUPATA : S_NON_DISPONIBILE;
    }

    /** Anteprima aperta (le altre aperture automatiche aspettano). */
    static boolean busy() {
        Session s = session;
        return s != null && !s.failed;
    }

    private static void log(Context c, String s) {
        if (!s.equals(lastLog)) {
            lastLog = s;
            Store.put(c, "360.anteprima", s);
        }
    }

    static int show(Context c, int side, Surface surface, int w, int h) {
        if (side != LATO_SINISTRO && side != LATO_DESTRO) return E_LATO;
        if (surface == null || !surface.isValid() || w <= 0 || h <= 0) return E_SUPERFICIE;
        if (!Avviso.accepted(c)) {   // 0.0.6: avviso di sicurezza non accettato: niente anteprima, resta l'originale
            log(c, "rifiutata: avviso di sicurezza non ancora accettato");
            return E_NON_DISPONIBILE;
        }
        String b = blocker(c);
        if (b != null) {
            log(c, "rifiutata: " + b);
            return Dotazione.is360(c) && Store.preview(c) && !Store.engineBlocked(c) ? E_OCCUPATA : E_NON_DISPONIBILE;
        }
        Dashcam.pause(c, "anteprima del launcher");
        synchronized (LOCK) {
            Session old = session;
            // stesso lato già aperto e sano: niente da fare (resta la superficie della prima chiamata)
            if (old != null && old.side == side && !old.failed && !old.stopping) return OK;
            if (old != null) old.stop(1500);
            Session s = new Session(c, side, surface, w, h);
            session = s;
            s.start();
        }
        log(c, "aperta lato " + (side == LATO_SINISTRO ? "sinistro" : "destro") + " (" + w + "×" + h + ")");
        return OK;
    }

    /** Chiude l'anteprima e libera le telecamere (aspetta al massimo 1,5 s). */
    static void closeAll(Context c, String why) {
        Session s;
        synchronized (LOCK) {
            s = session;
            session = null;
        }
        if (s == null) return;
        s.stop(1500);
        log(c, "chiusa (" + why + ") · " + s.frames + " fotogrammi");
    }

    // ---------------------------------------------------------------- disegno sulla superficie del launcher

    private static final class Session {
        final Context ctx;
        final int side, w, h;
        final Surface surface;
        final HandlerThread thread = new HandlerThread("mg4-vista-anteprima");
        Handler hd;
        volatile boolean stopping, failed;
        volatile long lastFrameAt, frames, startedAt;
        AvmEngine engine;
        EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        EGLContext egl = EGL14.EGL_NO_CONTEXT;
        EGLSurface win = EGL14.EGL_NO_SURFACE;
        boolean corrected;

        Session(Context c, int side, Surface surface, int w, int h) {
            ctx = c.getApplicationContext();
            this.side = side;
            this.surface = surface;
            this.w = w;
            this.h = h;
            corrected = Store.corrected(ctx);
        }

        void start() {
            startedAt = System.currentTimeMillis();
            thread.start();
            hd = new Handler(thread.getLooper());
            hd.post(this::open);
        }

        private void open() {
            try {
                dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                int[] ver = new int[2];
                EGL14.eglInitialize(dpy, ver, 0, ver, 1);
                int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                        EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE};
                EGLConfig[] cfg = new EGLConfig[1];
                int[] n = new int[1];
                if (!EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("EGL");
                egl = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
                win = EGL14.eglCreateWindowSurface(dpy, cfg[0], surface, new int[]{EGL14.EGL_NONE}, 0);
                EGL14.eglMakeCurrent(dpy, win, win, egl);
                Motore.begin(ctx, Motore.WHO_PREVIEW);
                String err = AvmEngine.load(ctx);
                if (err != null) throw new IllegalStateException("librerie: " + err);
                engine = new AvmEngine();
                long t0 = System.currentTimeMillis();
                while (!stopping && !engine.openCameras(ctx)) {
                    if (System.currentTimeMillis() - t0 > 3000) throw new IllegalStateException("telecamere occupate");
                    sleep(150);
                }
                if (stopping) {
                    Motore.end(ctx, Motore.WHO_PREVIEW);   // 0.0.7: chiusa prima di partire, non è un crash
                    return;
                }
                byte[] calib = AvmEngine.calibration(ctx);
                if (calib == null || !engine.start(ctx, calib)) throw new IllegalStateException(calib == null ? "calibrazione" : engine.lastError);
                hd.post(this::frame);
            } catch (Throwable e) {
                fail(e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }

        private void frame() {
            if (stopping) return;
            try {
                int r = engine.feed();
                if (r == 0) {
                    frames++;
                    lastFrameAt = System.currentTimeMillis();
                    if (frames == 30) Motore.ok(ctx, Motore.WHO_PREVIEW);
                } else if (frames == 0 && System.currentTimeMillis() - startedAt > 4000) {
                    fail("nessuna immagine (" + r + ")");
                    return;
                }
                GLES20.glClearColor(0f, 0f, 0f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
                // riempie il riquadro mantenendo le proporzioni del motore (930×640), ritaglio al centro
                float s = Math.max(w / (float) AvmEngine.VIEW_W, h / (float) AvmEngine.VIEW_H);
                int vw = Math.round(AvmEngine.VIEW_W * s), vh = Math.round(AvmEngine.VIEW_H * s);
                GLES20.glViewport((w - vw) / 2, (h - vh) / 2, vw, vh);
                int mode = (side == LATO_SINISTRO ? 2 : 3) + (corrected ? 4 : 0);
                engine.draw(mode);
                EGL14.eglSwapBuffers(dpy, win);
            } catch (Throwable e) {
                fail("disegno: " + e);
                return;
            }
            hd.postDelayed(this::frame, 40);
        }

        private void fail(String why) {
            failed = true;
            Motore.end(ctx, Motore.WHO_PREVIEW);
            log(ctx, "errore: " + why);
            releaseOnThread();
        }

        private void releaseOnThread() {
            AvmEngine e = engine;
            engine = null;
            if (e != null) e.stop();
            try {
                if (dpy != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win);
                    if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, egl);
                }
            } catch (Throwable ignored) {
            }
            win = EGL14.EGL_NO_SURFACE;
            egl = EGL14.EGL_NO_CONTEXT;
            Motore.end(ctx, Motore.WHO_PREVIEW);   // anche chiusa prima delle 30 immagini
        }

        /** Ferma e aspetta che le telecamere siano libere (sul thread dell'anteprima). */
        void stop(long waitMs) {
            stopping = true;
            if (hd == null) return;
            CountDownLatch done = new CountDownLatch(1);
            hd.postAtFrontOfQueue(() -> {
                try {
                    releaseOnThread();
                } finally {
                    done.countDown();
                }
            });
            try {
                if (!done.await(waitMs, TimeUnit.MILLISECONDS)) Store.log(ctx, "anteprima: il thread non ha liberato in tempo");
            } catch (InterruptedException ignored) {
            }
            thread.quitSafely();
        }

        private static void sleep(long ms) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException ignored) {
            }
        }
    }
}
