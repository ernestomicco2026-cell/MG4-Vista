package com.mg4.cam360;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 0.0.1: comandi all'auto che servono alla sentinella, solo quelli verificabili.
 * <ul>
 *   <li><b>servizio veicolo SAIC</b> (com.saicmotor.service.vehicle, SWI68 e SWI133): batteria, clima acceso/spento e
 *       spegnimento della vettura, con le stesse chiamate che usa il launcher MG4 (Spegni la vettura dalla 1.0.5,
 *       batteria e clima da sempre): IHubService → sotto-servizi vehiclecharging, aircondition, vehiclesetting,
 *       vehiclecondition;</li>
 *   <li><b>chiusura porte</b>: proprietà del CarService 0x11403800 (zona 0x1000000), la stessa del riquadro "Lock"
 *       del pannello originale; si chiude soltanto, mai si apre, e si rilegge sempre dopo.</li>
 * </ul>
 * Sulle SWI69/SWI132 (caradapter) in questa versione batteria e spegnimento non ci sono: la sentinella lì si nasconde
 * (requisito mancante), non si finge.
 */
final class Veicolo {
    private static final String PKG = "com.saicmotor.service.vehicle";
    private static final String ACTION = "com.saicmotor.service.vehicle.VehicleService";
    private static final String HUB = "com.saicmotor.sdk.vehiclesettings.IHubService";
    private static final int HUB_GET_SERVICE = 1;
    private static final String CHG = "com.saicmotor.sdk.vehiclesettings.IVehicleChargingService";
    private static final int CHG_SOC = 3;
    private static final String AC = "com.saicmotor.sdk.vehiclesettings.IAirConditionService";
    private static final int AC_OPEN_POWER = 5, AC_CLOSE_POWER = 6, AC_GET_POWER = 53;
    private static final String SET = "com.saicmotor.sdk.vehiclesettings.IVehicleSettingService";
    private static final int SET_GET_POWER_MODE = 172, SET_SET_POWER_MODE = 173, POWER_OFF = 2;
    private static final String COND = "com.saicmotor.sdk.vehiclesettings.IVehicleConditionService";
    private static final int COND_SPEED = 3, COND_GEAR = 5;
    static final int LOCK_PROP = 0x11403800, LOCK_AREA = 0x1000000, LOCK_ON = 1;

    // 0.0.7: seconda fonte della batteria, CarBMSManager (ID di MG4 Energia, CarBackend: identici su SWI69 R45 e SWI132 R43)
    static final int BMS_PACK_SOC = 0x2160f404, BMS_PACK_SOC_V = 0x2120f422;
    static final String SRC_SAIC = "servizio veicolo SAIC", SRC_BMS = "CarBMSManager";

    private final Context ctx;
    private final CarData car;
    private volatile String socSource = "", socTried = "";
    private volatile IBinder hub;
    private ServiceConnection conn;

    Veicolo(Context c) {
        this(c, null);
    }

    /** 0.0.7: con i dati dell'auto, per la seconda fonte della batteria (CarBMSManager). */
    Veicolo(Context c, CarData car) {
        ctx = c.getApplicationContext();
        this.car = car;
    }

    /** true se il servizio veicolo SAIC è collegato (clima e spegnimento passano solo da lì). */
    boolean saic() {
        return hub != null;
    }

    /** Si collega al servizio veicolo SAIC (attesa massima 3 s). false se non c'è (SWI69/SWI132). */
    boolean connect() {
        if (hub != null && hub.isBinderAlive()) return true;
        if (!Model.saic(ctx)) return false;
        CountDownLatch ok = new CountDownLatch(1);
        conn = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName n, IBinder b) {
                hub = b;
                ok.countDown();
            }

