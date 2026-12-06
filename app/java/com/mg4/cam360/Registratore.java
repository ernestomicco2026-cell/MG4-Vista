package com.mg4.cam360;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Registrazione delle telecamere per la sentinella (0.0.1) e la dashcam (0.0.2).
 * <p>
 * Un solo percorso OpenGL per le due dotazioni, dritto sulla superficie del codificatore H.264 (1280×720, 8 fotogrammi
 * al secondo, niente audio):
 * <ul>
 *   <li>360°: il motore originale disegna le quattro telecamere in un mosaico 2×2 (anteriore, posteriore, sinistra,
 *       destra);</li>
 *   <li>sola retrocamera: Camera2 scrive su una texture esterna che si disegna a tutto quadro.</li>
 * </ul>
 * 0.0.2: sopra ogni fotogramma c'è una fascia con data e ora (e "MG4 Vista"), scritta nell'immagine. Le immagini
 * codificate degli ultimi ~35 s restano in memoria (anello): un evento scrive una clip con i 30 s prima e i 30 s dopo
 * l'ultimo evento nella cartella data. Con la registrazione continua (dashcam con la chiavetta USB) si scrivono anche
 * spezzoni da un minuto, sempre a partire da un fotogramma chiave; i più vecchi li cancella l'archivio.
 * Movimento (solo sentinella): luminosità media su una griglia 32×18 ogni mezzo secondo, due confronti di fila con
 * almeno il 5% dei riquadri cambiati.
 */
final class Registratore {
    interface Listener {
        void motion();

        void error(String why);

        void clip(File f, String type);
    }

    static final int W = 1280, H = 720, FPS = 8, BITRATE = 2_000_000;
    static final long PRE_US = 30_000_000L, POST_MS = 30_000L, SEGMENT_US = 60_000_000L;

    private final Context ctx;
    private final Listener listener;
    private final boolean rearOnly, motionOn;
    /** Cartella degli spezzoni continui (dashcam), null = solo eventi. */
    private volatile File loopDir;
    private final HandlerThread codecThread = new HandlerThread("mg4-vista-codifica");
    private Handler codecH;
    private MediaCodec codec;
    private Surface input;
    private volatile MediaFormat format;
    private final ArrayDeque<Sample> ring = new ArrayDeque<>();
    // clip di un evento
    private MediaMuxer muxer;
    private int track = -1;
    private File clipFile;
    private String clipType = "";
    private volatile long writeUntil;
    private long lastWrittenUs = -1;
    // spezzoni continui
    private MediaMuxer segMuxer;
    private int segTrack = -1;
    private long segStartUs = -1, segLastUs = -1;
    private File segFile;
    private volatile boolean stopped;
    // disegno
    private HandlerThread drawThread;
    private Handler drawH;
    private AvmEngine engine;
    private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
    private EGLContext egl = EGL14.EGL_NO_CONTEXT;
    private EGLSurface win = EGL14.EGL_NO_SURFACE;
    private ByteBuffer pixels;
    private int progTex = 0, progOes = 0, texOes = 0, texStamp = 0;
    private SurfaceTexture camTex;
    private Surface camSurface;
    private volatile boolean camFrame;
    private RearCam rear;
    private Bitmap stamp;
    private long stampSecond = -1;
    private final float[] stMatrix = new float[16];
    // movimento
    private float[] prevGrid;
    private int motionHits;
    private long motionReadyAt, lastMotionCheck;
    volatile long frames;
    volatile int clips, segments;

    private static final class Sample {
        final byte[] data;
        final long us;
        final boolean key;

        Sample(byte[] d, long us, boolean key) {
            data = d;
            this.us = us;
            this.key = key;
        }
    }

    Registratore(Context c, boolean rearOnly, boolean motion, File loopDir, Listener l) {
        ctx = c.getApplicationContext();
        this.rearOnly = rearOnly;
        this.motionOn = motion;
        this.loopDir = loopDir;
        listener = l;
    }

