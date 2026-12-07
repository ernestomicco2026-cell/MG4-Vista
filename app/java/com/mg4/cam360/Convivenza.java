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

    /**
     * 0.0.4: una sola riga chiara su chi si apre davvero in retromarcia (prima c'erano due righe in contraddizione:
     * «retromarcia a altra app» e «retromarcia a MG4 Vista: true», che era solo l'impostazione).
     */
    static String reverseOpens(Context c) {
        String o = other(c);
        int dot = Dotazione.get(c);
        if (o != null && otherOwnsReverse(c)) return "l'altra app " + otherLabel(c) + " (" + o + "); MG4 Vista si apre solo a mano";
        String also = o != null ? " (c'è anche " + o + ", retromarcia scelta per MG4 Vista)" : "";
        if (dot == Dotazione.REAR) return "la retrocamera originale (MG4 Vista non la sostituisce in retromarcia)" + also;
        if (dot != Dotazione.D360) return "l'app originale (telecamera non riconosciuta)" + also;
        if (!Store.takeover(c)) return "la 360 originale (retromarcia a MG4 Vista spenta nelle impostazioni)" + also;
        if (Store.engineBlocked(c)) return "la 360 originale (motore di MG4 Vista bloccato: " + Store.engineError(c) + ")" + also;
        return "MG4 Vista (la 360 originale se MG4 Vista non parte entro 2 s)" + also;
    }
}
