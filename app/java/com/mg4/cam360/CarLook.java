package com.mg4.cam360;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Aspetto dell'auto disegnata sopra la vista dall'alto.
 * <ul>
 *   <li>Immagine: quella della 360 originale (pdc_car_image_l, la MG4 bianca con tetto nero, uguale su SWI68, SWI132
 *       e SWI133), presa dall'app originale installata in auto: MG4 Vista non contiene immagini SAIC. Se manca si usa
 *       la sagoma disegnata.</li>
 *   <li>Colore: dalla configurazione di fabbrica dell'auto (CAL_EXTERIOR_COLOR, file /configure/EP21_CAL.config o
 *       proprietà del veicolo). I codici dei colori si imparano dai log: finché un codice non è nella tabella si usa
 *       Arctic White, e nelle impostazioni si può sempre scegliere a mano.</li>
 * </ul>
 */
final class CarLook {
    static final String AUTO = "auto";
    /** Colori della MG4: stessi nomi e valori del launcher MG4 (Prefs.CAR_COLORS / CAR_COLOR_VALUES). */
    static final String[] KEYS = {"Arctic White", "Black Pearl", "Camden Grey", "Cosmic Silver",
            "Ealing Green", "Piccadilly Blue", "Dynamic Red", "Volcano Orange"};
    static final int[] PAINT = {0xFFE8E9E6, 0xFF202227, 0xFF5D6166, 0xFFA9ADB2,
            0xFF4C6A5A, 0xFF2E5597, 0xFFA5161E, 0xFFE1621F};

    /**
     * Codici di CAL_EXTERIOR_COLOR già riconosciuti (codice esadecimale come lo scrive l'auto → chiave colore).
     * Si riempie con i log degli utenti: ogni auto scrive il suo codice nella diagnostica.
     */
    private static final Map<String, String> KNOWN = new LinkedHashMap<>();

    // proprietà della configurazione di fabbrica (YFVehicleProperty), lette per la diagnostica e per il colore
    static final int CAL_EXTERIOR_COLOR = 561005056, CAL_MODEL_YEAR = 561005081, CAL_CAR_SERIES = 561005082,
            CAL_BODY_TYPE = 561005083, CAL_NATIONAL_CODE = 561005085, CAL_DRIVE_HDL_TYPE = 561005086,
            CAL_SUN_ROOF = 561005094, CAL_CAR_MODEL = 561005100, CAL_DVR = 561005123, CAL_PARKING_AID = 561005070,
            CAL_RR_UNDER_VIEW_CAMERA = 561005071, CAL_HW_VARIANT = 561005127, CAL_VISION = 561005062;
    private static final int[] CAL_IDS = {CAL_EXTERIOR_COLOR, CAL_MODEL_YEAR, CAL_CAR_SERIES, CAL_BODY_TYPE,
            CAL_NATIONAL_CODE, CAL_DRIVE_HDL_TYPE, CAL_SUN_ROOF, CAL_CAR_MODEL, CAL_DVR, CAL_PARKING_AID,
            CAL_RR_UNDER_VIEW_CAMERA, CAL_HW_VARIANT, CAL_VISION};
    private static final String[] CAL_NAMES = {"CAL_EXTERIOR_COLOR", "CAL_MODEL_YEAR", "CAL_CAR_SERIES", "CAL_BODY_TYPE",
            "CAL_NATIONAL_CODE", "CAL_DRIVE_HDL_TYPE", "CAL_SUN_ROOF", "CAL_CAR_MODEL", "CAL_DVR", "CAL_PARKING_AID_SYSTEM",
            "CAL_RR_UNDER_VIEW_CAMERA", "CAL_HW_VARIANT", "CAL_Vision"};

    private static final Map<String, String> config = new LinkedHashMap<>();
    private static boolean configRead;

    private CarLook() {
    }

    /** Legge la configurazione di fabbrica (file e proprietà del veicolo). Una volta per processo. */
    static synchronized void readConfig(Context c, CarData car) {
        if (configRead) return;
        try (BufferedReader r = new BufferedReader(new FileReader("/configure/EP21_CAL.config"))) {
            String line;
            while ((line = r.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq > 0) config.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        } catch (Throwable e) {
            Store.log(c, "configurazione: file non leggibile (" + e.getMessage() + ")");
        }
        if (car != null && car.ready()) {
            for (int i = 0; i < CAL_IDS.length; i++) {
                byte[] b = car.getBytes(CAL_IDS[i]);
                if (b != null && b.length > 0 && !config.containsKey(CAL_NAMES[i])) config.put(CAL_NAMES[i], hex(b));
            }
        }
        configRead = !config.isEmpty() || car == null || car.ready();
        StringBuilder sb = new StringBuilder("configurazione dell'auto:");
        for (String k : new String[]{"CAL_EXTERIOR_COLOR", "CAL_CAR_MODEL", "CAL_CAR_SERIES", "CAL_BODY_TYPE",
                "CAL_MODEL_YEAR", "CAL_SUN_ROOF", "CAL_DRIVE_HDL_TYPE", "CAL_NATIONAL_CODE", "CAL_DVR", "CAL_Vision",
                "CAL_RR_UNDER_VIEW_CAMERA", "CAL_HW_VARIANT", "CAL_PARKING_AID_SYSTEM"}) {
            String v = config.get(k);
            if (v != null) sb.append(' ').append(k).append('=').append(v);
        }
        Store.log(c, sb.toString());
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder("0x");
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02X", x & 0xFF));
        return sb.toString();
    }

    /** Tutta la configurazione letta, una voce per riga (per il test automatico). */
    static synchronized String configDump() {
        if (config.isEmpty()) return "(non letta)";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : config.entrySet()) {
            String k = e.getKey().toUpperCase(Locale.ROOT);
            // 0.2.4: telaio, indirizzi Bluetooth/Wi-Fi, licenze e numeri di serie non vanno nei log
            if (k.contains("VIN") || k.contains("MAC") || k.contains("LISENCE") || k.contains("LICENSE") || k.contains("S_N")
                    || k.startsWith("CAL_ECU") || k.startsWith("CAL_VEHICLE")) continue;
            sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        }
        return sb.toString().trim();
    }

