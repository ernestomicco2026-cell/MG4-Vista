package com.mg4.cam360;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * 0.0.1: convivenza con un'altra app delle telecamere.
 * <p>
 * L'altra app "MG4 Vista" (com.drivehub.kamera, di un altro sviluppatore) e MG4 Camera Mod (com.mg4mod.view360) prendono
 * anche loro la retromarcia, spegnendo pezzi dell'app originale. Se una è installata MG4 Vista non le contende la
 * retromarcia: di serie lascia fare a lei e lo dice nelle impostazioni (Retromarcia → Telecamera in retromarcia), dove
 * si può scegliere MG4 Vista. Con l'altra app scelta MG4 Vista non spegne niente dell'originale, non apre la
 * telecamera da sola (retromarcia, freccia, ostacolo) e non tocca lo stato dei componenti dell'originale (può averli
 * spenti lei apposta): si apre solo a mano.
 */
final class Convivenza {
    /** Altre app conosciute che prendono la retromarcia. */
    static final String[] OTHERS = {"com.drivehub.kamera", "com.mg4mod.view360"};

    private static volatile String lastLog = "";

    private Convivenza() {
    }

    /** Pacchetto dell'altra app installata, null se non ce n'è. */
    static String other(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String p : OTHERS) {
            try {
                pm.getApplicationInfo(p, 0);
                return p;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** Nome dell'altra app come lo mostra Android (per le impostazioni). */
    static String otherLabel(Context c) {
        String p = other(c);
        if (p == null) return "";
        try {
            PackageManager pm = c.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(p, 0)));
        } catch (Throwable e) {
            return p;
        }
    }

    /** true se la retromarcia è dell'altra app (installata e non scelta MG4 Vista). */
    static boolean otherOwnsReverse(Context c) {
        String o = other(c);
        if (o == null) return false;
        boolean other = !Store.REVERSE_VISTA.equals(Store.reverseOwner(c));
        String line = o + " installata · retromarcia a: " + (other ? "altra app" : "MG4 Vista")
                + (Store.REVERSE_UNSET.equals(Store.reverseOwner(c)) ? " (scelta predefinita)" : " (scelta dall'utente)");
        if (!line.equals(lastLog)) {
            lastLog = line;
            Store.put(c, "360.convivenza", line);
        }
        return other;
    }

    static String describe(Context c) {
        String o = other(c);
        if (o == null) return "nessuna altra app delle telecamere";
        return o + " · retromarcia a " + (otherOwnsReverse(c) ? "altra app" : "MG4 Vista");
    }
}
