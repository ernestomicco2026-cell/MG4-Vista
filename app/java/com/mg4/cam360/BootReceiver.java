package com.mg4.cam360;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * All'accensione e dopo un aggiornamento: prima l'originale torna com'era (presa lasciata, componenti a DEFAULT),
 * poi parte il servizio, che la riprende solo dopo aver controllato che MG4 Vista sia sana.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String a = i == null ? "" : i.getAction();
        Original.repair(c, Intent.ACTION_MY_PACKAGE_REPLACED.equals(a) ? "aggiornamento di MG4 Vista" : "accensione");
        // un crash blocca MG4 Vista solo fino alla prossima accensione o al prossimo aggiornamento (gli errori di
        // librerie/calibrazione restano finché non si riprova dalle impostazioni)
        if (Store.engineBlocked(c) && Store.engineError(c).startsWith("arresto")) {
            Store.log(c, "nuova accensione o aggiornamento: riprovo MG4 Vista dopo il crash precedente");
            Store.unblockEngine(c);
        }
        ReverseService.start(c, a == null ? "avvio" : a.substring(a.lastIndexOf('.') + 1));
        Risveglio.schedule(c);
    }
}