    /**
     * Guida a destra, come la decide la 360 originale: CAL_DRIVE_HDL_TYPE=0x01 nel file di configurazione
     * dell'auto; se il file non c'è, il file l_r.txt dell'originale o l'impostazione di sistema "type" = 1.
     */
    static boolean driveRight(Context c) {
        try (BufferedReader r = new BufferedReader(new FileReader("/configure/EP21_CAL.config"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] kv = line.split("=");
                if (kv.length == 2 && kv[0].trim().equals("CAL_DRIVE_HDL_TYPE")) return kv[1].trim().equals("0x01");
            }
        } catch (Throwable ignored) {
        }
        if (new java.io.File("/data/data/" + Original.PKG + "/files/l_r.txt").exists()) return true;
        try {
            return android.provider.Settings.System.getInt(c.getContentResolver(), "type", 0) == 1;
        } catch (Throwable e) {
            return false;
        }
    }

    /** Codice del colore della carrozzeria ("" se non letto). */
    static synchronized String colorCode() {
        String v = config.get("CAL_EXTERIOR_COLOR");
        return v == null ? "" : v.toUpperCase(Locale.ROOT);
    }

    /** Colore riconosciuto dal codice dell'auto, null se il codice non è ancora nella tabella. */
    static String knownColor() {
        String code = colorCode();
        if (code.isEmpty()) return null;
        for (Map.Entry<String, String> e : KNOWN.entrySet())
            if (e.getKey().equalsIgnoreCase(code)) return e.getValue();
        return null;
    }

    /** Colore da usare: scelto a mano, altrimenti quello riconosciuto, altrimenti bianco. */
    static String color(Context c) {
        String pref = Store.carColor(c);
        if (!AUTO.equals(pref)) return pref;
        String k = knownColor();
        return k != null ? k : KEYS[0];
    }

    /** Immagine dell'auto dall'app originale, ricolorata. null se non disponibile. */
    /** Chiave del file dell'immagine 3D per il colore in uso (es. "e1621f"). */
    private static String hexKey(Context c) {
        String key = color(c);
        for (int i = 0; i < KEYS.length; i++)
            if (KEYS[i].equals(key)) return String.format(Locale.ROOT, "%06x", PAINT[i] & 0xFFFFFF);
        return String.format(Locale.ROOT, "%06x", PAINT[0] & 0xFFFFFF);
    }

    /**
     * 0.2.7: immagini della MG4 ricavate dal modello 3D (vista dall'alto e tre quarti), una per colore del launcher,
     * in assets/auto/. Se mancano si usa l'immagine dell'app originale ricolorata.
     */
    private static Bitmap asset(Context c, String view) {
        try (java.io.InputStream in = c.getAssets().open("auto/" + view + "_" + hexKey(c) + ".png")) {
            return BitmapFactory.decodeStream(in);
        } catch (Throwable e) {
            return null;
        }
    }

    /** Auto vista di tre quarti (pannello "Dall'alto"), null se non c'è. */
    static Bitmap side(Context c) {
        return asset(c, "side");
    }

    static Bitmap bitmap(Context c) {
        Bitmap top3d = asset(c, "top");
        if (top3d != null) return top3d;
        Bitmap b = null;
        try {
            Resources r = c.getPackageManager().getResourcesForApplication(Original.PKG);
            for (String name : new String[]{"pdc_car_image_l", "pdc_car_image_s"}) {
                int id = r.getIdentifier(name, "drawable", Original.PKG);
                if (id != 0) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inScaled = false;
                    o.inMutable = true;
                    b = BitmapFactory.decodeResource(r, id, o);
                    if (b != null) break;
                }
            }
        } catch (Throwable e) {
            Store.log(c, "immagine dell'auto non disponibile: " + e.getMessage());
        }
        if (b == null) return null;
        if (!b.isMutable()) b = b.copy(Bitmap.Config.ARGB_8888, true);
        String key = color(c);
        int paint = 0;
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) paint = PAINT[i];
        if (paint != 0) recolor(b, paint);
        return b;
    }

    /**
     * Ricolora la carrozzeria: i pixel chiari e poco saturi (la vernice bianca) prendono il colore scelto mantenendo
     * luci e ombre; vetri, tetto nero, fari e ruote restano come sono.
     */
    private static void recolor(Bitmap b, int paint) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        float[] hsv = new float[3];
        int pr = Color.red(paint), pg = Color.green(paint), pb = Color.blue(paint);
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            int a = p >>> 24;
            if (a < 16) continue;
            Color.colorToHSV(p | 0xFF000000, hsv);
            if (hsv[1] > 0.18f || hsv[2] < 0.55f) continue;
            // luminosità relativa alla vernice bianca (0,55…1): ombre → più scuro, riflessi → più chiaro
            float k = (hsv[2] - 0.55f) / 0.45f;
            float shade = 0.55f + 0.6f * k;
            float hi = Math.max(0f, k - 0.85f) * 3f;   // riflessi forti verso il bianco
            int r = clamp(pr * shade + 255 * hi), g = clamp(pg * shade + 255 * hi), bb = clamp(pb * shade + 255 * hi);
            px[i] = (a << 24) | (r << 16) | (g << 8) | bb;
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static int clamp(float v) {
        return v < 0 ? 0 : v > 255 ? 255 : (int) v;
    }
}
