package com.mg4.cam360;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 0.0.1: com.mg4.cam360.INVIA_LOG (proposta di MG4 Collaudo): manda la diagnostica senza tocchi. Protetto dal
 * permesso signature com.mg4.cam360.permission.COLLAUDO (solo app con la firma platform). Riga log.invio.
 */
public final class LogReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        Context ctx = c.getApplicationContext();
        PendingResult pr = goAsync();
        LogSend.send(ctx, "collaudo", r -> {
            Store.put(ctx, "log.invio", r);
            pr.finish();
        });
    }
}
