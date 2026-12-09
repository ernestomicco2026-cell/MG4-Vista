package com.mg4.cam360;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

/**
 * Impostazioni (in device-protected storage, leggibili anche prima dello sblocco) e diagnostica
 * (ultime righe in memoria + file diagnostica.txt), come MG4 Clima.
 * 0.0.1 (MG4 Vista): righe "chiave = valore" con l'etichetta MG4Vista (360.originale, 360.ripiego, verifica.* …),
 * date sempre con Locale.US.
 */
final class Store {
    /** Etichetta nel log di Android (la legge MG4 Collaudo): righe "chiave = valore". */
    static final String TAG = "MG4Vista";
    private static final int MAX_LINES = 400;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static volatile int sentMark;

    private Store() {
    }

    private static volatile SharedPreferences prefs;

    /** Preferenze in cache: il servizio le legge 8 volte al secondo. */
    static SharedPreferences sp(Context c) {
        SharedPreferences p = prefs;
        if (p == null) {
            p = c.getApplicationContext().createDeviceProtectedStorageContext()
                    .getSharedPreferences("mg4cam360", Context.MODE_PRIVATE);
            prefs = p;
        }
        return p;
    }

    // ---------------------------------------------------------------- impostazioni

    /** Lingua: "auto" = quella dell'auto, altrimenti il codice scelto. */
    static String language(Context c) {
        return sp(c).getString("lingua", L.AUTO);
    }

    static void setLanguage(Context c, String code) {
        sp(c).edit().putString("lingua", code).apply();
    }

    /** Modello scelto a mano ("" = riconosciuto da solo). */
    static String model(Context c) {
        return sp(c).getString("modello", "");
    }

    static void setModel(Context c, String m) {
        sp(c).edit().putString("modello", m == null ? "" : m).apply();
    }

    /** Lato della colonna dei comandi: true = a sinistra (guida a sinistra, comandi vicino al guidatore). */
    /** Lato di guida (0.2.5): "auto" = dalla configurazione dell'auto come l'originale, "sx" o "dx". */
    static final String SIDE_AUTO = "auto", SIDE_LEFT = "sx", SIDE_RIGHT = "dx";

    static String driveSide(Context c) {
        return sp(c).getString("latoGuida", SIDE_AUTO);
    }

    static void setDriveSide(Context c, String v) {
        sp(c).edit().putString("latoGuida", v).apply();
    }

    /**
     * Telecamera dal lato del guidatore (come l'originale: guida a sinistra → telecamera a sinistra e vista dall'alto
     * a destra; guida a destra → il contrario).
     */
    static boolean controlsLeft(Context c) {
        String s = driveSide(c);
        if (SIDE_LEFT.equals(s)) return true;
        if (SIDE_RIGHT.equals(s)) return false;
        return !CarLook.driveRight(c);
    }

    /** Linee di parcheggio come l'originale: 0 nessuna, 1 fisse, 2 dinamiche, 3 fisse + dinamiche (predefinito). */
    static final int LINES_NONE = 0, LINES_STATIC = 1, LINES_DYNAMIC = 2, LINES_BOTH = 3;

    static int linesMode(Context c) {
        return sp(c).getInt("lineeModo", LINES_BOTH);
    }

    static void setLinesMode(Context c, int m) {
        sp(c).edit().putInt("lineeModo", m).apply();
    }

    static boolean staticLines(Context c) {
        int m = linesMode(c);
        return m == LINES_STATIC || m == LINES_BOTH;
    }

    static boolean dynamicLines(Context c) {
        int m = linesMode(c);
        return m == LINES_DYNAMIC || m == LINES_BOTH;
    }

    /** Impostazioni già riprese dalla 360 originale. */
    static boolean importedOriginal(Context c) {
        return sp(c).getBoolean("importatoOriginale", false);
    }

    static void setImportedOriginal(Context c) {
        sp(c).edit().putBoolean("importatoOriginale", true).apply();
    }

    /** Immagine raddrizzata (vista corretta) o grandangolare (originale della telecamera). */
    static boolean corrected(Context c) {
        return sp(c).getBoolean("vistaCorretta", false);
    }

    static void setCorrected(Context c, boolean v) {
        sp(c).edit().putBoolean("vistaCorretta", v).apply();
    }

    static boolean sensors(Context c) {
        return sp(c).getBoolean("sensori", true);
    }

    static void setSensors(Context c, boolean v) {
        sp(c).edit().putBoolean("sensori", v).apply();
    }