    /** C'è un codificatore H.264 nell'auto? (requisito di sentinella e dashcam) */
    static String encoderName() {
        try {
            for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!i.isEncoder()) continue;
                for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(MediaFormat.MIMETYPE_VIDEO_AVC)) return i.getName();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    void start() {
        motionReadyAt = System.currentTimeMillis() + 10_000;
        try {
            codecThread.start();
            codecH = new Handler(codecThread.getLooper());
            MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec.setCallback(new MediaCodec.Callback() {
                @Override
                public void onInputBufferAvailable(MediaCodec mc, int i) {
                }

                @Override
                public void onOutputBufferAvailable(MediaCodec mc, int i, MediaCodec.BufferInfo info) {
                    output(mc, i, info);
                }

                @Override
                public void onError(MediaCodec mc, MediaCodec.CodecException e) {
                    listener.error("codificatore: " + e.getDiagnosticInfo());
                }

                @Override
                public void onOutputFormatChanged(MediaCodec mc, MediaFormat mf) {
                    format = mf;
                }
            }, codecH);
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            input = codec.createInputSurface();
            codec.start();
        } catch (Throwable e) {
            listener.error("codificatore non avviato: " + e.getClass().getSimpleName());
            return;
        }
        drawThread = new HandlerThread("mg4-vista-registrazione");
        drawThread.start();
        drawH = new Handler(drawThread.getLooper());
        drawH.post(this::openGl);
    }

    /** Cambia la cartella degli spezzoni continui (chiavetta tolta o inserita); null = solo eventi. */
    void setLoopDir(File dir) {
        if (codecH == null) return;
        codecH.post(() -> {
            if (dir == null && segMuxer != null) closeSegment();
            loopDir = dir;
        });
    }

    // ---------------------------------------------------------------- OpenGL

