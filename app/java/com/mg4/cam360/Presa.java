package com.mg4.cam360;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 0.0.8: «lascia la presa» per MG4 Store (prima di disinstallare MG4 Vista) e MG4 Task Manager (prima di chiuderla a
 * forza). Contratto in docs/RILASCIA.md.
 * <p>
 * Azione {@code com.mg4.cam360.action.LASCIA_PRESA}, protetta dal permesso di firma {@code com.mg4.cam360.permission.PRESA}.
 * Fa quello che fa il pulsante Disinstalla di MG4 Vista: ricevitore della retromarcia dell'originale a DEFAULT e, se
 * non c'è un'altra app 360 che lo spieghi, tutti i pezzi delle app originali a DEFAULT; la guardia non riapre niente.
 * Dalla 0.0.5 MG4 Vista non spegne più il ricevitore ({@link Original#TAKE_DISABLED}): la richiesta serve a togliere
 * una presa rimasta da versioni vecchie o pezzi spenti senza padrone, e a dire con certezza che dopo la disinstallazione
 * la retromarcia apre l'originale.
 * <p>
 * Risposta: broadcast ordinato (codice 1 = ricevitore acceso, 0 = no; dati = frase per il log) e, se c'è l'extra
 * {@code risposta} (PendingIntent), lo stesso esito negli extra {@code esito} ("ok"/"errore") e {@code messaggio}.
 * Log verifica.presa.
 */
public final class Presa extends BroadcastReceiver {
    static final String ACTION = "com.mg4.cam360.action.LASCIA_PRESA";

    @Override
    public void onReceive(Context c, Intent i) {
        if (!ACTION.equals(i.getAction())) return;
        String who = i.getStringExtra("da");
        if (who == null || who.isEmpty() || !who.matches("[A-Za-z0-9._\\- ]{1,64}")) who = "app MG4";
        boolean ok;
        String msg;
        try {
            Guardia.markSession(c, 0);                 // una chiusura voluta: la guardia non deve aprire l'originale
            Motore.endAll(c, "lascia la presa (" + who + ")");
            int n = Original.repair(c, "lascia la presa, richiesta di " + who, true);
            boolean other = Convivenza.other(c) != null;
            ok = !Original.installed(c) || !Original.receiverOff(c) || other;
            msg = !Original.installed(c) ? "360 originale non installata: niente da lasciare"
                    : !Original.receiverOff(c) ? "ricevitore della retromarcia dell'originale acceso (DEFAULT)"
                    + (n > 0 ? " · " + n + " componenti rimessi a DEFAULT" : "")
                    : other ? "ricevitore spento da " + Convivenza.other(c) + ": lo gestisce lei"
                    : "ricevitore ancora spento";
        } catch (Throwable e) {
            ok = false;
            msg = "errore: " + e.getClass().getSimpleName();
        }
        Store.put(c, "verifica.presa", (ok ? "✓ " : "✗ ") + "lascia la presa (richiesta di " + who + "): " + msg);
        if (isOrderedBroadcast()) {
            setResultCode(ok ? 1 : 0);
            setResultData(msg);
        }
        PendingIntent reply = i.getParcelableExtra("risposta");
        if (reply != null) {
            try {
                reply.send(c, 0, new Intent().putExtra("esito", ok ? "ok" : "errore").putExtra("messaggio", msg));
            } catch (Throwable ignored) {
            }
        }
    }

    /** Riga per verifica.presa all'avvio. */
    static String describe(Context c) {
        if (!Original.installed(c)) return "— 360 originale non installata";
        String other = Convivenza.other(c);
        if (!Original.receiverOff(c))
            return "✓ ricevitore della retromarcia dell'originale acceso (MG4 Vista non lo spegne dalla 0.0.5) · «lascia la presa» pronto";
        if (other != null) return "— ricevitore spento da " + other + " (lo gestisce lei) · «lascia la presa» pronto";
        return "✗ ricevitore spento senza un'altra app: proposta di riaccensione · «lascia la presa» pronto";
    }
}