    /** Apri MG4 Vista in retromarcia al posto dell'originale (scelta dell'utente: sì). */
    static boolean takeover(Context c) {
        return sp(c).getBoolean("retromarcia", true);
    }

    static void setTakeover(Context c, boolean v) {
        sp(c).edit().putBoolean("retromarcia", v).apply();
    }

    /** Con la freccia sotto i 15 km/h apri la vista laterale (come l'originale, acceso di default dalla 0.2.0). */
    static boolean turnSignal(Context c) {
        return sp(c).getBoolean("freccia", true);
    }

    static void setTurnSignal(Context c, boolean v) {
        sp(c).edit().putBoolean("freccia", v).apply();
    }

    /** Colore dell'auto disegnata: "auto" = dalla configurazione dell'auto, altrimenti la chiave scelta. */
    static String carColor(Context c) {
        return sp(c).getString("coloreAuto", CarLook.AUTO);
    }

    static void setCarColor(Context c, String k) {
        sp(c).edit().putString("coloreAuto", k).apply();
    }

    /** Con un ostacolo davanti a passo d'uomo (in D) apri la vista anteriore (0.2.3, acceso di default). */
    static boolean obstacle(Context c) {
        return sp(c).getBoolean("ostacolo", true);
    }

    static void setObstacle(Context c, boolean v) {
        sp(c).edit().putBoolean("ostacolo", v).apply();
    }

    /** Linee nelle viste dall'alto (0.3.0): 0 quelle dell'originale, 1 traiettoria di MG4 Vista, 2 tutte e due. */
    static final int GUIDES_ORIGINAL = 0, GUIDES_PATH = 1, GUIDES_BOTH = 2;

    static int guides(Context c) {
        return sp(c).getInt("lineeAlto", GUIDES_PATH);
    }

    static void setGuides(Context c, int v) {
        sp(c).edit().putInt("lineeAlto", v).apply();
    }

    /** Barre dei sensori disegnate dentro l'immagine della telecamera anteriore e posteriore (0.3.0). */
    static boolean camBars(Context c) {
        return sp(c).getBoolean("barreTelecamera", true);
    }

    static void setCamBars(Context c, boolean v) {
        sp(c).edit().putBoolean("barreTelecamera", v).apply();
    }

    /** 0.0.4: riaccensione dell'originale: ultimo «Non ora» (0 = nessuno). */
    static long relightLaterAt(Context c) {
        return sp(c).getLong("riaccNonOra", 0);
    }

    static void setRelightLater(Context c, long t) {
        sp(c).edit().putLong("riaccNonOra", t).apply();
    }

    /** 0.0.4: ultima proposta o esito della riaccensione, con data. */
    static void setRelight(Context c, long t, String what) {
        sp(c).edit().putString("riaccUltima", Riaccensione.when(t) + " " + what).apply();
    }

    static String relightLast(Context c) {
        return sp(c).getString("riaccUltima", "");
    }

    /** 0.0.3: pressione delle gomme nella vista dall'alto (spenta di serie). */
    static boolean showTires(Context c) {
        return sp(c).getBoolean("pressioneGomme", false);
    }

    static void setShowTires(Context c, boolean v) {
        sp(c).edit().putBoolean("pressioneGomme", v).apply();
    }

    /** Ingrandimento della vista ruote: 0 largo, 1 medio, 2 vicino. */
    static int wheelZoom(Context c) {
        return sp(c).getInt("zoomRuote", 1);
    }

    static void setWheelZoom(Context c, int v) {
        sp(c).edit().putInt("zoomRuote", v).apply();
    }

    /** Verso dello sterzo invertito (se la traiettoria gira dalla parte sbagliata). */
    static boolean steerInvert(Context c) {
        return sp(c).getBoolean("sterzoInvertito", false);
    }

    static void setSteerInvert(Context c, boolean v) {
        sp(c).edit().putBoolean("sterzoInvertito", v).apply();
    }

    // ---------------------------------------------------------------- 0.0.1 (MG4 Vista)

    /**
     * Convivenza con un'altra app delle telecamere (com.drivehub.kamera …): chi apre la telecamera in retromarcia.
     * "" = mai scelto (con l'altra app installata vince lei: MG4 Vista non le contende la retromarcia),
     * "vista" = MG4 Vista, "altra" = l'altra app.
     */
    static final String REVERSE_UNSET = "", REVERSE_VISTA = "vista", REVERSE_OTHER = "altra";

    static String reverseOwner(Context c) {
        return sp(c).getString("retroChi", REVERSE_UNSET);
    }

    static void setReverseOwner(Context c, String v) {
        sp(c).edit().putString("retroChi", v).apply();
    }

