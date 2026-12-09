package com.mg4.cam360;

import android.content.Context;

/**
 * 0.0.6: verso dello sterzo.
 * <ul>
 *   <li>migrazione una volta sola: chi aveva acceso «Inverti sterzo» con la 0.0.5 per raddrizzare le linee (che erano
 *       al contrario), con la 0.0.6 le ritroverebbe al contrario un'altra volta. Al primo avvio si rimette a spento;</li>
 *   <li>prova del verso una volta per viaggio, solo lettura: con la freccia accesa (1 sinistra, 2 destra) e il volante
 *       oltre 30° il segno dell'angolo deve essere quello delle MG4 (sinistra positivo). Se per 3 viaggi di fila risulta
 *       opposto non si cambia niente da soli: log e riga nella diagnostica, decide Ernesto.</li>
 * </ul>
 */
final class Sterzo {
    static final float MIN_DEG = 30f;
    private static volatile boolean checkedThisTrip;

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
    }

    static boolean checked() {
        return checkedThisTrip;
    }

    /** Chiamata dal servizio a ogni giro con la freccia e l'angolo letti dall'auto. */
    static void check(Context c, int lamp, float deg) {
        if (checkedThisTrip || (lamp != 1 && lamp != 2) || Float.isNaN(deg) || Math.abs(deg) <= MIN_DEG) return;
        checkedThisTrip = true;
        boolean right = lamp == 2;
        // verso MG4: volante a sinistra positivo, a destra negativo
        boolean mg4 = right ? deg < 0 : deg > 0;
        String what = "freccia " + (right ? "dx" : "sx") + ", angolo " + (deg > 0 ? "+" : "") + Math.round(deg) + "°";
        int streak = mg4 ? 0 : Store.sp(c).getInt("sterzoOpposto", 0) + 1;
        Store.sp(c).edit().putInt("sterzoOpposto", streak).apply();
        if (mg4) Store.put(c, "sterzo.verifica", "✓ " + what + " → verso MG4 confermato");
        else Store.put(c, "sterzo.verifica", "✗ " + what + ": verso opposto su questo firmware (" + Model.get(c) + ", "
                + Model.software() + ")" + (streak >= 3 ? " · " + streak + " viaggi di fila: da valutare «Inverti sterzo» (non cambio niente da solo)" : ""));
    }

    /** Riga per la diagnostica. */
    static String describe(Context c) {
        int streak = Store.sp(c).getInt("sterzoOpposto", 0);
        return "verso MG4 (sinistra positivo)" + (Store.steerInvert(c) ? ", «Inverti sterzo» ACCESO" : "")
                + (streak >= 3 ? " · ✗ verso opposto per " + streak + " viaggi di fila: da valutare" : "");
    }
}
