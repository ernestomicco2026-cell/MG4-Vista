package com.mg4.cam360;

import android.content.Context;

/**
 * 0.0.6: verso dello sterzo.
 * <ul>
 *   <li>migrazione una volta sola: chi aveva acceso «Inverti sterzo» con la 0.0.5 per raddrizzare le linee (che erano
 *       al contrario), con la 0.0.6 le ritroverebbe al contrario un'altra volta. Al primo avvio si rimette a spento;</li>
 *   <li>prova del verso una volta per viaggio, solo lettura: con la freccia accesa (1 sinistra, 2 destra) il segno
 *       dell'angolo deve essere quello delle MG4 (sinistra positivo). 0.0.7: conta solo con il volante oltre 90°, sotto
 *       i 20 km/h, freccia accesa e angolo fermo da almeno 1 s (log 4dfcf430 del 09/12: ✗ con +32°, ruote che
 *       tornavano dritte). ✗ solo dopo 3 viaggi di fila opposti; conteggi nella diagnostica. Mai un cambio da soli.</li>
 * </ul>
 */
final class Sterzo {
    /** 0.0.7: la prova conta solo così (prima bastavano 30°: freccia accesa con le ruote che tornavano dritte). */
    static final float MIN_DEG = 90f, MAX_SPEED = 20f, STABLE_DEG = 10f;
    static final long LAMP_MS = 1000, STABLE_MS = 1000;
    static final int OPPOSITE_TRIPS = 3;
    private static volatile boolean checkedThisTrip;
    private static final Prova prova = new Prova();

    private Sterzo() {
    }

    static void migrate(Context c) {
        try {
            if (Store.sp(c).getBoolean("sterzoVerso2", false)) return;
            boolean was = Store.steerInvert(c);
            Store.sp(c).edit().putBoolean("sterzoInvertito", false).putBoolean("sterzoVerso2", true).apply();
            Store.put(c, "sterzo.migrazione", was ? "inversione azzerata (era accesa)" : "niente da fare");
        } catch (Throwable e) {
            Store.log(c, "sterzo.migrazione: non riuscita " + e);
        }
    }

    /** Nuovo viaggio (avvio del servizio, risveglio, spegnimento): la prova si rifà una volta. */
    static void newTrip() {
        checkedThisTrip = false;
        synchronized (prova) {
            prova.reset();
        }
    }

    static boolean checked() {
        return checkedThisTrip;
    }

    /**
     * Prova del verso, senza Android (provata in test/sterzo.py). Conta solo con la freccia accesa da almeno 1 s,
     * |angolo| oltre 90°, velocità sotto 20 km/h e angolo fermo (entro 10°) da almeno 1 s.
     */
    static final class Prova {
        private int lamp;
        private long lampSince = -1, stableSince = -1;
        private float ref = Float.NaN;

        void reset() {
            lamp = 0;
            lampSince = stableSince = -1;
            ref = Float.NaN;
        }

        /** Esito: 0 niente ancora, 1 verso MG4, -1 verso opposto. */
        int feed(int l, float deg, float speed, long t) {
            if (l != lamp) {
                lamp = l;
                lampSince = t;
            }
            if (Float.isNaN(deg) || Float.isNaN(ref) || Math.abs(deg - ref) > STABLE_DEG) {
                ref = deg;
                stableSince = t;
            }
            if ((l != 1 && l != 2) || Float.isNaN(deg) || Math.abs(deg) <= MIN_DEG) return 0;
            if (Float.isNaN(speed) || Math.abs(speed) >= MAX_SPEED) return 0;
            if (t - lampSince < LAMP_MS || t - stableSince < STABLE_MS) return 0;
            boolean right = l == 2;
            // verso MG4: volante a sinistra positivo, a destra negativo
            return (right ? deg < 0 : deg > 0) ? 1 : -1;
        }
    }

    /** Chiamata dal servizio a ogni giro con freccia, angolo e velocità letti dall'auto. */
    static void check(Context c, int lamp, float deg, float speed) {
        if (checkedThisTrip) return;
        int r;
        synchronized (prova) {
            r = prova.feed(lamp, deg, speed, android.os.SystemClock.elapsedRealtime());
        }
        if (r == 0) return;
        checkedThisTrip = true;
        boolean mg4 = r > 0;
        String what = "freccia " + (lamp == 2 ? "dx" : "sx") + ", angolo " + (deg > 0 ? "+" : "") + Math.round(deg) + "°, "
                + Math.round(Math.abs(speed)) + " km/h";
        android.content.SharedPreferences sp = Store.sp(c);
        int streak = mg4 ? 0 : sp.getInt("sterzoOpposto", 0) + 1;
        int yes = sp.getInt("sterzoConfermato", 0) + (mg4 ? 1 : 0), no = sp.getInt("sterzoOppostoTot", 0) + (mg4 ? 0 : 1);
        sp.edit().putInt("sterzoOpposto", streak).putInt("sterzoConfermato", yes).putInt("sterzoOppostoTot", no).apply();
        if (mg4) Store.put(c, "sterzo.verifica", "✓ " + what + " → verso MG4 confermato (" + counts(yes, no) + ")");
        else if (streak < OPPOSITE_TRIPS)
            Store.put(c, "sterzo.verifica", "? " + what + ": verso opposto in questo viaggio (" + streak + " di " + OPPOSITE_TRIPS
                    + " di fila, non conta ancora · " + counts(yes, no) + ")");
        else Store.put(c, "sterzo.verifica", "✗ " + what + ": verso opposto su questo firmware (" + Model.get(c) + ", "
                + Model.software() + ") · " + streak + " viaggi di fila: da valutare «Inverti sterzo» (non cambio niente da solo) · "
                + counts(yes, no));
    }

    private static String counts(int yes, int no) {
        return "verso MG4 confermato " + yes + (yes == 1 ? " volta" : " volte") + ", opposto " + no;
    }

    /** Riga per la diagnostica. */
    static String describe(Context c) {
        android.content.SharedPreferences sp = Store.sp(c);
        int streak = sp.getInt("sterzoOpposto", 0);
        return "verso MG4 (sinistra positivo)" + (Store.steerInvert(c) ? ", «Inverti sterzo» ACCESO" : "")
                + " · " + counts(sp.getInt("sterzoConfermato", 0), sp.getInt("sterzoOppostoTot", 0))
                + (streak >= OPPOSITE_TRIPS ? " · ✗ verso opposto per " + streak + " viaggi di fila: da valutare" : "");
    }
}
