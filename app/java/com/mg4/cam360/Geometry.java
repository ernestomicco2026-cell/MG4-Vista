package com.mg4.cam360;

import android.graphics.RectF;

/**
 * Misure della MG4 e conti sul terreno, nella vista dall'alto del motore (450×640 pixel, avanti in alto).
 * <p>
 * Nella vista dall'alto ogni pixel è un pezzo di asfalto di misura nota (17 mm, come l'originale), quindi qui le
 * distanze sono vere: ruote, cordolo a 20/50 cm e traiettoria si calcolano invece di stimarli a occhio.
 * Coordinate dell'auto in millimetri: x verso destra, y in avanti, origine al centro dell'asse posteriore.
 */
final class Geometry {
    static final float LENGTH = 4279f, WIDTH = 1836f, WHEELBASE = 2690f, REAR_OVERHANG = 745f;
    static final float FRONT_OVERHANG = LENGTH - WHEELBASE - REAR_OVERHANG;
    /** Carreggiata e mezza larghezza della gomma (bordo esterno della gomma = TRACK/2 + TIRE_HALF). */
    static final float TRACK = 1550f, TIRE_HALF = 110f, TIRE_RADIUS = 345f;
    /**
     * Rapporto dello sterzo: 517° al volante a fine corsa, circa 41,6° alle ruote (diametro di sterzata MG4 10,6 m
     * tra marciapiedi).
     */
    static final float STEER_RATIO = 12.4f, MAX_WHEEL_DEG = 41.6f;
    /** Auto nella vista dall'alto letta dal motore nei log (sinistra, alto, destra, basso), se il motore non la dà. */
    private static final float[] DEFAULT_BOX = {171f, 194.1f, 279f, 445.9f};

    /** Ruote: 0 anteriore sinistra, 1 anteriore destra, 2 posteriore sinistra, 3 posteriore destra. */
    static final int FL = 0, FR = 1, RL = 2, RR = 3;
    /** Larghezza dell'area intorno alla ruota per i tre ingrandimenti (largo, medio, vicino), in mm. */
    private static final float[] WHEEL_AREA_MM = {3600f, 2800f, 2200f};

    private Geometry() {
    }

    /** Auto nella vista dall'alto, in pixel del motore. */
    static void carPx(float[] b, RectF out) {
        if (b != null) {
            float cx1 = (b[0] + b[2]) / 2f, cx2 = b[0] + b[2] / 2f;
            boolean ltrb = Math.abs(cx1 - AvmEngine.TOP_W / 2f) <= Math.abs(cx2 - AvmEngine.TOP_W / 2f);
            float l = b[0], t = b[1], r = ltrb ? b[2] : b[0] + b[2], bb = ltrb ? b[3] : b[1] + b[3];
            if (r - l > 20 && bb - t > 40 && r <= AvmEngine.TOP_W + 1 && bb <= AvmEngine.TOP_H + 1) {
                out.set(l, t, r, bb);
                return;
            }
        }
        out.set(DEFAULT_BOX[0], DEFAULT_BOX[1], DEFAULT_BOX[2], DEFAULT_BOX[3]);
    }

    /** Da millimetri dell'auto a pixel del motore. */
    static float px(RectF car, float xmm) {
        return car.centerX() + xmm * car.width() / WIDTH;
    }

    static float py(RectF car, float ymm) {
        return car.bottom - (REAR_OVERHANG + ymm) * car.height() / LENGTH;
    }

    /**
     * Area della vista dall'alto da mostrare per una ruota (pixel del motore), con le proporzioni del riquadro.
     * Centrata sull'asse della ruota: un quarto dentro l'auto (fiancata e gomma), tre quarti fuori (il cordolo).
     */
    static void wheelArea(RectF car, int wheel, float aspect, int zoom, RectF out) {
        float mmW = WHEEL_AREA_MM[Math.max(0, Math.min(2, zoom))];
        float w = mmW * car.width() / WIDTH, h = w / Math.max(0.3f, aspect);
        boolean left = wheel == FL || wheel == RL, frontW = wheel == FL || wheel == FR;
        float cy = py(car, frontW ? WHEELBASE : 0f);
        float l = left ? car.left + w * 0.25f - w : car.right - w * 0.25f;
        out.set(l, cy - h / 2, l + w, cy + h / 2);
    }

    /** Curvatura (1/mm, positiva verso sinistra) dall'angolo del volante in gradi. */
    static float curvature(float wheelDeg, boolean invert) {
        if (Float.isNaN(wheelDeg)) return 0f;
        float d = wheelDeg / STEER_RATIO;
        // convenzione Android: sterzo a sinistra negativo
        if (!invert) d = -d;
        d = Math.max(-MAX_WHEEL_DEG, Math.min(MAX_WHEEL_DEG, d));
        if (Math.abs(d) < 0.2f) return 0f;
        return (float) Math.tan(Math.toRadians(d)) / WHEELBASE;
    }

    /**
     * Dove finisce il punto (x, y) dell'auto dopo che il centro dell'asse posteriore ha percorso s mm (negativo in
     * retromarcia) con curvatura k. out = {x, y} in mm.
     */
    static void move(float k, float x, float y, float s, float[] out) {
        if (k == 0f) {
            out[0] = x;
            out[1] = y + s;
            return;
        }
        float cx = -1f / k;   // centro di rotazione sulla linea dell'asse posteriore
        double a = s * k, cos = Math.cos(a), sin = Math.sin(a);
        float dx = x - cx, dy = y;
        out[0] = (float) (cx + dx * cos - dy * sin);
        out[1] = (float) (dx * sin + dy * cos);
    }
}