    private void openGl() {
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            EGL14.eglInitialize(dpy, v, 0, v, 1);
            int[] attrs = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0) || n[0] == 0) throw new IllegalStateException("EGL");
            egl = EGL14.eglCreateContext(dpy, cfg[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            win = EGL14.eglCreateWindowSurface(dpy, cfg[0], input, new int[]{EGL14.EGL_NONE}, 0);
            EGL14.eglMakeCurrent(dpy, win, win, egl);
            progTex = program(VS, FS_TEX);
            progOes = rearOnly ? program(VS, FS_OES) : 0;
            int[] t = new int[2];
            GLES20.glGenTextures(2, t, 0);
            texStamp = t[0];
            texOes = t[1];
            pixels = ByteBuffer.allocateDirect(W * H * 4).order(ByteOrder.nativeOrder());
            stamp = Bitmap.createBitmap(W, 44, Bitmap.Config.ARGB_8888);
            if (rearOnly) openRear();
            else open360();
            drawH.post(this::draw);
        } catch (Throwable e) {
            listener.error("telecamere: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
        }
    }

    private void open360() throws Exception {
        String err = AvmEngine.load(ctx);
        if (err != null) throw new IllegalStateException("librerie: " + err);
        engine = new AvmEngine();
        long t0 = System.currentTimeMillis();
        while (!stopped && !engine.openCameras(ctx)) {
            if (System.currentTimeMillis() - t0 > 4000) throw new IllegalStateException("telecamere occupate");
            Thread.sleep(150);
        }
        byte[] calib = AvmEngine.calibration(ctx);
        if (calib == null || !engine.start(ctx, calib)) throw new IllegalStateException(calib == null ? "calibrazione" : engine.lastError);
    }

    private void openRear() {
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texOes);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        camTex = new SurfaceTexture(texOes);
        String id = RearCam.pick(ctx, null);
        Size s = id != null ? RearCam.bestSize(ctx, id) : new Size(1280, 720);
        camTex.setDefaultBufferSize(s.getWidth(), s.getHeight());
        camTex.setOnFrameAvailableListener(st -> camFrame = true, drawH);
        camSurface = new Surface(camTex);
        rear = new RearCam(ctx, new RearCam.Listener() {
            @Override
            public void opened(String cid, Size size) {
                Store.log(ctx, "registrazione: retrocamera " + cid + " aperta");
            }

            @Override
            public void frame() {
            }

            @Override
            public void error(String why) {
                listener.error("retrocamera: " + why);
            }
        });
        List<Surface> out = new ArrayList<>();
        out.add(camSurface);
        rear.open(out);
    }

    private void draw() {
        if (stopped) return;
        long t = System.currentTimeMillis();
        try {
            boolean fresh;
            GLES20.glViewport(0, 0, W, H);
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            if (rearOnly) {
                fresh = camFrame;
                if (fresh) {
                    camFrame = false;
                    camTex.updateTexImage();
                }
                camTex.getTransformMatrix(stMatrix);
                quad(progOes, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texOes, 0, 0, W, H, stMatrix);
            } else {
                fresh = engine.feed() == 0;
                int[] modes = {4, 5, 6, 7};   // immagini raddrizzate: anteriore, posteriore, sinistra, destra
                for (int i = 0; i < 4; i++) {
                    GLES20.glViewport((i % 2) * W / 2, (1 - i / 2) * H / 2, W / 2, H / 2);
                    engine.draw(modes[i]);
                }
                GLES20.glViewport(0, 0, W, H);
            }
            drawStamp(t);
            if (fresh) {
                frames++;
                if (motionOn && t - lastMotionCheck >= 500) {
                    lastMotionCheck = t;
                    pixels.rewind();
                    GLES20.glReadPixels(0, 0, W, H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
                    checkMotion(gridRgba(pixels, W, H));
                }
            }
            EGLExt.eglPresentationTimeANDROID(dpy, win, System.nanoTime());
            EGL14.eglSwapBuffers(dpy, win);
        } catch (Throwable e) {
            listener.error("disegno: " + e.getClass().getSimpleName());
            return;
        }
        drawH.postDelayed(this::draw, Math.max(10, 1000 / FPS - (System.currentTimeMillis() - t)));
    }

    /** Fascia con data e ora in basso a sinistra (la bitmap si ridisegna una volta al secondo). */
    private void drawStamp(long now) {
        long sec = now / 1000;
        if (sec != stampSecond) {
            stampSecond = sec;
            stamp.eraseColor(0);
            Canvas cv = new Canvas(stamp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextSize(26);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            String s = new SimpleDateFormat("dd/MM/yyyy  HH:mm:ss", Locale.US).format(new Date(now)) + "   MG4 Vista";
            float tw = p.measureText(s);
            p.setColor(0x99000000);
            cv.drawRoundRect(8, 4, 8 + tw + 28, 40, 10, 10, p);
            p.setColor(0xFFF2F3F5);
            cv.drawText(s, 22, 31, p);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texStamp);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, stamp, 0);
        }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);   // bitmap premoltiplicata
        quad(progTex, GLES20.GL_TEXTURE_2D, texStamp, 10, 10, W, 44, IDENTITY);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ---- quadrilatero con texture (la fascia e la retrocamera); stato pulito dopo il motore

    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    private static final String VS = "attribute vec2 aPos; attribute vec2 aUv; uniform mat4 uTex; varying vec2 vUv;"
            + "void main(){ gl_Position = vec4(aPos, 0.0, 1.0); vUv = (uTex * vec4(aUv, 0.0, 1.0)).xy; }";
    private static final String FS_TEX = "precision mediump float; varying vec2 vUv; uniform sampler2D uS;"
            + "void main(){ gl_FragColor = texture2D(uS, vUv); }";
    private static final String FS_OES = "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float; varying vec2 vUv; uniform samplerExternalOES uS;"
            + "void main(){ gl_FragColor = texture2D(uS, vUv); }";

    /** Disegna la texture nel rettangolo (pixel, origine in basso a sinistra; la bitmap ha la riga 0 in alto). */
    private void quad(int prog, int target, int tex, int x, int y, int w, int h, float[] texMatrix) {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES20.glUseProgram(prog);
        float x0 = 2f * x / W - 1, x1 = 2f * (x + w) / W - 1, y0 = 2f * y / H - 1, y1 = 2f * (y + h) / H - 1;
        boolean bitmap = target == GLES20.GL_TEXTURE_2D;
        float[] v = bitmap
                ? new float[]{x0, y0, 0, 1, x1, y0, 1, 1, x0, y1, 0, 0, x1, y1, 1, 0}
                : new float[]{x0, y0, 0, 0, x1, y0, 1, 0, x0, y1, 0, 1, x1, y1, 1, 1};
        FloatBuffer fb = ByteBuffer.allocateDirect(v.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(v).position(0);
        int aPos = GLES20.glGetAttribLocation(prog, "aPos"), aUv = GLES20.glGetAttribLocation(prog, "aUv");
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, fb);
        fb.position(2);
        GLES20.glEnableVertexAttribArray(aUv);
        GLES20.glVertexAttribPointer(aUv, 2, GLES20.GL_FLOAT, false, 16, fb);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(prog, "uTex"), 1, false, texMatrix, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(target, tex);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "uS"), 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glDisableVertexAttribArray(aUv);
        GLES20.glUseProgram(0);
    }

    private static int program(String vs, String fs) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vs));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fs));
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("programma OpenGL: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    private static int shader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private static float[] gridRgba(ByteBuffer b, int w, int h) {
        float[] g = new float[32 * 18];
        for (int gy = 0; gy < 18; gy++) {
            for (int gx = 0; gx < 32; gx++) {
                long sum = 0;
                int n = 0;
                for (int y = gy * h / 18; y < (gy + 1) * h / 18; y += 6) {
                    if (y < 60) continue;   // la fascia con data e ora cambia ogni secondo: non è movimento
                    for (int x = gx * w / 32; x < (gx + 1) * w / 32; x += 6) {
                        int i = (y * w + x) * 4;
                        sum += (b.get(i) & 0xFF) + (b.get(i + 1) & 0xFF) + (b.get(i + 2) & 0xFF);
                        n += 3;
                    }
                }
                g[gy * 32 + gx] = n == 0 ? 0 : sum / (float) n;
            }
        }
        return g;
    }

    private void checkMotion(float[] g) {
        float[] prev = prevGrid;
        prevGrid = g;
        if (prev == null || System.currentTimeMillis() < motionReadyAt) return;
        int changed = 0;
        for (int i = 0; i < g.length; i++) if (Math.abs(g[i] - prev[i]) > 18f) changed++;
        if (changed >= g.length * 0.05f) motionHits++;
        else motionHits = 0;
        if (motionHits >= 2) {
            motionHits = 0;
            motionReadyAt = System.currentTimeMillis() + 10_000;
            listener.motion();
        }
    }

    // ---------------------------------------------------------------- anello, clip e spezzoni

    /** Evento: si scrive (o si allunga) la clip con i 30 s prima e i 30 s dopo, nella cartella data. */
    void trigger(String type, File dir) {
        if (codecH == null) return;
        codecH.post(() -> {
            writeUntil = System.currentTimeMillis() + POST_MS;
            if (muxer != null) return;
            if (format == null) {
                Store.log(ctx, "registrazione: evento " + type + " prima che il codificatore sia pronto");
                return;
            }
            try {
                int del = Archivio.makeRoom(ctx, dir);
                if (del > 0) Store.log(ctx, "registrazione: cancellate " + del + " clip vecchie per fare spazio");
                String name = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date()) + "_" + type + ".mp4";
                clipFile = new File(dir, name);
                clipType = type;
                muxer = new MediaMuxer(clipFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                track = muxer.addTrack(format);
                muxer.start();
                lastWrittenUs = -1;
                long newest = ring.isEmpty() ? 0 : ring.peekLast().us;
                boolean started = false;
                for (Sample s : ring) {
                    if (!started) {
                        if (newest - s.us > PRE_US || !s.key) continue;
                        started = true;
                    }
                    write(s.data, s.us, s.key);
                }
            } catch (Throwable e) {
                Store.log(ctx, "registrazione: clip non creata (" + e.getClass().getSimpleName() + ")");
                closeClip();
            }
        });
    }

    private void output(MediaCodec mc, int i, MediaCodec.BufferInfo info) {
        try {
            ByteBuffer b = mc.getOutputBuffer(i);
            boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
            if (b != null && info.size > 0 && !config) {
                byte[] d = new byte[info.size];
                b.position(info.offset);
                b.get(d);
                boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                long us = info.presentationTimeUs;
                ring.addLast(new Sample(d, us, key));
                Iterator<Sample> it = ring.iterator();
                while (it.hasNext() && us - ring.peekFirst().us > PRE_US + 5_000_000L) {
                    it.next();
                    it.remove();
                }
                if (muxer != null) {
                    write(d, us, key);
                    if (System.currentTimeMillis() > writeUntil) closeClip();
                }
                segment(d, us, key);
            }
            mc.releaseOutputBuffer(i, false);
        } catch (Throwable ignored) {
        }
    }

    private void write(byte[] d, long us, boolean key) {
        if (muxer == null || us <= lastWrittenUs) return;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        bi.set(0, d.length, us, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
        muxer.writeSampleData(track, ByteBuffer.wrap(d), bi);
        lastWrittenUs = us;
    }

    /** Registrazione continua: spezzoni da un minuto, ognuno da un fotogramma chiave. */
    private void segment(byte[] d, long us, boolean key) {
        File dir = loopDir;
        if (dir == null || format == null) return;
        if (segMuxer != null && key && us - segStartUs >= SEGMENT_US) closeSegment();
        if (segMuxer == null) {
            if (!key) return;
            try {
                int del = Archivio.makeRoomLoop(ctx, dir);
                if (del > 0) Store.log(ctx, "dashcam: cancellati " + del + " spezzoni vecchi");
                segFile = new File(dir, new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date()) + "_marcia.mp4");
                segMuxer = new MediaMuxer(segFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                segTrack = segMuxer.addTrack(format);
                segMuxer.start();
                segStartUs = us;
                segLastUs = -1;
            } catch (Throwable e) {
                Store.log(ctx, "dashcam: spezzone non creato (" + e.getClass().getSimpleName() + "), registrazione continua ferma");
                segMuxer = null;
                loopDir = null;
                return;
            }
        }
        if (us <= segLastUs) return;
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        bi.set(0, d.length, us, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
        try {
            segMuxer.writeSampleData(segTrack, ByteBuffer.wrap(d), bi);
            segLastUs = us;
        } catch (Throwable e) {
            Store.log(ctx, "dashcam: scrittura non riuscita (chiavetta tolta?), registrazione continua ferma");
            closeSegment();
            loopDir = null;
        }
    }

    private void closeSegment() {
        MediaMuxer m = segMuxer;
        segMuxer = null;
        if (m == null) return;
        try {
            m.stop();
        } catch (Throwable ignored) {
        }
        try {
            m.release();
        } catch (Throwable ignored) {
        }
        segments++;
    }

    private void closeClip() {
        MediaMuxer m = muxer;
        muxer = null;
        if (m == null) return;
        try {
            m.stop();
        } catch (Throwable ignored) {
        }
        try {
            m.release();
        } catch (Throwable ignored) {
        }
        clips++;
        if (clipFile != null && clipFile.length() > 0) listener.clip(clipFile, clipType);
        clipFile = null;
    }

    /** Ferma tutto e libera telecamere e codificatore (clip e spezzone in corso si chiudono). */
    void stop() {
        stopped = true;
        if (rear != null) rear.close();
        rear = null;
        if (drawH != null) {
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            drawH.postAtFrontOfQueue(() -> {
                try {
                    AvmEngine e = engine;
                    engine = null;
                    if (e != null) e.stop();
                    if (camTex != null) camTex.release();
                    if (camSurface != null) camSurface.release();
                    if (dpy != EGL14.EGL_NO_DISPLAY) {
                        EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                        if (win != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, win);
                        if (egl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, egl);
                    }
                } catch (Throwable ignored) {
                } finally {
                    done.countDown();
                }
            });
            try {
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            drawThread.quitSafely();
        }
        if (codecH != null) {
            java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
            codecH.post(() -> {
                closeClip();
                closeSegment();
                done.countDown();
            });
            try {
                done.await(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }
        try {
            if (codec != null) {
                codec.stop();
                codec.release();
            }
        } catch (Throwable ignored) {
        }
        codec = null;
        codecThread.quitSafely();
        if (stamp != null) stamp.recycle();
    }
}
