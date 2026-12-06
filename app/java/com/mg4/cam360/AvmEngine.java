package com.mg4.cam360;

import android.content.Context;
import android.content.pm.ApplicationInfo;

import com.arcsoft.avmlib.avmJni;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Motore della 360 dell'auto (ArcSoft), preso dall'app originale già installata: MG4 Vista non contiene le librerie.
 * <ol>
 *   <li>le librerie si copiano dall'APK originale nella cartella privata di MG4 Vista (solo quando l'originale cambia)
 *       e si caricano in ordine di dipendenza; se il sistema non lo permette si prova a caricarle direttamente
 *       dall'APK originale;</li>
 *   <li>la calibrazione delle telecamere è quella dell'auto (/configure/camera_calibdata.bin), come l'originale;</li>
 *   <li>parametri del motore identici all'originale (720×480 dalle telecamere, vista 930×640, 2D 450×640, misure MG4).</li>
 * </ol>
 * Tutte le chiamate al motore vanno fatte dal thread OpenGL.
 */
final class AvmEngine {
    static final int CAM_W = 720, CAM_H = 480, VIEW_W = 930, VIEW_H = 640, TOP_W = 450, TOP_H = 640;
    private static final float CAR_WIDTH = 1836f, CAR_LENGTH = 4279f, CAR_HEIGHT = 1504f, CAR_WHEELBASE = 2690f,
            CAR_TAILBUMPER = 745f, MM_PER_PIXEL = 17f, CAR_WHEELDIST = 1450f;
    /** In ordine di dipendenza; le prime tre possono mancare (allora servono quelle di sistema). */
    private static final String[] LIBS = {"libc++.so", "libomp.so", "libion.so", "libArcSoftAVM.so", "libavmJni.so"};
    private static final String CALIB_CAR = "/configure/camera_calibdata.bin";

    private static volatile boolean loaded;
    /**
     * 0.0.2: telecamere aperte in questo processo (schermata, anteprima, sentinella, dashcam, test). L'originale si
     * apre solo quando sono tutte libere: se le trovasse occupate fallirebbe e si chiuderebbe da sola.
     */
    private static final java.util.concurrent.atomic.AtomicInteger OPEN = new java.util.concurrent.atomic.AtomicInteger();

    static int camerasOpen() {
        return OPEN.get();
    }
    private static String loadInfo = "";

    private avmJni jni;
    private boolean v4l2, avm;
    String lastError = "";
    String version = "";

    /** Carica le librerie (una volta per processo). null se tutto ok, altrimenti il motivo. */
    static synchronized String load(Context c) {
        if (loaded) return null;
        ApplicationInfo ai = Original.appInfo(c);
        if (ai == null) return "app 360 originale non installata";
        String err = loadCopied(c, ai);
        if (err == null) {
            loaded = true;
            loadInfo = "librerie copiate dall'originale";
            Store.log(c, "motore: " + loadInfo);
            return null;
        }
        Store.log(c, "motore: copia non caricabile (" + err + "), provo dall'APK originale");
        String err2 = loadFromApk(ai);
        if (err2 == null) {
            loaded = true;
            loadInfo = "librerie dall'APK originale";
            Store.log(c, "motore: " + loadInfo);
            return null;
        }
        return err + " / " + err2;
    }

