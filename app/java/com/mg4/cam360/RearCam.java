package com.mg4.cam360;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 0.0.1: retrocamera delle MG4 senza 360°, con le API Camera2 di Android come fa l'app originale com.saicmotor.evs
 * (nel suo codice ci sono CameraManager, CameraDevice e TextureView). Niente librerie dell'auto.
 * <p>
 * Telecamera scelta: quella "posteriore" (LENS_FACING_BACK), altrimenti la esterna, altrimenti la prima dell'elenco;
 * elenco e scelta finiscono nel log (360.posteriore). Se la telecamera è occupata (l'app originale la usa in
 * retromarcia) non si insiste: si dice "occupata" e basta. Le immagini vanno solo sulle superfici date (schermo,
 * codificatore della sentinella, analisi del movimento): mai nei log.
 */
final class RearCam {
    interface Listener {
        void opened(String id, Size size);

        void frame();

        void error(String why);
    }

    private final Context ctx;
    private final Listener listener;
    private HandlerThread thread;
    private Handler h;
    private CameraDevice device;
    private CameraCaptureSession session;
    private volatile boolean closed;
    String chosenId = "", list = "";

    RearCam(Context c, Listener l) {
        ctx = c.getApplicationContext();
        listener = l;
    }

    /** Sceglie la telecamera posteriore; null se l'auto non ne espone. */
    static String pick(Context c, StringBuilder info) {
        try {
            CameraManager cm = c.getSystemService(CameraManager.class);
            String[] ids = cm.getCameraIdList();
            String back = null, ext = null;
            for (String id : ids) {
                Integer f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (info != null) info.append(id).append(':').append(f == null ? "?" : f == CameraCharacteristics.LENS_FACING_BACK
                        ? "posteriore" : f == CameraCharacteristics.LENS_FACING_FRONT ? "anteriore" : "esterna").append(' ');
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK && back == null) back = id;
                if (f != null && f == CameraCharacteristics.LENS_FACING_EXTERNAL && ext == null) ext = id;
            }
            if (back != null) return back;
            if (ext != null) return ext;
            return ids.length > 0 ? ids[0] : null;
        } catch (Throwable e) {
            if (info != null) info.append("errore ").append(e.getClass().getSimpleName());
            return null;
        }
    }

    /** Dimensione dell'immagine più vicina a 1280×720 (o la più grande sotto). */
    static Size bestSize(Context c, String id) {
        try {
            CameraManager cm = c.getSystemService(CameraManager.class);
            StreamConfigurationMap m = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] all = m == null ? null : m.getOutputSizes(SurfaceTexture.class);
            if (all == null || all.length == 0) return new Size(1280, 720);
            Size best = all[0];
            for (Size s : all) {
                long d = Math.abs((long) s.getWidth() * s.getHeight() - 1280L * 720L);
                long db = Math.abs((long) best.getWidth() * best.getHeight() - 1280L * 720L);
                if (d < db) best = s;
            }
            return best;
        } catch (Throwable e) {
            return new Size(1280, 720);
        }
    }

    /** Apre la telecamera e manda le immagini su tutte le superfici date. */
    void open(List<Surface> targets) {
        closed = false;
        thread = new HandlerThread("mg4-vista-retrocamera");
        thread.start();
        h = new Handler(thread.getLooper());
        StringBuilder info = new StringBuilder();
        String id = pick(ctx, info);
        list = info.toString().trim();
        if (id == null) {
            listener.error("nessuna telecamera esposta dall'auto (" + list + ")");
            return;
        }
        chosenId = id;
        Store.put(ctx, "360.posteriore", "telecamere " + list + " · scelta " + id);
        try {
            CameraManager cm = ctx.getSystemService(CameraManager.class);
            //noinspection MissingPermission
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice d) {
                    if (closed) {
                        d.close();
                        return;
                    }
                    device = d;
                    startSession(d, targets);
                }

                @Override
                public void onDisconnected(CameraDevice d) {
                    d.close();
                    device = null;
                    if (!closed) listener.error("telecamera presa da un'altra app (di solito l'originale in retromarcia)");
                }

                @Override
                public void onError(CameraDevice d, int error) {
                    d.close();
                    device = null;
                    if (!closed) listener.error(error == ERROR_CAMERA_IN_USE || error == ERROR_MAX_CAMERAS_IN_USE
                            ? "telecamera occupata (" + error + ")" : "errore della telecamera (" + error + ")");
                }
            }, h);
        } catch (CameraAccessException e) {
            listener.error("telecamera non accessibile (" + e.getReason() + ")");
        } catch (Throwable e) {
            listener.error("telecamera non apribile: " + e.getClass().getSimpleName());
        }
    }

    private void startSession(CameraDevice d, List<Surface> targets) {
        try {
            d.createCaptureSession(new ArrayList<>(targets), new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession s) {
                    if (closed) {
                        s.close();
                        return;
                    }
                    session = s;
                    try {
                        CaptureRequest.Builder b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        for (Surface t : targets) b.addTarget(t);
                        s.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
                            @Override
                            public void onCaptureCompleted(CameraCaptureSession ss, CaptureRequest r, android.hardware.camera2.TotalCaptureResult res) {
                                listener.frame();
                            }
                        }, h);
                        listener.opened(chosenId, bestSize(ctx, chosenId));
                    } catch (Throwable e) {
                        listener.error("anteprima non avviata: " + e.getClass().getSimpleName());
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession s) {
                    listener.error("configurazione della telecamera non riuscita");
                }
            }, h);
        } catch (Throwable e) {
            listener.error("sessione non creata: " + e.getClass().getSimpleName());
        }
    }

    /** Chiude subito (in retromarcia la telecamera serve all'originale). */
    void close() {
        closed = true;
        try {
            if (session != null) session.close();
        } catch (Throwable ignored) {
        }
        session = null;
        try {
            if (device != null) device.close();
        } catch (Throwable ignored) {
        }
        device = null;
        if (thread != null) thread.quitSafely();
        thread = null;
    }

    static String describeAll(Context c) {
        StringBuilder sb = new StringBuilder();
        String id = pick(c, sb);
        return sb.toString().trim() + (id == null ? " · nessuna scelta" : " · scelta " + id + " " + Arrays.toString(new Object[]{bestSize(c, id)}));
    }
}