    /** Anteprima per il riquadro del launcher (telecamera laterale con la freccia): permessa dall'utente. */
    static boolean preview(Context c) {
        return sp(c).getBoolean("anteprima", true);
    }

    static void setPreview(Context c, boolean v) {
        sp(c).edit().putBoolean("anteprima", v).apply();
    }

    /** Aggiornamenti con la connessione dati dell'auto: true = chiedi prima (predefinito), false = come in Wi-Fi. */
    static boolean askOnMobile(Context c) {
        return sp(c).getBoolean("aggChiedi", true);
    }

    static void setAskOnMobile(Context c, boolean v) {
        sp(c).edit().putBoolean("aggChiedi", v).apply();
    }

    /** Sentinella: batteria minima (%), durata massima (ore), limite della memoria interna (GB). */
    static int sentinelMinSoc(Context c) {
        return sp(c).getInt("sentSoc", 30);
    }

    static void setSentinelMinSoc(Context c, int v) {
        sp(c).edit().putInt("sentSoc", v).apply();
    }

    static int sentinelHours(Context c) {
        return sp(c).getInt("sentOre", 8);
    }

    static void setSentinelHours(Context c, int v) {
        sp(c).edit().putInt("sentOre", v).apply();
    }

    static int sentinelInternalGb(Context c) {
        return sp(c).getInt("sentGb", 2);
    }

    static void setSentinelInternalGb(Context c, int v) {
        sp(c).edit().putInt("sentGb", v).apply();
    }

    /** Tema: "auto" = come il launcher (modalità giorno/notte del sistema, che il launcher MG4 decide), "giorno", "notte". */
    static String theme(Context c) {
        return sp(c).getString("tema", "auto");
    }

    static void setTheme(Context c, String v) {
        sp(c).edit().putString("tema", v).apply();
    }

    /** 0.0.2: dashcam in marcia (spenta di serie). */
    static boolean dashcam(Context c) {
        return sp(c).getBoolean("dashcam", false);
    }

    static void setDashcam(Context c, boolean v) {
        sp(c).edit().putBoolean("dashcam", v).apply();
    }

    /** 0.0.2: eventi della dashcam (urti, Salva evento) sulla chiavetta invece che nella memoria interna. */
    static boolean eventsOnUsb(Context c) {
        return sp(c).getBoolean("eventiUsb", false);
    }

    static void setEventsOnUsb(Context c, boolean v) {
        sp(c).edit().putBoolean("eventiUsb", v).apply();
    }

    /** 0.0.2: pulsante "Salva evento" sopra le altre app mentre la dashcam registra. */
    static boolean saveButton(Context c) {
        return sp(c).getBoolean("pulsanteEvento", true);
    }

    static void setSaveButton(Context c, boolean v) {
        sp(c).edit().putBoolean("pulsanteEvento", v).apply();
    }

    /** Riepilogo dell'ultima sentinella da mostrare al ritorno ("" = niente da mostrare). */
    static String sentinelSummary(Context c) {
        return sp(c).getString("sentRiepilogo", "");
    }

    static void setSentinelSummary(Context c, String v) {
        sp(c).edit().putString("sentRiepilogo", v).commit();
    }

    /** Ultimo controllo degli aggiornamenti (ms) e versione trovata. */
    static long updateCheckedAt(Context c) {
        return sp(c).getLong("aggQuando", 0);
    }

    static void setUpdateChecked(Context c, long t) {
        sp(c).edit().putLong("aggQuando", t).apply();
    }

    /** Versione su cui è già stato fatto il test automatico. */
    static String testedVersion(Context c) {
        return sp(c).getString("testFatto", "");
    }

    static void setTestedVersion(Context c, String v) {
        sp(c).edit().putString("testFatto", v).apply();
    }

    // ---------------------------------------------------------------- protezione del motore

    /** Avvio del motore in corso (se resta true al riavvio dell'app, l'avvio precedente è andato in crash). */
    static boolean engineStarting(Context c) {
        return sp(c).getBoolean("motoreInAvvio", false);
    }

    static void setEngineStarting(Context c, boolean v) {
        sp(c).edit().putBoolean("motoreInAvvio", v).commit();
    }

    /**
     * Motore bloccato dopo un errore: in retromarcia torna l'originale finché l'utente non riprova
     * (impostazioni → Riprova MG4 Vista).
     */
    static boolean engineBlocked(Context c) {
        return sp(c).getBoolean("motoreBloccato", false);
    }

    static String engineError(Context c) {
        return sp(c).getString("motoreErrore", "");
    }

