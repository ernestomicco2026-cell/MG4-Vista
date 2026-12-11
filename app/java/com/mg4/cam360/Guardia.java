package com.mg4.cam360;

import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

import java.io.File;
import java.nio.file.Files;

/**
 * 0.0.1: la guardia della telecamera originale, in un processo a parte (":guardia", piccolo, senza librerie
 * native né telecamere).
 * <p>
 * Il servizio della retromarcia (processo principale) si collega alla guardia e le passa un suo "gettone" Binder. Se il
 * processo principale muore all'improvviso (crash nativo nel motore delle telecamere, processo ucciso, memoria) la
 * guardia se ne accorge subito (morte del gettone) e:
 * <ol>
 *   <li>lascia la presa sull'originale (ricevitore della retromarcia a DEFAULT);</li>
 *   <li>se in quel momento MG4 Vista mostrava la telecamera aperta dall'auto (retromarcia, freccia: file
 *       {@link #SESSION_FILE} aggiornato negli ultimi 20 s) apre subito la telecamera originale, così non resta
 *       uno schermo nero.</li>
 * </ol>
 * Chiusura normale: il servizio dice prima "chiusura pulita" (transazione {@link #T_CLEAN}) e lascia lui la presa.
 */
public final class Guardia extends Service {
    static final int T_TOKEN = IBinder.FIRST_CALL_TRANSACTION, T_CLEAN = IBinder.FIRST_CALL_TRANSACTION + 1;
    static final String DESCRIPTOR = "com.mg4.cam360.Guardia";
    /** Telecamera aperta dall'auto in corso: "<ms> <vista originale>" (lo scrive la schermata, ogni secondo). */
    static final String SESSION_FILE = "sessione-telecamera";

    private volatile boolean clean;
    /** 0.0.8: processo principale (chi ha mandato il gettone), per riconoscere il segno del motore che era suo. */
    private volatile int mainPid = -1;
    private IBinder token;

    private final IBinder.DeathRecipient death = () -> onMainDied("processo principale terminato all'improvviso");

    private final Binder binder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == T_TOKEN) {
                data.enforceInterface(DESCRIPTOR);
                IBinder t = data.readStrongBinder();
                mainPid = Binder.getCallingPid();
                clean = false;
                synchronized (Guardia.this) {
                    if (token != null) token.unlinkToDeath(death, 0);
                    token = t;
                    if (t != null) t.linkToDeath(death, 0);
                }
                if (reply != null) reply.writeNoException();
                return true;
            }
            if (code == T_CLEAN) {
                data.enforceInterface(DESCRIPTOR);
                clean = true;
                if (reply != null) reply.writeNoException();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // anche quando il cliente muore il sistema stacca il collegamento: seconda via, oltre al gettone
        if (!clean) onMainDied("collegamento con il servizio perso");
        return false;
    }

    private synchronized void onMainDied(String why) {
        if (clean) return;
        clean = true;   // una volta sola
        Context c = getApplicationContext();
        Store.put(c, "360.ripiego", "guardia: " + why);
        // 0.0.8: il processo principale è morto (non una chiusura normale) mentre il motore partiva: prova di crash
        Motore.guardSawDeath(c, mainPid);
        Original.release(c, "guardia: " + why);
        int mode = recentSession(c);
        if (mode > 0 && Original.installed(c)) Original.open(c, mode, "MG4 Vista si è chiusa mentre mostrava la telecamera");
    }

    /** Vista originale da riaprire (1 retro, 2 sx, 3 dx) se una sessione dall'auto era in corso, altrimenti 0. */
    static int recentSession(Context c) {
        try {
            File f = new File(c.createDeviceProtectedStorageContext().getFilesDir(), SESSION_FILE);
            if (!f.exists()) return 0;
            String[] p = new String(Files.readAllBytes(f.toPath()), "UTF-8").trim().split(" ");
            long t = Long.parseLong(p[0]);
            if (System.currentTimeMillis() - t > 20_000) return 0;
            return Integer.parseInt(p[1]);
        } catch (Throwable e) {
            return 0;
        }
    }

    /** La schermata segna la sessione aperta dall'auto (mode > 0) o la chiude (mode 0). */
    static void markSession(Context c, int mode) {
        try {
            File f = new File(c.createDeviceProtectedStorageContext().getFilesDir(), SESSION_FILE);
            if (mode <= 0) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                return;
            }
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
                o.write((System.currentTimeMillis() + " " + mode).getBytes("UTF-8"));
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- lato del servizio (processo principale)

    /** Collegamento del servizio della retromarcia alla guardia. */
    static final class Link implements ServiceConnection {
        private final Context ctx;
        private final Binder myToken = new Binder();
        private volatile IBinder remote;
        private volatile boolean bound;

        Link(Context c) {
            ctx = c.getApplicationContext();
        }

        void bind() {
            try {
                bound = ctx.bindService(new Intent(ctx, Guardia.class), this,
                        Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT);
                if (!bound) Store.put(ctx, "360.originale", "guardia non avviata: la presa resta lasciata");
            } catch (Throwable e) {
                Store.put(ctx, "360.originale", "guardia non avviata: " + e);
            }
        }

        boolean ready() {
            IBinder r = remote;
            return r != null && r.isBinderAlive();
        }

        @Override
        public void onServiceConnected(ComponentName n, IBinder b) {
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(DESCRIPTOR);
                d.writeStrongBinder(myToken);
                b.transact(T_TOKEN, d, r, 0);
                r.readException();
                remote = b;
                Store.log(ctx, "guardia collegata");
            } catch (Throwable e) {
                Store.put(ctx, "360.originale", "guardia non raggiungibile: " + e);
            } finally {
                d.recycle();
                r.recycle();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName n) {
            // la guardia è morta: senza guardia la presa non si tiene (il servizio la lascia al prossimo giro)
            remote = null;
            Store.log(ctx, "guardia scollegata");
        }

        /** Chiusura normale: avvisa la guardia, poi si stacca. */
        void closeClean() {
            IBinder b = remote;
            if (b != null) {
                Parcel d = Parcel.obtain(), r = Parcel.obtain();
                try {
                    d.writeInterfaceToken(DESCRIPTOR);
                    b.transact(T_CLEAN, d, r, 0);
                    r.readException();
                } catch (Throwable ignored) {
                } finally {
                    d.recycle();
                    r.recycle();
                }
            }
            remote = null;
            if (bound) {
                try {
                    ctx.unbindService(this);
                } catch (Throwable ignored) {
                }
                bound = false;
            }
        }
    }
}