    private static String loadCopied(Context c, ApplicationInfo ai) {
        File dir = new File(c.getFilesDir(), "avm");
        File stamp = new File(dir, "origine.txt");
        File src = new File(ai.sourceDir);
        String want = ai.sourceDir + "|" + src.length() + "|" + src.lastModified();
        try {
            String have = stamp.exists() ? new String(Files.readAllBytes(stamp.toPath()), "UTF-8") : "";
            if (!want.equals(have)) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                try (ZipFile z = new ZipFile(src)) {
                    for (String name : LIBS) {
                        File out = new File(dir, name);
                        //noinspection ResultOfMethodCallIgnored
                        out.delete();
                        File extracted = ai.nativeLibraryDir != null ? new File(ai.nativeLibraryDir, name) : null;
                        if (extracted != null && extracted.canRead()) {
                            Files.copy(extracted.toPath(), out.toPath());
                            continue;
                        }
                        ZipEntry e = z.getEntry("lib/arm64-v8a/" + name);
                        if (e == null) continue;
                        try (InputStream in = z.getInputStream(e); OutputStream o = new FileOutputStream(out)) {
                            byte[] b = new byte[65536];
                            int n;
                            while ((n = in.read(b)) > 0) o.write(b, 0, n);
                        }
                    }
                }
                try (OutputStream o = new FileOutputStream(stamp)) {
                    o.write(want.getBytes("UTF-8"));
                }
            }
            for (String name : LIBS) {
                File f = new File(dir, name);
                if (!f.exists()) {
                    if (name.startsWith("libArcSoft") || name.equals("libavmJni.so")) return name + " mancante";
                    continue;
                }
                System.load(f.getAbsolutePath());
            }
            return null;
        } catch (Throwable e) {
            //noinspection ResultOfMethodCallIgnored
            stamp.delete();
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    private static String loadFromApk(ApplicationInfo ai) {
        try (ZipFile z = new ZipFile(ai.sourceDir)) {
            for (String name : LIBS) {
                if (z.getEntry("lib/arm64-v8a/" + name) == null) continue;
                System.load(ai.sourceDir + "!/lib/arm64-v8a/" + name);
            }
            return null;
        } catch (Throwable e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    static String loadInfo() {
        return loadInfo;
    }

    /** Calibrazione dell'auto; se manca, quella di fabbrica dentro l'APK originale. */
    static byte[] calibration(Context c) {
        try {
            return Files.readAllBytes(new File(CALIB_CAR).toPath());
        } catch (Throwable e) {
            Store.log(c, "calibrazione dell'auto non leggibile (" + e.getMessage() + "), uso quella di fabbrica");
        }
        ApplicationInfo ai = Original.appInfo(c);
        if (ai == null) return null;
        try (ZipFile z = new ZipFile(ai.sourceDir)) {
            ZipEntry e = z.getEntry("assets/camera_calibdata.bin");
            if (e == null) return null;
            try (InputStream in = z.getInputStream(e)) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] b = new byte[2048];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                return bo.toByteArray();
            }
        } catch (Throwable e) {
            return null;
        }
    }

    /** Apre le telecamere. false se occupate (per esempio dall'app originale che si sta chiudendo): si riprova. */
    boolean openCameras(Context c) {
        if (jni == null) {
            jni = new avmJni(c.getApplicationContext());
            try {
                version = String.valueOf(jni.getVersion());
            } catch (Throwable ignored) {
            }
            Store.log(c, "motore: System_Init " + jni.systemInit + ", versione " + version);
        }
        int r = jni.V4l2_Init(avmJni.ASVL_PAF_UYVY, CAM_W, CAM_H);
        if (r != 0) {
            lastError = "telecamere occupate o non disponibili (" + r + ")";
            try {
                jni.V4l2_UnInit();
            } catch (Throwable ignored) {
            }
            return false;
        }
        v4l2 = true;
        OPEN.incrementAndGet();
        return true;
    }

    /** Avvia il motore. false = errore (lastError). */
    boolean start(Context c, byte[] calib) {
        int r = jni.AVM_Init(0, avmJni.ASVL_PAF_NV12, CAM_W, CAM_H, VIEW_W, VIEW_H, TOP_W, TOP_H, VIEW_W, VIEW_H,
                CAR_WIDTH, CAR_LENGTH, CAR_HEIGHT, CAR_WHEELBASE, CAR_TAILBUMPER, MM_PER_PIXEL, CAR_WHEELDIST,
                c.getFilesDir().getPath(), calib);
        if (r != 0) {
            lastError = "avvio del motore non riuscito (" + r + ")";
            return false;
        }
        avm = true;
        return true;
    }

    int feed() {
        return jni.AVM_FeedImage_V4l2();
    }

    void draw(int mode) {
        jni.AVM_Draw(mode);
    }

    void angle(float a) {
        jni.AVM_FeedAngle(a);
    }

    void speed(float s) {
        jni.AVM_FeedSpeed(s);
    }

    /** Rettangolo dell'auto nella vista 2D (x, y, larghezza, altezza in pixel della vista 450×640) o null. */
    float[] carBox() {
        try {
            float[] r = new float[4];
            return jni.AVM_Get2DBoundingBox(r) == 0 ? r : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Come l'originale (releaseGLView): prima si chiudono le telecamere sul thread OpenGL, poi, a superficie già
     * fermata, si spegne il motore sul thread principale.
     */
    void stopCameras() {
        if (jni == null) return;
        try {
            if (v4l2) jni.V4l2_UnInit();
        } catch (Throwable ignored) {
        }
        if (v4l2) OPEN.decrementAndGet();
        v4l2 = false;
    }

    void uninit() {
        if (jni == null) return;
        try {
            if (avm) jni.AVM_UnInit();
        } catch (Throwable ignored) {
        }
        avm = false;
    }

    /** Tutto insieme, quando non c'è una superficie da fermare in mezzo (errori, test automatico). */
    void stop() {
        stopCameras();
        uninit();
    }
}
