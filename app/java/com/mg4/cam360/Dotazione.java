package com.mg4.cam360;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * 0.0.1: che telecamere ha l'auto.
 * <p>
 * Dallo studio dei firmware (06/12): le MG4 con la 360° hanno l'app com.saicmotor.hmi.aroundview (SWI68 R46–R69,
 * SWI133 R36); quelle con la sola retrocamera hanno com.saicmotor.evs e non l'app 360 (SWI69 R45, SWI132 R43, e nei
 * log del launcher "aroundview: non installata" con "com.saicmotor.evs A9_Evs_V1.0.0.72/78"). Il valore
 * getRvcAvmConfigData del servizio caradapter non basta da solo (16 sulla SWI69, 0 sulla SWI132, entrambe senza 360):
 * la fonte è l'app originale installata.
 * <ul>
 *   <li>{@link #D360}: vista dall'alto, viste laterali, vista ruote, anteprima delle frecce;</li>
 *   <li>{@link #REAR}: solo l'immagine posteriore (Camera2, come l'app originale com.saicmotor.evs), linee e sensori;</li>
 *   <li>{@link #UNKNOWN}: nessuna delle due app: MG4 Vista non apre niente da sola, resta l'originale.</li>
 * </ul>
 */
final class Dotazione {
    static final int UNKNOWN = 0, D360 = 1, REAR = 2;

    private static volatile int cached = -1;
    private static volatile String source = "";
    private static volatile long checkedAt;

    private Dotazione() {
    }

    static int get(Context c) {
        long now = System.currentTimeMillis();
        if (cached >= 0 && now - checkedAt < 30_000) return cached;
        PackageManager pm = c.getPackageManager();
        boolean avm = has(pm, Original.PKG), evs = has(pm, Original.EVS_PKG);
        int d;
        String src;
        if (avm) {
            d = D360;
            src = "app " + Original.PKG + (evs ? " (c'è anche " + Original.EVS_PKG + ")" : "");
        } else if (evs) {
            d = REAR;
            src = "app " + Original.EVS_PKG + ", senza app 360";
        } else {
            d = UNKNOWN;
            src = "nessuna app delle telecamere originale";
        }
        checkedAt = now;
        if (d != cached || !src.equals(source)) {
            cached = d;
            source = src;
            Store.put(c, "360.dotazione", name(d) + " (" + src + ")");
        }
        return d;
    }

    static boolean is360(Context c) {
        return get(c) == D360;
    }

    static boolean rearOnly(Context c) {
        return get(c) == REAR;
    }

    static String name(int d) {
        return d == D360 ? "360°" : d == REAR ? "solo posteriore" : "sconosciuta";
    }

    static String describe(Context c) {
        int d = get(c);
        return name(d) + " (" + source + ")";
    }

    private static boolean has(PackageManager pm, String pkg) {
        try {
            pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }
}
