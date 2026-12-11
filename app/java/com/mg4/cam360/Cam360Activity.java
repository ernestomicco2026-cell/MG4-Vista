package com.mg4.cam360;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Schermata MG4 Vista in stile Tesla (palette del launcher): a sinistra marce, velocità, distanza e la vista dall'alto
 * vera con l'auto originale; a destra la telecamera scelta in una scheda arrotondata, con il selettore a pillola.
 * In modalità "Dall'alto" la scheda grande mostra la vista dall'alto ingrandita e il pannello l'auto con i sensori.
 * <p>
 * Sicurezza: se il motore non parte (librerie, telecamere, calibrazione, crash) MG4 Vista si blocca da sola e, se era
 * stata aperta dalla retromarcia o dalla freccia, apre subito la 360 originale. Da lì in poi si usa l'originale finché
 * non si riprova dalle impostazioni. Oltre i 15 km/h si chiude (come l'originale).
 */
public final class Cam360Activity extends Activity implements Overlay.Listener, SettingsPanel.Host {
    static final String EXTRA_VIEW = "vista", EXTRA_AUTO = "automatica", EXTRA_WHY = "motivo";
    static final int VIEW_FRONT = 0, VIEW_BACK = 1, VIEW_LEFT = 2, VIEW_RIGHT = 3, VIEW_TOP = 4, VIEW_WHEELS = 5;
    static final String ACTION_APP_CLOSE = "com.android.systemui.ACTION_HARD_KEY_APP_CLOSE";
    /** Ingrandimento della vista dall'alto nella scheda grande (altezza della vista / altezza della scheda). */
    static final float TOP_ZOOM = 1.3f;
    /** 0.0.3: larghezza della scheda dei dati (unità a 720 di altezza). */
    static final int INFO_W = 360;
    /** Schermata visibile (il test automatico non parte e, se è in corso, si interrompe). */
    static volatile boolean visible;
    /** 0.0.1: ultimo onResume (il servizio controlla che la schermata parta entro 2 s dalla retromarcia). */
    static volatile long resumedAt;
    private static java.lang.ref.WeakReference<Cam360Activity> current = new java.lang.ref.WeakReference<>(null);
    /** 0.0.1: auto con la sola retrocamera (Camera2, niente motore 360). */
    private boolean rearOnly;
    private android.view.TextureView tex;
    private RearCam rear;
    private static final int GOOD_FRAMES = 30;
    private static final long CAMERA_RETRY_MS = 4000, FIRST_FRAME_MS = 4000;
    private boolean announced;
    /** Pausa durante la chiamata di emergenza: telecamere lasciate aperte, la schermata resta viva sotto. */
    private boolean keptForECall;

    private Theme t;
    private float dp;
    private FrameLayout root;
    private GLSurfaceView gl;
    private Overlay ov;
    private View settings;
    private TextView diagText;

    private volatile int view = VIEW_BACK;
    private volatile boolean auto;
    private volatile boolean staticLines, dynamicLines, corrected;
    private volatile float angle;
    private volatile boolean closing;
    private volatile float bgR, bgG, bgB;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private HandlerThread carThread;
    private Handler carH;
    private CarData car;
    private int lastGear = CarData.NONE;
    private long fastSince;

    // ---- stato del motore (thread OpenGL)
    private enum State { LOAD, CAMERAS, RUN, FAILED }

    private volatile State state = State.LOAD;
    private volatile AvmEngine engine;
    private long camerasSince, runSince;
    private int goodFrames;
    private volatile boolean startMarked;
    // disposizione nella superficie OpenGL (pixel, origine in basso a sinistra)
    private volatile int surfW, surfH, camX, camY, camW, camH, birdX, birdY, birdW, birdH, zoomX, zoomY, zoomW, zoomH;
    /** Riquadri della vista "Ruote" sullo schermo (sinistra, alto, destra, basso; origine in alto a sinistra). */
    private volatile float[] wheelTiles = new float[16];
    private volatile int wheelZoom = 1, guides = Store.GUIDES_PATH;
    private long lastImmersive;
    private boolean probed;

    private final BroadcastReceiver closeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (getPackageName().equals(i.getStringExtra("PACKAGE_NAME"))) finish();
        }
    };

    /** Chiude la schermata subito (ripiego all'originale, retromarcia su auto con sola retrocamera). */
    static void closeForOriginal() {
        new Handler(Looper.getMainLooper()).post(() -> {
            Cam360Activity a = current.get();
            if (a != null && !a.isFinishing()) {
                a.auto = false;
                a.finish();
            }
        });
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        L.init(this, Store.language(this));
        dp = getResources().getDisplayMetrics().density;
        readIntent(getIntent());
        ReverseService.start(this);
        // 0.0.6: avviso di sicurezza non ancora accettato: MG4 Vista non mostra telecamere. Ad auto ferma in P si
        // mostra l'avviso; marcia ancora non letta = ferma (primo avvio, servizio non partito: la retromarcia originale funziona da sola). In R o in marcia resta la telecamera originale.
        if (!Avviso.accepted(this)) {
            int g = CarState.gear;
            float sp = CarState.speed;
            boolean parked = (g == 1 || g == CarData.NONE) && (Float.isNaN(sp) || Math.abs(sp) < 3);
            Store.put(this, "avviso.sicurezza", "schermata chiesta senza avviso accettato (marcia " + g + "): "
                    + (parked ? "mostro l'avviso" : "resta la telecamera originale"));
            if (parked) {
                startActivity(new Intent(this, AvvisoActivity.class).putExtra(AvvisoActivity.EXTRA_THEN_OPEN, true));
            } else if (!Dotazione.rearOnly(this) && Original.installed(this)
                    && (g == CarData.GEAR_REVERSE || Float.isNaN(sp) || Math.abs(sp) < 15)) {
                // come il servizio: la 360 originale si apre al posto di MG4 Vista solo a passo di manovra (o in R)
                Original.open(this, originalMode(), "avviso di sicurezza non accettato");
            }
            finish();
            return;
        }
        current = new java.lang.ref.WeakReference<>(this);
        // mai due cose sulle telecamere: la schermata ha la precedenza su anteprima e sentinella
        if (Sentinella.active()) Sentinella.stop(this, Sentinella.END_SCREEN);
        Anteprima.closeAll(this, "schermata aperta");
        Dashcam.pause(this, "schermata di MG4 Vista");
        rearOnly = Dotazione.rearOnly(this);

        // l'avvio precedente del motore non è finito: 0.0.7 si blocca solo con una prova vera (Motore.check)
        if (!rearOnly && Motore.check(this, "apertura della schermata")) {
            Original.applyTakeover(this);
            LogSend.send(this, "crash-motore", null);
            if (auto) {
                Original.open(this, originalMode(), "motore bloccato dopo un crash all'avvio precedente");
                finish();
                return;
            }
        }
        if (!rearOnly) {
            OriginalSettings.importOnce(this);
            Original.screen360(this, true);
        }
        staticLines = Store.staticLines(this);
        dynamicLines = Store.dynamicLines(this);
        corrected = Store.corrected(this);
        wheelZoom = Store.wheelZoom(this);
        guides = Store.guides(this);
        build();
        fullScreen();
        registerReceiver(closeReceiver, new IntentFilter(ACTION_APP_CLOSE));
        startCar();
        loadCarImage();
        int dot = Dotazione.get(this);
        if (dot == Dotazione.UNKNOWN) {
            state = State.FAILED;
            ov.message = L.s(R.string.st_no_camera);
        } else if (rearOnly) {
            ov.message = L.s(R.string.st_loading);
        } else if (Store.engineBlocked(this)) {
            state = State.FAILED;
            ov.message = L.f(R.string.st_error, Store.engineError(this)) + "  " + L.s(R.string.st_blocked);
            SettingsPanel.openAt(SettingsPanel.SEC_SYSTEM);
            showSettings();
        } else if (!Original.installed(this)) {
            state = State.FAILED;
            ov.message = L.s(R.string.st_no_original);
        } else {
            ov.message = L.s(R.string.st_loading);
        }
        String summary = Store.sentinelSummary(this);
        if (!summary.isEmpty()) {
            Store.setSentinelSummary(this, "");
            final String m = summary;
            ui.postDelayed(() -> {
                if (ov != null && ov.message == null) {
                    ov.message = m;
                    ov.invalidate();
                    ui.postDelayed(() -> {
                        if (ov != null && m.equals(ov.message)) {
                            ov.message = null;
                            ov.invalidate();
                        }
                    }, 8000);
                }
            }, 1500);
        }
    }

    private int originalMode() {
        return view == VIEW_BACK ? 1 : view == VIEW_LEFT ? 2 : view == VIEW_RIGHT ? 3 : 0;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        readIntent(i);
        if (ov != null) {
            ov.view = view;
            ov.invalidate();
        }
    }

    private void readIntent(Intent i) {
        if (i == null) return;
        view = i.hasExtra(EXTRA_VIEW) ? i.getIntExtra(EXTRA_VIEW, VIEW_BACK) : VIEW_BACK;
        auto = i.getBooleanExtra(EXTRA_AUTO, false);
        String why = i.getStringExtra(EXTRA_WHY);
        Store.log(this, "apertura: " + (why != null ? why : "a mano") + ", vista " + view);
    }

    private void loadCarImage() {
        new Thread(() -> {
            android.graphics.Bitmap bm = CarLook.bitmap(this);
            android.graphics.Bitmap side = CarLook.side(this);
            ui.post(() -> {
                if (ov == null) return;
                ov.car = bm;
                ov.carSide = side;
                ov.invalidate();
            });
        }, "mg4-vista-auto-img").start();
    }

    // =====================================================================================================
    // interfaccia

    private void build() {
        t = Theme.resolve(this);
        bgR = Color.red(t.bg) / 255f;
        bgG = Color.green(t.bg) / 255f;
        bgB = Color.blue(t.bg) / 255f;
        root = new FrameLayout(this);
        root.setBackgroundColor(t.bg);
        if (rearOnly) {
            // 0.0.1: sola retrocamera, immagine posteriore a tutta scheda (Camera2)
            tex = new android.view.TextureView(this);
            tex.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture st, int w, int h) {
                    startRear();
                }

                @Override
                public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture st, int w, int h) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture st) {
                    stopRear();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture st) {
                }
            });
            root.addView(tex, new FrameLayout.LayoutParams(-1, -1));
        } else {
            gl = new GLSurfaceView(this);
            gl.setEGLContextClientVersion(2);
            gl.setEGLConfigChooser(new OriginalConfigChooser());
            gl.setRenderer(new Renderer());
            gl.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
            root.addView(gl, new FrameLayout.LayoutParams(-1, -1));
        }
        ov = new Overlay(this);
        ov.rearOnly = rearOnly;
        ov.sentinelOn = Sentinella.available(this);
        ov.theme = t;
        ov.listener = this;
        ov.view = view;
        ov.sensorsOn = Store.sensors(this);
        ov.linesOn = staticLines || dynamicLines;
        ov.linesLabel = linesName(Store.linesMode(this));
        ov.guides = guides;
        ov.wheelZoom = wheelZoom;
        ov.camBars = Store.camBars(this);
        ov.tiresOn = Store.showTires(this);
        ov.steerInvert = Store.steerInvert(this);
        ov.alphaBadge = L.s(R.string.alpha_badge);   // 0.0.6: striscia ALPHA fissa in alto
        ov.alphaText = L.s(R.string.alpha_strip);
        root.addView(ov, new FrameLayout.LayoutParams(-1, -1));
        root.addOnLayoutChangeListener((v, l, tp, r, btm, ol, ot, or, ob) -> layoutCards());
        setContentView(root);
        watchBars();
    }

    /**
     * Disposizione "B" (0.0.3, scelta di Ernesto): tre schede come il launcher, fondo del tema, raggio 28, margine 20,
     * spazio 16 (unità = altezza / 720).
     * <ul>
     *   <li>scheda dei dati dal lato del guidatore (larga 360): marcia, velocità, scelta della visuale, distanza;</li>
     *   <li>al centro la vista dall'alto del motore, con le sue proporzioni (450×640), sempre presente;</li>
     *   <li>dall'altra parte la telecamera, che riempie la larghezza della scheda ed è ancorata in basso; in "Dall'alto"
     *       è quella di marcia (posteriore in R, anteriore altrimenti), in "Ruote" i quattro riquadri.</li>
     * </ul>
     * Sola retrocamera: scheda dei dati (senza visuali) e retrocamera grande.
     */
    /** 0.0.6: altezza della striscia ALPHA fissa in alto (dp a 720 px di altezza). */
    static final int ALPHA_H = 36;

    private void layoutCards() {
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        float u = Math.max(0.5f, h / 720f);
        int m = Math.round(20 * u), gap = Math.round(16 * u), iw = Math.round(INFO_W * u);
        boolean left = Store.controlsLeft(this);
        // 0.0.6: striscia ALPHA fissa in alto; le schede partono sotto
        int sh = Math.round(ALPHA_H * u), sTop = Math.round(10 * u), t = sTop + sh + Math.round(10 * u);
        ov.alphaStrip.set(m, sTop, w - m, sTop + sh);
        int ch = h - t - m;
        ov.panel.set(0, 0, w, h);
        ov.zoom.setEmpty();
        if (rearOnly) {
            int infoL = left ? m : w - m - iw, camL = left ? m + iw + gap : m;
            int cw = w - 2 * m - gap - iw;
            ov.info.set(infoL, t, infoL + iw, t + ch);
            ov.camCard.set(camL, t, camL + cw, t + ch);
            ov.birdCard.setEmpty();
            ov.camImage.set(ov.camCard);
            layoutTexture(cw, ch, m);
            ov.invalidate();
            return;
        }
        int bw = Math.round(ch * AvmEngine.TOP_W / (float) AvmEngine.TOP_H);
        int cw = w - 2 * m - 2 * gap - bw - iw;
        int infoL = left ? m : w - m - iw;
        int birdL = left ? m + iw + gap : m + cw + gap;
        int camL = left ? m + iw + gap + bw + gap : m;
        ov.info.set(infoL, t, infoL + iw, t + ch);
        ov.camCard.set(camL, t, camL + cw, t + ch);
        ov.birdCard.set(birdL, t, birdL + bw, t + ch);
        int vh = Math.round(cw * AvmEngine.VIEW_H / (float) AvmEngine.VIEW_W);
        surfH = h;
        surfW = w;
        camX = camL;
        camW = cw;
        camH = vh;
        camY = vh >= ch ? m : m + (ch - vh) / 2;   // ancorata in basso alla scheda (origine OpenGL in basso)
        birdX = birdL;
        birdW = bw;
        birdH = ch;
        birdY = m;
        // immagine della telecamera sullo schermo (ancorata in basso alla scheda)
        ov.camImage.set(camL, t + ch - vh, camL + cw, t + ch);
        // vista "Ruote": 2×2 in tutta la scheda della telecamera (la scelta delle visuali è nella scheda dei dati)
        float in = 10 * u, g = 10 * u, top = t + in;
        float tw = (cw - 2 * in - g) / 2f, th = (t + ch - in - top - g) / 2f;
        float[] wt = new float[16];
        for (int i = 0; i < 4; i++) {
            float l = camL + in + (i % 2) * (tw + g), tp = top + (i / 2) * (th + g);
            wt[i * 4] = l;
            wt[i * 4 + 1] = tp;
            wt[i * 4 + 2] = l + tw;
            wt[i * 4 + 3] = tp + th;
            ov.wheelTile[i].set(l, tp, l + tw, tp + th);
        }
        wheelTiles = wt;
        ov.invalidate();
    }

    // ---- sola retrocamera (0.0.1)

    private android.util.Size rearSize = new android.util.Size(1280, 720);
    private volatile int rearFrames;
    private boolean rearLogged;

    private void layoutTexture(int cw, int ch, int m) {
        if (tex == null) return;
        // riempie la scheda mantenendo le proporzioni (ritaglio al centro): matrice sulla TextureView
        float iw = rearSize.getWidth(), ih = rearSize.getHeight();
        float s = Math.max(cw / iw, ch / ih);
        android.graphics.Matrix mx = new android.graphics.Matrix();
        int vw = root.getWidth(), vh = root.getHeight();
        if (vw <= 0 || vh <= 0) return;
        mx.setScale(iw * s / vw, ih * s / vh, vw / 2f, vh / 2f);
        // 0.0.3: la scheda non è più al centro dello schermo (c'è la scheda dei dati): si sposta sul suo centro
        android.graphics.RectF card = ov.camCard;
        if (card.width() > 0) mx.postTranslate(card.centerX() - vw / 2f, card.centerY() - vh / 2f);
        tex.setTransform(mx);
    }

    private void startRear() {
        if (rear != null || tex == null || !tex.isAvailable()) return;
        String id = RearCam.pick(this, null);
        if (id != null) rearSize = RearCam.bestSize(this, id);
        android.graphics.SurfaceTexture st = tex.getSurfaceTexture();
        st.setDefaultBufferSize(rearSize.getWidth(), rearSize.getHeight());
        final android.view.Surface surface = new android.view.Surface(st);
        rearFrames = 0;
        rear = new RearCam(this, new RearCam.Listener() {
            @Override
            public void opened(String camId, android.util.Size size) {
                Store.log(Cam360Activity.this, "retrocamera aperta (" + camId + ", " + size + ")");
            }

            @Override
            public void frame() {
                if (++rearFrames == GOOD_FRAMES && !rearLogged) {
                    rearLogged = true;
                    Store.log(Cam360Activity.this, "retrocamera: immagini ok");
                    ui.post(() -> {
                        ov.message = null;
                        ov.invalidate();
                    });
                }
            }

            @Override
            public void error(String why) {
                Store.put(Cam360Activity.this, "360.posteriore", "errore: " + why);
                ui.post(() -> {
                    ov.message = L.f(R.string.st_error, why);
                    ov.invalidate();
                });
            }
        });
        java.util.List<android.view.Surface> out = new java.util.ArrayList<>();
        out.add(surface);
        rear.open(out);
        ui.post(() -> layoutCards());
        // nessuna immagine entro 4 s: si dice (in retromarcia qui c'è sempre l'originale)
        ui.postDelayed(() -> {
            if (rear != null && rearFrames == 0 && ov.message != null && ov.message.equals(L.s(R.string.st_loading))) {
                ov.message = L.f(R.string.st_error, L.s(R.string.st_no_image));
                ov.invalidate();
                Store.put(this, "360.posteriore", "nessuna immagine in 4 s");
            }
        }, FIRST_FRAME_MS);
    }

    private void stopRear() {
        RearCam r = rear;
        rear = null;
        if (r != null) r.close();
    }

    /**
     * Tutto schermo vero: barra di stato e barra di navigazione nascoste (modalità immersiva). La barra laterale di
     * SAIC a volte ricompare da sola: si rinasconde dopo un attimo, senza rincorrerla di continuo.
     */
    private void fullScreen() {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        lastImmersive = System.currentTimeMillis();
    }

    private final Runnable reFullScreen = this::fullScreen;

    private void watchBars() {
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(vis -> {
            if ((vis & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0 || (vis & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                ui.removeCallbacks(reFullScreen);
                long wait = System.currentTimeMillis() - lastImmersive < 1000 ? 2500 : 1200;
                ui.postDelayed(reFullScreen, wait);
            }
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) fullScreen();
    }

    @Override
    public void onView(int v) {
        if (v == VIEW_WHEELS && view != VIEW_WHEELS) wheelFrames = 0;   // 0.0.3: nuova verifica dei riquadri
        view = v;
        ov.view = v;
        ov.invalidate();
    }

    @Override
    public void onClose() {
        finish();
    }

    @Override
    public void onSettings() {
        showSettings();
    }

    @Override
    public void onSentinel() {
        SettingsPanel.openAt(SettingsPanel.SEC_SENTINEL);
        showSettings();
    }

    @Override
    public void onLines() {
        // come le 4 scelte dell'originale: fisse + dinamiche → nessuna → fisse → dinamiche → …
        int m = Store.linesMode(this);
        int next = m == Store.LINES_BOTH ? Store.LINES_NONE : m == Store.LINES_NONE ? Store.LINES_STATIC
                : m == Store.LINES_STATIC ? Store.LINES_DYNAMIC : Store.LINES_BOTH;
        applyLines(next);
    }

    private void applyLines(int m) {
        Store.setLinesMode(this, m);
        staticLines = Store.staticLines(this);
        dynamicLines = Store.dynamicLines(this);
        ov.linesOn = staticLines || dynamicLines;
        ov.linesLabel = linesName(m);
        ov.invalidate();
    }

    private String linesName(int m) {
        int[] ids = {R.string.l_none, R.string.l_static, R.string.l_dynamic, R.string.l_both};
        return L.s(ids[Math.max(0, Math.min(3, m))]);
    }

    // =====================================================================================================
    // impostazioni

    private void showSettings() {
        if (settings != null) root.removeView(settings);
        settings = new SettingsPanel(this, t, this);
        root.addView(settings, new FrameLayout.LayoutParams(-1, -1));
    }

    private void hideSettings() {
        if (settings != null) root.removeView(settings);
        settings = null;
    }

    // ---- SettingsPanel.Host

    @Override
    public void closeSettings() {
        hideSettings();
    }

    @Override
    public void linesChanged(int mode) {
        applyLines(mode);
    }

    @Override
    public void sensorsChanged(boolean on) {
        Store.setSensors(this, on);
        ov.sensorsOn = on;
        ov.invalidate();
    }

    @Override
    public void correctedChanged(boolean on) {
        corrected = on;
        Store.setCorrected(this, on);
    }

    @Override
    public void sideChanged() {
        layoutCards();
        showSettings();   // il menu passa dal lato del guidatore, come nel launcher
    }

    @Override
    public void colorChanged() {
        loadCarImage();
    }

    @Override
    public void languageChanged() {
        ov.linesLabel = linesName(Store.linesMode(this));
        ov.invalidate();
        showSettings();
    }

    @Override
    public void retryEngine() {
        Store.unblockEngine(this);
        Original.applyTakeover(this);
        Store.log(this, "riprova MG4 Vista dalle impostazioni");
        recreate();
    }

    @Override
    public void openOriginal() {
        ReverseService.originalAllowed = true;
        finish();
        Original.open(this, 0, "dalle impostazioni");
    }

    @Override
    public void runTest() {
        Store.log(this, "test automatico chiesto dalle impostazioni");
        ReverseService.requestTest(this);
        finish();
    }

    @Override
    public void guidesChanged(int g) {
        guides = g;
        Store.setGuides(this, g);
        ov.guides = g;
        ov.invalidate();
    }

    @Override
    public void tiresChanged(boolean on) {
        Store.setShowTires(this, on);
        ov.tiresOn = on;
        ov.invalidate();
    }

    @Override
    public void camBarsChanged(boolean on) {
        Store.setCamBars(this, on);
        ov.camBars = on;
        ov.invalidate();
    }

    @Override
    public void wheelZoomChanged(int z) {
        wheelZoom = z;
        Store.setWheelZoom(this, z);
        ov.wheelZoom = z;
        ov.invalidate();
    }

    @Override
    public void steerInvertChanged(boolean on) {
        Store.setSteerInvert(this, on);
        ov.steerInvert = on;
        ov.invalidate();
    }

    @Override
    public void themeChanged() {
        recreate();
    }

    /**
     * 0.0.1: Disinstalla (dopo la conferma). Prima l'originale torna com'era (presa lasciata e componenti a DEFAULT),
     * si fermano servizio, anteprima e sentinella, poi si apre la richiesta di disinstallazione di Android.
     */
    @Override
    public void uninstall() {
        Original.repair(this, "pulsante Disinstalla", true);
        Anteprima.closeAll(this, "disinstallazione");
        if (Sentinella.active()) Sentinella.stop(this, Sentinella.END_USER);
        try {
            stopService(new Intent(this, ReverseService.class));
        } catch (Throwable ignored) {
        }
        Original.release(this, "pulsante Disinstalla (servizio fermato)", true);
        Original.logStatus(this);
        try {
            startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) {
            Store.log(this, "richiesta di disinstallazione non aperta: " + e);
        }
        finish();
    }

    @Override
    public void startSentinel() {
        int err = Sentinella.start(this);
        if (err != 0) {
            ov.message = L.f(R.string.sn_not_started, L.s(err));
            ov.invalidate();
            hideSettings();
            return;
        }
        hideSettings();
        finish();   // le telecamere si liberano subito; la sentinella le apre dopo il conto alla rovescia
    }

    @Override
    public void importedOriginal() {
        staticLines = Store.staticLines(this);
        dynamicLines = Store.dynamicLines(this);
        ov.linesOn = staticLines || dynamicLines;
        ov.linesLabel = linesName(Store.linesMode(this));
        ov.invalidate();
    }

    // =====================================================================================================
    // dati dell'auto

    private void startCar() {
        car = new CarData(this);
        carThread = new HandlerThread("mg4-vista-auto");
        carThread.start();
        carH = new Handler(carThread.getLooper());
        carH.post(() -> car.connect());
        carH.postDelayed(this::carTick, 300);
    }

    private boolean configDone, steerLogged;
    private int slowTick, lastShelter = CarData.NONE;

    private void carTick() {
        if (closing) return;
        try {
            readCar();
        } catch (Throwable e) {
            Store.log(this, "lettura auto: " + e);
        }
        carH.postDelayed(this::carTick, 100);
    }

    private void readCar() {
        if (!car.ready()) return;
        if (!configDone) {
            configDone = true;
            CarLook.readConfig(this, car);
            // il colore automatico ora si conosce: si ricarica l'immagine
            if (CarLook.AUTO.equals(Store.carColor(this)) && CarLook.knownColor() != null) ui.post(this::loadCarImage);
        }
        float a = car.getFloat(CarData.WHEEL_ANGLE);
        if (!Float.isNaN(a)) {
            angle = Math.max(-516.95f, Math.min(516.95f, a));
            ov.angle = angle;
            if (!steerLogged && Math.abs(a) > 90) {
                steerLogged = true;   // per capire dal log il verso dello sterzo (traiettoria)
                Store.log(this, "sterzo " + a + "°, freccia " + car.getInt(CarData.TURN_LAMP) + ", marcia " + car.getInt(CarData.GEAR));
            }
        }
        int gear = car.getInt(CarData.GEAR);
        float speed = car.getFloat(CarData.SPEED);
        if (gear != lastGear && lastGear != CarData.NONE) {
            if (gear == CarData.GEAR_REVERSE && view != VIEW_TOP && view != VIEW_WHEELS) view = VIEW_BACK;
            else if (lastGear == CarData.GEAR_REVERSE && auto && gear == 4 && view == VIEW_BACK) view = VIEW_FRONT;
            ov.view = view;
        }
        lastGear = gear;
        // oltre i 15 km/h per 2 secondi si chiude (come l'originale)
        if (!Float.isNaN(speed) && Math.abs(speed) > 15f) {
            if (fastSince == 0) fastSince = System.currentTimeMillis();
            else if (System.currentTimeMillis() - fastSince > 2000) {
                Store.log(this, "velocità " + speed + ": chiudo");
                ui.post(this::finish);
            }
        } else fastSince = 0;
        ov.tooFast = fastSince != 0;
        ov.gear = gear;
        ov.speed = speed;
        int lamp = car.getInt(CarData.TURN_LAMP);
        ov.turn = lamp == CarData.NONE ? 0 : lamp;
        if (ov.sensorsOn) {
            int[] f = new int[4], r = new int[4];
            for (int i = 0; i < 4; i++) {
                f[i] = car.getInt(CarData.PDC_FRONT[i]);
                r[i] = car.getInt(CarData.PDC_REAR[i]);
            }
            ov.front = f;
            ov.rear = r;
            ov.frontDist = car.getInt(CarData.PDC_FRONT_DIST);
            ov.rearDist = car.getInt(CarData.PDC_REAR_DIST);
            ov.status = car.getInt(CarData.PDC_STATUS);
            ov.rctaL = car.getInt(CarData.RCTA_LEFT);
            ov.rctaR = car.getInt(CarData.RCTA_RIGHT);
        }
        // gomme (in "Dall'alto") e telecamera coperta: una volta al secondo
        if (++slowTick % 10 == 0) {
            int[] ids = {CarData.TIRE_FL, CarData.TIRE_FR, CarData.TIRE_RL, CarData.TIRE_RR};
            float[] bar = new float[4];
            for (int i = 0; i < 4; i++) bar[i] = CarData.toBar(car.getInt(ids[i]));
            ov.tires = bar;
            int sh = car.getInt(CarData.CAMERA_SHELTER);
            if (sh != lastShelter) {
                Store.log(this, "telecamera coperta (grezzo): " + sh);
                lastShelter = sh;
            }
            ov.covered = sh != CarData.NONE && sh > 0;
        }
        ov.postInvalidate();
    }

    // =====================================================================================================
    // motore (thread OpenGL)

    private final class Renderer implements GLSurfaceView.Renderer {
        @Override
        public void onSurfaceCreated(GL10 g, EGLConfig cfg) {
            GLES20.glClearColor(bgR, bgG, bgB, 1f);
            tiles.reset();
            wheelFrames = 0;
            if (wheelFallback) {
                // superficie nuova: si riprova la copia nei riquadri (se non riesce si torna al ripiego, una riga di log)
                wheelFallback = false;
                ui.post(() -> ov.wheelFallback = false);
            }
        }

        @Override
        public void onSurfaceChanged(GL10 g, int w, int h) {
            GLES20.glViewport(0, 0, w, h);
            surfW = w;
        }

        @Override
        public void onDrawFrame(GL10 g) {
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
            GLES20.glClearDepthf(1f);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            if (closing) return;
            try {
                step(g);
            } catch (Throwable e) {
                fail("errore del motore: " + e);
            }
        }
    }

    private void step(GL10 g) {
        switch (state) {
            case LOAD: {
                if (!visible || closing) return;   // 0.0.7: mai un segno di avvio da una schermata che si sta chiudendo
                startMarked = true;
                Motore.begin(this, Motore.WHO_SCREEN);
                String err = AvmEngine.load(this);
                if (err != null) {
                    fail("librerie: " + err);
                    return;
                }
                engine = new AvmEngine();
                camerasSince = System.currentTimeMillis();
                state = State.CAMERAS;
                return;
            }
            case CAMERAS: {
                if (!visible || closing) return;
                if (!startMarked) {
                    startMarked = true;
                    Motore.begin(this, Motore.WHO_SCREEN);
                }
                // 0.2.4: dopo una pausa il motore si ricrea da capo (riavviarlo sullo stesso oggetto andava in crash)
                if (engine == null) engine = new AvmEngine();
                if (!engine.openCameras(this)) {
                    if (System.currentTimeMillis() - camerasSince > CAMERA_RETRY_MS) busy(engine.lastError);
                    else sleep(150);
                    return;
                }
                byte[] calib = AvmEngine.calibration(this);
                if (calib == null) {
                    fail("calibrazione delle telecamere non trovata");
                    return;
                }
                if (!engine.start(this, calib)) {
                    fail(engine.lastError);
                    return;
                }
                float[] box = engine.carBox();
                ov.carBox = box;
                Store.log(this, "motore avviato (" + AvmEngine.loadInfo() + "), riquadro auto "
                        + (box == null ? "-" : box[0] + "," + box[1] + "," + box[2] + "," + box[3]));
                runSince = System.currentTimeMillis();
                goodFrames = 0;
                state = State.RUN;
                if (!announced) {
                    announced = true;
                    Original.announce(this, true);
                }
                return;
            }
            case RUN:
                render(g);
                return;
            default:
        }
    }

    private void render(GL10 g) {
        int r = engine.feed();
        if (r == 0) {
            goodFrames++;
            if (goodFrames == GOOD_FRAMES) {
                startMarked = false;
                Motore.ok(this, Motore.WHO_SCREEN);
                Store.setEngineOk(this, new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date())
                        + (engine.version.isEmpty() ? "" : " · " + engine.version));
                Store.log(this, "motore: immagini ok");
                ui.post(() -> {
                    ov.message = null;
                    ov.invalidate();
                });
            }
        } else if (goodFrames < GOOD_FRAMES && System.currentTimeMillis() - runSince > FIRST_FRAME_MS) {
            fail("nessuna immagine dalle telecamere (" + r + ")");
            return;
        }
        if (camW <= 0) return;
        float a = angle;
        int v = view;
        // 0.0.3: "Dall'alto" = vista dall'alto al centro + telecamera di marcia (posteriore in R, anteriore altrimenti)
        if (v == VIEW_TOP) v = ov.gear == CarData.GEAR_REVERSE ? VIEW_BACK : VIEW_FRONT;
        if (v == VIEW_WHEELS) {
            drawWheels(g, a);   // prima i riquadri: se il motore toglie il ritaglio, il resto lo copre la scheda
            draw2d(g, birdX, birdY, birdW, birdH, a, false);
        } else {
            // come l'originale: prima la vista dall'alto, poi la telecamera
            draw2d(g, birdX, birdY, birdW, birdH, a, v == VIEW_BACK && guides != Store.GUIDES_PATH);
            int mode = v + (corrected ? 4 : 0);
            GLES20.glViewport(camX, camY, camW, camH);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            // 0.0.4: tolte glEnable(GL_LINE_SMOOTH) e glHint(GL_LINE_SMOOTH_HINT): in OpenGL ES 2 non esistono, non
            // facevano niente e lasciavano l'errore 1280 (GL_INVALID_ENUM) in coda a ogni fotogramma
            GLES20.glLineWidth(4f);
            engine.draw(mode);
            if (v == VIEW_BACK) {
                if (!corrected) {
                    engine.angle(-a);
                    if (staticLines) engine.draw(8);
                    if (dynamicLines) engine.draw(9);
                } else {
                    engine.angle(a);
                    if (staticLines) engine.draw(16);
                    if (dynamicLines && (Math.abs(a) > 0.5f || !staticLines)) engine.draw(17);
                }
            }
        }
        if (!probed && goodFrames >= 60) {
            probed = true;
            Store.log(this, "controllo immagine (luminosità media 0-255): vista dall'alto " + brightness(birdX, birdY, birdW, birdH)
                    + ", telecamera " + brightness(camX, Math.max(0, camY), camW, Math.min(camH, surfH))
                    + ", vista " + v);
            // 0.0.3: colore medio di ogni telecamera nella vista dall'alto (per il confronto con la 360 originale: una
            // dominante su tutte = formato colore; su una sola = luce o telecamera). Solo numeri, nessuna immagine.
            if (v != VIEW_WHEELS) Store.log(this, "colore medio R/G/B nella vista dall'alto: "
                    + "davanti " + rgb(birdX + birdW * 3 / 10, birdY + birdH * 88 / 100, birdW * 4 / 10, 6)
                    + ", dietro " + rgb(birdX + birdW * 3 / 10, birdY + birdH * 6 / 100, birdW * 4 / 10, 6)
                    + ", sinistra " + rgb(birdX + birdW * 3 / 100, birdY + birdH * 4 / 10, birdW / 10, 6)
                    + ", destra " + rgb(birdX + birdW * 87 / 100, birdY + birdH * 4 / 10, birdW / 10, 6));
        }
    }

    /** Luminosità media di una riga di pixel al centro di un'area (per capire dai log se il motore disegna davvero). */
    private static int brightness(int x, int y, int w, int h) {
        try {
            java.nio.ByteBuffer b = java.nio.ByteBuffer.allocateDirect(w * 4);
            GLES20.glReadPixels(x, y + h / 2, w, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b);
            long sum = 0;
            for (int i = 0; i < w; i++) sum += (b.get(i * 4) & 0xFF) + (b.get(i * 4 + 1) & 0xFF) + (b.get(i * 4 + 2) & 0xFF);
            return (int) (sum / Math.max(1, w * 3));
        } catch (Throwable e) {
            return -1;
        }
    }

    /** Colore medio "r/g/b" di una striscia di pixel (coordinate OpenGL), "-" se non leggibile. */
    private static String rgb(int x, int y, int w, int h) {
        try {
            if (w <= 0 || h <= 0 || x < 0 || y < 0) return "-";
            java.nio.ByteBuffer b = java.nio.ByteBuffer.allocateDirect(w * h * 4);
            GLES20.glReadPixels(x, y, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b);
            long r = 0, g = 0, bl = 0;
            int n = w * h;
            for (int i = 0; i < n; i++) {
                r += b.get(i * 4) & 0xFF;
                g += b.get(i * 4 + 1) & 0xFF;
                bl += b.get(i * 4 + 2) & 0xFF;
            }
            return (r / n) + "/" + (g / n) + "/" + (bl / n);
        } catch (Throwable e) {
            return "-";
        }
    }

    private final TileBlit tiles = new TileBlit();
    private boolean tilesLogged;
    /** 0.0.3: la copia nei riquadri non riesce su questa superficie: si mostrano le telecamere laterali intere. */
    private volatile boolean wheelFallback;
    private volatile int wheelFrames;
    /** Soglia della verifica dei riquadri (luminosità media 0-255 della riga centrale): nero pieno = 0. */
    static final int WHEEL_MIN_LUMA = 4;

    /**
     * Vista "Ruote" (0.3.1): per ogni riquadro il motore disegna la vista dall'alto ingrandita a schermo pieno, senza
     * ritagli (lo scissor della 0.3.0 cancellava il passaggio interno del motore: riquadri neri), e se ne copia il
     * pezzo della ruota in una texture. Dopo si pulisce lo schermo e le texture tornano nei riquadri.
     * 0.0.3: se la copia non riesce davvero (errore della copia stessa, non quelli vecchi in coda) niente riquadri neri:
     * telecamera laterale intera nella metà sinistra e in quella destra, con una scritta piccola (la disegna l'Overlay).
     */
    private void drawWheels(GL10 g, float a) {
        float[] wt = wheelTiles;
        if (wheelFallback) {
            drawWheelFallback(wt);
            return;
        }
        android.graphics.RectF car = new android.graphics.RectF(), area = new android.graphics.RectF();
        Geometry.carPx(ov.carBox, car);
        int[][] box = new int[4][];
        boolean failed = false;
        for (int i = 0; i < 4; i++) {
            float l = wt[i * 4], t = wt[i * 4 + 1], r = wt[i * 4 + 2], b = wt[i * 4 + 3];
            if (r - l < 4 || b - t < 4) continue;
            Geometry.wheelArea(car, i, (r - l) / (b - t), wheelZoom, area);
            float s = (r - l) / area.width();
            float vl = l - area.left * s, vt = t - area.top * s;
            int vw = Math.round(AvmEngine.TOP_W * s), vh = Math.round(AvmEngine.TOP_H * s);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            draw2d(g, Math.round(vl), Math.round(surfH - vt - vh), vw, vh, a, false);
            int[] bx = {Math.round(l), Math.round(surfH - b), Math.round(r - l), Math.round(b - t)};
            if (tiles.copy(i, bx[0], bx[1], bx[2], bx[3])) box[i] = bx;
            else failed = true;
        }
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (failed) {
            // una riga di log sola, poi telecamere laterali intere finché la superficie non viene ricreata
            wheelFallback = true;
            Store.log(this, "vista ruote: " + tiles.error + " → telecamere laterali intere");
            Store.put(this, "verifica.vistaRuote", "✗ copia nei riquadri non riuscita (" + tiles.error + "): telecamere laterali intere");
            tilesLogged = true;
            ui.post(() -> {
                ov.wheelFallback = true;
                ov.invalidate();
            });
            drawWheelFallback(wt);
            return;
        }
        int sw = surfW > 0 ? surfW : Math.round(ov.getWidth());
        for (int i = 0; i < 4; i++) if (box[i] != null) tiles.draw(i, box[i][0], box[i][1], box[i][2], box[i][3], sw, surfH);
        if (!tilesLogged) {
            tilesLogged = true;
            Store.log(this, "vista ruote: copia nei riquadri ok"
                    + (tiles.staleError != 0 ? " (errore GL " + tiles.staleError + " lasciato da altre chiamate, tolto dalla coda)" : ""));
        }
        // verifica: dopo un po' di fotogrammi, i quattro riquadri devono avere immagine davvero
        if (++wheelFrames == 30) {
            StringBuilder lum = new StringBuilder();
            int dark = 0;
            for (int i = 0; i < 4; i++) {
                int v = box[i] == null ? -1 : brightness(box[i][0], box[i][1], box[i][2], box[i][3]);
                if (v < WHEEL_MIN_LUMA) dark++;
                lum.append(i == 0 ? "" : ", ").append(v);
            }
            Store.put(this, "verifica.vistaRuote", dark == 0 ? "✓ immagine nei 4 riquadri (luminosità " + lum + ")"
                    : "✗ " + dark + " riquadri scuri (luminosità " + lum + ", soglia " + WHEEL_MIN_LUMA + ")");
        }
    }

    /** Ripiego della vista ruote: telecamera sinistra nei due riquadri di sinistra, destra in quelli di destra (proporzioni giuste). */
    private void drawWheelFallback(float[] wt) {
        int[][] halves = {{Geometry.FL, Geometry.RL, Cam360Activity.VIEW_LEFT}, {Geometry.FR, Geometry.RR, Cam360Activity.VIEW_RIGHT}};
        for (int[] h : halves) {
            float l = Math.min(wt[h[0] * 4], wt[h[1] * 4]), t = Math.min(wt[h[0] * 4 + 1], wt[h[1] * 4 + 1]);
            float r = Math.max(wt[h[0] * 4 + 2], wt[h[1] * 4 + 2]), b = Math.max(wt[h[0] * 4 + 3], wt[h[1] * 4 + 3]);
            if (r - l < 4 || b - t < 4) continue;
            float k = Math.min((r - l) / AvmEngine.VIEW_W, (b - t) / AvmEngine.VIEW_H);
            int w = Math.round(AvmEngine.VIEW_W * k), hh = Math.round(AvmEngine.VIEW_H * k);
            int x = Math.round((l + r - w) / 2f), yTop = Math.round((t + b - hh) / 2f);
            GLES20.glViewport(x, surfH - yTop - hh, w, hh);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            engine.draw(h[2] + (corrected ? 4 : 0));
        }
    }

    private void draw2d(GL10 g, int x, int y, int w, int h, float a, boolean lines) {
        GLES20.glViewport(x, y, w, h);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glLineWidth(3f);   // 0.0.4: niente più GL_LINE_SMOOTH (non esiste in ES 2, lasciava l'errore 1280)
        engine.draw(512);
        if (lines) {
            engine.angle(-a);
            if (staticLines) engine.draw(256);
            if (dynamicLines && (Math.abs(a) > 0.5f || !staticLines)) engine.draw(257);
        }
    }

    /**
     * Telecamere occupate (per esempio dalla 360 originale o dalla telecamera rapida di sistema): non è un guasto, quindi
     * MG4 Vista non si blocca; se era stata aperta dall'auto si apre l'originale per questa volta.
     */
    private void busy(String why) {
        if (state == State.FAILED) return;
        state = State.FAILED;
        startMarked = false;
        Motore.end(this, Motore.WHO_SCREEN);
        if (engine != null) engine.stop();
        engine = null;
        Store.log(this, "telecamere occupate, nessun blocco: " + why);
        final boolean wasAuto = auto;
        ui.post(() -> {
            if (wasAuto) {
                ReverseService.originalAllowed = true;
                finish();
                Original.open(this, originalMode(), "telecamere occupate");
            } else {
                ov.message = L.f(R.string.st_error, why);
                ov.invalidate();
            }
        });
    }

    /** Motore non partito: si blocca MG4 Vista e, se aperta dall'auto (retromarcia, freccia, tasto 360), si apre l'originale. */
    private void fail(String why) {
        if (state == State.FAILED) return;
        state = State.FAILED;
        startMarked = false;
        Motore.end(this, Motore.WHO_SCREEN);
        if (engine != null) engine.stop();
        Store.blockEngine(this, why);
        Original.applyTakeover(this);
        LogSend.send(this, "errore-motore", null);
        final boolean wasAuto = auto;
        ui.post(() -> {
            if (wasAuto) {
                ReverseService.originalAllowed = true;
                finish();
                Original.open(this, originalMode(), why);
            } else {
                ov.message = L.f(R.string.st_error, why) + "  " + L.s(R.string.st_blocked);
                ov.invalidate();
                SettingsPanel.openAt(SettingsPanel.SEC_SYSTEM);
                showSettings();
            }
        });
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    // =====================================================================================================
    // ciclo di vita: le telecamere si liberano appena la schermata non è più visibile

    /** Sessione aperta dall'auto: la guardia la legge se il processo muore (per aprire l'originale al suo posto). */
    private final Runnable sessionTick = new Runnable() {
        @Override
        public void run() {
            if (!visible || closing) return;
            if (auto && !rearOnly && !Updater.installingNow()) Guardia.markSession(Cam360Activity.this, Math.max(1, originalMode()));
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        resumedAt = System.currentTimeMillis();
        current = new java.lang.ref.WeakReference<>(this);
        fullScreen();
        if (AutoTest.running) AutoTest.abort = true;
        Anteprima.closeAll(this, "schermata davanti");
        if (gl != null) gl.onResume();
        if (rearOnly && tex != null && tex.isAvailable()) startRear();
        ui.removeCallbacks(sessionTick);
        ui.post(sessionTick);
    }

    @Override
    protected void onPause() {
        visible = false;
        ui.removeCallbacks(sessionTick);
        Guardia.markSession(this, 0);
        stopRear();
        // 0.0.7: il segno si toglie sempre all'uscita (anche se l'avvio non è finito: non è un crash)
        startMarked = false;
        Motore.end(this, Motore.WHO_SCREEN);
        // come l'originale: con la chiamata di emergenza in primo piano non si tocca niente
        keptForECall = Original.eCallOnTop(this);
        if (keptForECall) {
            Store.log(this, "pausa durante la chiamata di emergenza: telecamere lasciate aperte");
            super.onPause();
            return;
        }
        releaseCameras();
        super.onPause();
        if (!isChangingConfigurations()) finish();
    }

    /**
     * Rilascio nello stesso ordine dell'originale (releaseGLView): telecamere chiuse sul thread OpenGL con attesa,
     * poi superficie fermata, poi motore spento sul thread principale e oggetto buttato (il prossimo avvio lo ricrea).
     */
    private void releaseCameras() {
        stopRear();
        if (gl == null) return;
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        gl.queueEvent(() -> {
            try {
                AvmEngine e = engine;
                if (e != null) e.stopCameras();
            } finally {
                done.countDown();
            }
        });
        gl.requestRender();
        try {
            if (!done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS))
                Store.log(this, "rilascio: il thread OpenGL non ha risposto in tempo");
        } catch (InterruptedException ignored) {
        }
        gl.onPause();
        // da qui il thread OpenGL è fermo: se non aveva fatto in tempo, le telecamere si chiudono qui (non succede due volte)
        AvmEngine e = engine;
        engine = null;
        if (e != null) e.stop();
        probed = false;
        if (state == State.RUN || state == State.CAMERAS) state = State.CAMERAS;
        camerasSince = System.currentTimeMillis();
        goodFrames = 0;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (keptForECall) return;   // come l'originale: resta sotto la chiamata e riprende dopo
        if (!rearOnly) Original.screen360(this, false);
        if (!isChangingConfigurations()) finish();
    }

    @Override
    protected void onDestroy() {
        closing = true;
        try {
            unregisterReceiver(closeReceiver);
        } catch (Throwable ignored) {
        }
        if (carH != null) carH.removeCallbacksAndMessages(null);
        if (carThread != null) carThread.quitSafely();
        if (car != null) car.disconnect();
        // chiusa senza passare dal rilascio (per esempio sotto la chiamata di emergenza): le telecamere non restano prese
        AvmEngine e = engine;
        engine = null;
        if (e != null) {
            e.stop();
            Store.log(this, "telecamere chiuse alla distruzione della schermata");
        }
        stopRear();
        Guardia.markSession(this, 0);
        if (keptForECall) Original.screen360(this, false);
        if (announced) Original.announce(this, false);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (settings != null) hideSettings();
        else finish();
    }
}