    static void blockEngine(Context c, String why) {
        sp(c).edit().putBoolean("motoreBloccato", true).putString("motoreErrore", why).commit();
        log(c, "motore bloccato: " + why);
    }

    static void unblockEngine(Context c) {
        sp(c).edit().putBoolean("motoreBloccato", false).putString("motoreErrore", "").putBoolean("motoreInAvvio", false).commit();
    }

    /** 0.0.1: conta i crash Java degli ultimi 10 minuti (compreso questo). */
    static int noteCrash(Context c) {
        SharedPreferences p = sp(c);
        long now = System.currentTimeMillis(), first = p.getLong("crashDa", 0);
        int n = now - first > 600_000 ? 1 : p.getInt("crashN", 0) + 1;
        p.edit().putLong("crashDa", n == 1 ? now : first).putInt("crashN", n).commit();
        return n;
    }

    static void setEngineOk(Context c, String info) {
        sp(c).edit().putString("motoreOk", info).apply();
    }

    static String engineOk(Context c) {
        return sp(c).getString("motoreOk", "");
    }

    static String installId(Context c) {
        SharedPreferences s = sp(c);
        String id = s.getString("installazione", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString().substring(0, 8);
            s.edit().putString("installazione", id).apply();
        }
        return id;
    }

    // ---------------------------------------------------------------- diagnostica

    /** Riga di stato "chiave = valore" (360.originale, 360.ripiego, verifica.originale …): log di Android e diagnostica. */
    static void put(Context c, String key, String value) {
        log(c, key + " = " + value);
    }

    static void log(Context c, String msg) {
        String line = new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date()) + "  " + msg;
        Log.i(TAG, msg);
        synchronized (LINES) {
            LINES.addLast(line);
            while (LINES.size() > MAX_LINES) LINES.removeFirst();
        }
        if (c == null) return;
        try {
            File f = new File(c.getApplicationContext().createDeviceProtectedStorageContext().getFilesDir(), "diagnostica.txt");
            if (f.length() > 256 * 1024) trim(f);
            try (FileOutputStream o = new FileOutputStream(f, true)) {
                o.write((line + "\n").getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void trim(File f) {
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            long len = r.length();
            byte[] b = new byte[(int) Math.min(len, 128 * 1024)];
            r.seek(len - b.length);
            r.readFully(b);
            r.setLength(0);
            r.write(b);
        } catch (Throwable ignored) {
        }
    }

    /** Testo completo della diagnostica (intestazione + ultime righe). */
    static String text(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("MG4 Vista ").append(version(c)).append(" (com.mg4.cam360)\n");
        sb.append("modello: ").append(Model.get(c)).append(" (").append(Model.how(c)).append(")\n");
        sb.append("software: ").append(Model.software()).append('\n');
        sb.append("dotazione: ").append(Dotazione.describe(c)).append('\n');
        sb.append("360 originale: ").append(Original.describe(c)).append('\n');
        sb.append("retrocamera originale: ").append(Original.describeEvs(c)).append('\n');
        sb.append("stato originale: ").append(Original.status(c)).append('\n');
        sb.append("retromarcia apre: ").append(Convivenza.reverseOpens(c)).append('\n');
        sb.append("sterzo: ").append(Sterzo.describe(c)).append('\n');
        sb.append("avviso di sicurezza: ").append(Avviso.describe(c)).append('\n');
        sb.append("motore: ").append(engineBlocked(c) ? "BLOCCATO (" + engineError(c) + ")" : "ok")
                .append(", ultimo avvio riuscito: ").append(engineOk(c)).append('\n');
        sb.append("colore auto: ").append(carColor(c)).append(" (codice ").append(CarLook.colorCode()).append(")\n");
        sb.append("lingua: ").append(language(c)).append(", installazione: ").append(installId(c)).append("\n\n");
        try {
            File f = new File(c.getApplicationContext().createDeviceProtectedStorageContext().getFilesDir(), "diagnostica.txt");
            if (f.exists()) {
                byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
                int from = Math.max(0, b.length - 60 * 1024);
                sb.append(new String(b, from, b.length - from, "UTF-8"));
            } else {
                synchronized (LINES) {
                    for (String l : LINES) sb.append(l).append('\n');
                }
            }
        } catch (Throwable e) {
            sb.append("(diagnostica non leggibile: ").append(e).append(")\n");
        }
        return sb.toString();
    }

    static void markSent() {
        synchronized (LINES) {
            sentMark = LINES.size();
        }
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable e) {
            return "?";
        }
    }
}