            @Override
            public void onServiceDisconnected(ComponentName n) {
                hub = null;
            }
        };
        try {
            if (!ctx.bindService(new Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE)) return false;
            ok.await(3, TimeUnit.SECONDS);
        } catch (Throwable e) {
            return false;
        }
        return hub != null;
    }

    void disconnect() {
        try {
            if (conn != null) ctx.unbindService(conn);
        } catch (Throwable ignored) {
        }
        conn = null;
        hub = null;
    }

    private IBinder sub(String name) {
        IBinder h = hub;
        if (h == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(HUB);
            d.writeString(name);
            h.transact(HUB_GET_SERVICE, d, r, 0);
            r.readException();
            return r.readStrongBinder();
        } catch (Throwable e) {
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private interface Out {
        Object read(Parcel p);
    }

    private Object call(String service, String descriptor, int code, Integer arg, Out out) {
        IBinder b = sub(service);
        if (b == null) return null;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(descriptor);
            if (arg != null) d.writeInt(arg);
            b.transact(code, d, r, 0);
            r.readException();
            return out == null ? Boolean.TRUE : out.read(r);
        } catch (Throwable e) {
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /**
     * Batteria in %, NaN se non leggibile. 0.0.7: prima il servizio veicolo SAIC (SWI68/SWI133), poi il CarBMSManager
     * (SWI69/SWI132, e ripiego sulle altre), con il valore solo se la sua validità dice «valido», come MG4 Energia.
     */
    float soc() {
        StringBuilder tried = new StringBuilder();
        if (hub != null) {
            Object v = call("vehiclecharging", CHG, CHG_SOC, null, Parcel::readFloat);
            if (v instanceof Float && (Float) v >= 0 && (Float) v <= 100) {
                socSource = SRC_SAIC;
                return (Float) v;
            }
            tried.append(SRC_SAIC).append(v == null ? ": nessuna risposta" : ": " + v);
        }
        if (car != null && car.ready()) {
            Object v = car.bms(Float.class, BMS_PACK_SOC);
            Object valid = car.bms(Boolean.class, BMS_PACK_SOC_V);   // true = NON valido (come EvCharge)
            if (v instanceof Float && (Float) v >= 0 && (Float) v <= 100 && Boolean.FALSE.equals(valid)) {
                socSource = SRC_BMS;
                return (Float) v;
            }
            tried.append(tried.length() == 0 ? "" : ", ").append(SRC_BMS).append(v == null ? ": nessuna risposta" : ": " + v + " (validità " + valid + ")");
        } else tried.append(tried.length() == 0 ? "" : ", ").append(SRC_BMS).append(": CarService non pronto");
        socTried = tried.toString();
        return Float.NaN;
    }

    /**
     * 0.0.7: subito dopo il collegamento il valore spesso non è ancora arrivato (log SWI68: «mancano: [lettura della
     * batteria]» a caso): si rilegge a passi di 300 ms fino a {@code maxMs} prima di dichiararlo mancante.
     */
    float socWait(long maxMs) {
        long t0 = android.os.SystemClock.elapsedRealtime();
        while (true) {
            float v = soc();
            if (!Float.isNaN(v)) return v;
            if (android.os.SystemClock.elapsedRealtime() - t0 >= maxMs) return Float.NaN;
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                return Float.NaN;
            }
        }
    }

    /** Fonte che ha risposto all'ultima lettura riuscita. */
    String socSource() {
        return socSource;
    }

    /** Cosa hanno risposto le fonti all'ultima lettura non riuscita. */
    String socTried() {
        return socTried;
    }

    /** Clima: 1 acceso, 0 spento, -1 non leggibile. */
    int climate() {
        Object v = call("aircondition", AC, AC_GET_POWER, null, Parcel::readInt);
        return v instanceof Integer ? ((Integer) v == 1 ? 1 : 0) : -1;
    }

    boolean setClimate(boolean on) {
        return call("aircondition", AC, on ? AC_OPEN_POWER : AC_CLOSE_POWER, null, null) != null;
    }

    /** Spegnimento della vettura disponibile (il servizio risponde). */
    boolean powerOffAvailable() {
        return call("vehiclesetting", SET, SET_GET_POWER_MODE, null, Parcel::readInt) instanceof Integer;
    }

    /**
     * Spegne la vettura, solo in P e ferma: marcia e velocità si rileggono subito prima (il firmware non lo controlla).
     * Esito per il log.
     */
    String powerOff() {
        // 0.0.7: senza il servizio veicolo SAIC (SWI69/SWI132) non c'è una strada sicura: nessun comando, solo log
        if (hub == null) return "non disponibile su " + Model.get(ctx) + " (nessun comando inviato)";
        Object g = call("vehiclecondition", COND, COND_GEAR, null, Parcel::readInt);
        Object s = call("vehiclecondition", COND, COND_SPEED, null, Parcel::readFloat);
        if (!(g instanceof Integer) || (Integer) g != 1 || !(s instanceof Float) || Math.abs((Float) s) >= 1f)
            return "non inviato (marcia " + g + ", velocità " + s + ")";
        return call("vehiclesetting", SET, SET_SET_POWER_MODE, POWER_OFF, null) != null ? "inviato" : "errore";
    }

    // ---------------------------------------------------------------- porte (CarService)

    /** Porte chiuse a chiave: 1 sì, 0 no, -1 non leggibile. */
    static int locked(CarData car) {
        int v = car.getIntArea(LOCK_PROP, LOCK_AREA);
        return v == CarData.NONE ? -1 : v > 0 ? 1 : 0;
    }

    /** Chiude le porte (mai le apre). true se il comando è partito: lo stato vero lo dice la rilettura. */
    static boolean lock(CarData car) {
        return car.setIntArea(LOCK_PROP, LOCK_AREA, LOCK_ON);
    }
}
