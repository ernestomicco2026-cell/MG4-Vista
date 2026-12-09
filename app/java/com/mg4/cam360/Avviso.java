package com.mg4.cam360;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 0.0.6: avviso di sicurezza ed esonero di responsabilità.
 * <p>
 * Finché l'avviso (testo versione {@link #VERSION}) non è accettato MG4 Vista resta in tutto e per tutto la telecamera
 * originale: non si mette davanti alla retromarcia, non apre viste dal tasto 360 o dalla freccia, non dà l'anteprima al
 * launcher, non registra. L'avviso si mostra solo ad auto ferma in P, aprendo l'app; in R si vede sempre la
 * telecamera originale, mai l'avviso al posto della telecamera.
 * <p>
 * Log avviso.sicurezza (mostrato / accettato / non accettato), diagnostica controllo.avviso.
 */
final class Avviso {
    /** Versione del testo: se cambia il testo si alza, e l'avviso si chiede di nuovo. */
    static final int VERSION = 1;

    private Avviso() {
    }

    static boolean accepted(Context c) {
        try {
            return Store.sp(c).getInt("avvisoVersione", 0) >= VERSION;
        } catch (Throwable e) {
            return false;
        }
    }

    static void accept(Context c) {
        long now = System.currentTimeMillis();
        Store.sp(c).edit().putInt("avvisoVersione", VERSION).putLong("avvisoData", now).apply();
        Store.put(c, "avviso.sicurezza", "accettato (testo v" + VERSION + ")");
        check(c);
    }

    static String acceptedOn(Context c) {
        long t = Store.sp(c).getLong("avvisoData", 0);
        return t <= 0 ? "" : new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(new Date(t));
    }

    /** Riga della diagnostica e del log controllo.avviso. */
    static String describe(Context c) {
        return accepted(c) ? "✓ accettato v" + VERSION + " il " + acceptedOn(c)
                : "— non ancora accettato: Vista non sostituisce l'originale";
    }

    static void check(Context c) {
        Store.put(c, "controllo.avviso", describe(c));
    }
}
