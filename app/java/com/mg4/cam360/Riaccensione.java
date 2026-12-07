package com.mg4.cam360;

import android.content.Context;
import android.content.Intent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 0.0.4 (scelta di Ernesto del 07/12): riaccensione della 360 originale rimasta spenta da un'app che è stata tolta.
 * <p>
 * Caso: un'altra app 360 (MG4 Camera Mod, l'app 360 di jamakr4) spegne pezzi dell'originale e poi viene disinstallata;
 * l'originale resta spenta e senza MG4 Vista in retromarcia può non aprirsi più niente. Regole:
 * <ul>
 *   <li>se un'altra app 360 è ancora installata non si tocca niente (la gestisce lei);</li>
 *   <li>altrimenti, se l'originale ha pezzi spenti che non ha spento MG4 Vista, si mostra una finestra
 *       ({@link RiaccendiActivity}): «Riaccendi» / «Non ora». Si riaccende SOLO con l'ok;</li>
 *   <li>«Non ora» (o finestra chiusa senza scelta) si richiede al massimo una volta al giorno;</li>
 *   <li>la finestra non compare con l'auto in movimento, in retromarcia o con la schermata di MG4 Vista aperta: si
 *       aspetta il controllo successivo (il servizio controlla ogni minuto, all'avvio e quando si toglie un'app);</li>
 *   <li>dopo «Riaccendi» si controlla che ricevitore e schermata dell'originale siano attivi; se non lo sono una riga
 *       di log e un messaggio, nessun nuovo tentativo da soli.</li>
 * </ul>
 * Log: 360.originale.riaccesa (proposta, accettata / non ora, esito). Verifica: verifica.riaccensione.
 */
final class Riaccensione {
    static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** Richiesta di controllo (da repair/release, anche in BootReceiver o nella guardia): la vede il servizio. */
    static volatile boolean requested;
    /** La finestra è aperta. */
    static volatile boolean showing;

    private Riaccensione() {
    }

    static void request(Context c) {
        requested = true;
    }

    /** Pezzi spenti dell'originale che non ha spento MG4 Vista (vuoto = niente da riaccendere). */
    static List<String> offNotOurs(Context c) {
        List<String> out = new ArrayList<>();
        for (String s : Original.disabled(c, Original.PKG)) {
            if (s.endsWith("CarBroadcastReceiver") && Original.leaseHeld(c)) continue;   // presa di MG4 Vista
            out.add(s);
        }
        for (String s : Original.disabled(c, Original.EVS_PKG)) out.add("evs:" + s);
        return out;
    }

    /** Serve la proposta: pezzi spenti non nostri e nessun'altra app 360 che lo spieghi. */
    static boolean needed(Context c) {
        return Convivenza.other(c) == null && !offNotOurs(c).isEmpty();
    }

    /**
     * Controllo dal servizio (thread del servizio). Mostra la finestra se serve e se il momento è adatto.
     * Non fa niente all'auto: legge solo lo stato dei componenti.
     */
    static void check(Context c, String why) {
        requested = false;
        if (showing) return;
        if (Convivenza.other(c) != null) return;
        List<String> off = offNotOurs(c);
        if (off.isEmpty()) return;
        long now = System.currentTimeMillis(), later = Store.relightLaterAt(c);
        if (later > 0 && now - later < DAY_MS) return;                         // «Non ora»: una volta al giorno
        float sp = CarState.speed;
        if (Cam360Activity.visible || CarState.gear == CarData.GEAR_REVERSE || (!Float.isNaN(sp) && Math.abs(sp) > 3)) {
            requested = true;                                                  // momento non adatto: si riprova dopo
            return;
        }
        showing = true;
        Store.setRelight(c, now, "proposta (" + why + ")");
        Store.put(c, "360.originale.riaccesa", "proposta (" + why + "): spenti " + off + ", nessuna altra app 360 installata");
        try {
            c.startActivity(new Intent(c, RiaccendiActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) {
            showing = false;
            Store.put(c, "360.originale.riaccesa", "finestra non aperta: " + e);
        }
    }

    /** «Non ora» o finestra chiusa senza scelta. */
    static void later(Context c, String how) {
        showing = false;
        Store.setRelightLater(c, System.currentTimeMillis());
        Store.setRelight(c, System.currentTimeMillis(), how);
        Store.put(c, "360.originale.riaccesa", how + ": si richiede tra un giorno");
    }

    /** «Riaccendi»: una sola volta, poi controllo. Restituisce true se ricevitore e schermata sono attivi. */
    static boolean accept(Context c) {
        showing = false;
        Store.put(c, "360.originale.riaccesa", "accettata");
        int n;
        try {
            n = Original.relight(c);
        } catch (Throwable e) {
            n = -1;
        }
        boolean ok = !Original.receiverOff(c) && Original.screenOn(c);
        String out = ok ? "✓ riaccesa (" + n + " componenti rimessi a DEFAULT): ricevitore e schermata dell'originale attivi"
                : "✗ riaccensione non riuscita: " + (Original.receiverOff(c) ? "ricevitore ancora spento " : "")
                + (Original.screenOn(c) ? "" : "schermata ancora spenta ") + "(nessun nuovo tentativo da solo)";
        Store.setRelightLater(c, ok ? 0 : System.currentTimeMillis());   // non riuscita: nuova proposta solo tra un giorno
        Store.setRelight(c, System.currentTimeMillis(), out);
        Store.put(c, "360.originale.riaccesa", "esito: " + out);
        Store.put(c, "verifica.riaccensione", out);
        Verifiche.originale(c, Dotazione.get(c));
        Original.logStatus(c);
        return ok;
    }

    /** Riga per verifica.riaccensione (neutra se non serve). */
    static String verify(Context c) {
        String last = Store.relightLast(c);
        String tail = last.isEmpty() ? "" : " · ultima: " + last;
        String o = Convivenza.other(c);
        if (o != null) return "non serve: c'è " + o + ", l'originale la gestisce lei" + tail;
        List<String> off = offNotOurs(c);
        if (off.isEmpty()) return "non serve: originale attiva" + tail;
        return "proposta in attesa: spenti " + off + tail;
    }

    static String when(long t) {
        return t <= 0 ? "-" : new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date(t));
    }
}
