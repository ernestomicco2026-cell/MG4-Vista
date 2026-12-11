package com.mg4.cam360;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Dati dell'auto per la 360 (stessi ID dell'app originale, uguali su SWI68 e SWI132), letti dal CarService via
 * reflection (android.car non è nell'SDK). Ogni valore si prova con più manager, come li usa l'originale:
 * property → parkingassistance / lamp → sensor. Il primo che risponde si ricorda per quell'ID.
 */
final class CarData {
    // marcia (1 P, 2 R, 3 N, 4 D), velocità, angolo volante (±517°), accensione, freccia (0, 1 sx, 2 dx)
    static final int GEAR = 557847918, SPEED = 291504647, WHEEL_ANGLE = 559945059, IGNITION = 289412477, TURN_LAMP = 557880102;
    // sensori di parcheggio: stato (0 attivi, 2 guasto, 3 spenti), livello per settore (0 niente, 1 vicinissimo,
    // 2..6 vicino, 7..9 lontano), distanza minima in cm, traffico in arrivo dietro a sinistra / destra
    static final int PDC_STATUS = 557889904;
    static final int[] PDC_FRONT = {557889906, 557889907, 557889908, 557889909};
    static final int[] PDC_REAR = {557889910, 557889911, 557889912, 557889913};
    static final int PDC_FRONT_DIST = 557889914, PDC_REAR_DIST = 557889915;
    static final int RCTA_LEFT = 557889916, RCTA_RIGHT = 557889917;

    // gomme (grezzo: kPa, decimi di bar o millibar, come nel launcher), telecamera coperta, urto, accelerazione
    // longitudinale, accelerazione/frenata brusca, freno di stazionamento, rimorchio (0.2.3: letti dal test automatico)
    static final int TIRE_FL = 557847891, TIRE_FR = 557847892, TIRE_RL = 557847893, TIRE_RR = 557847894;
    static final int CAMERA_SHELTER = 557847912, CRASH = 557847954, ACCEL = 559945057, FAST_ACCEL = 559945060,
            PARKING_BRAKE = 557847916, TRAILER_MODE = 557889811, TRAILER_CONNECTED = 557889813;

    static final int GEAR_REVERSE = 2;
    static final int NONE = Integer.MIN_VALUE;

    private final Context ctx;
    private Object car;
    private volatile boolean connected;
    private final Map<String, Object> managers = new HashMap<>();
    /** Per ogni ID: quale manager risponde (indice in SOURCES), -1 = nessuno (non si riprova per un po'). */
    private final Map<Integer, Integer> source = new HashMap<>();
    private final Map<Integer, Long> retryAt = new HashMap<>();
    private static final String[] SOURCES = {"property", "parkingassistance", "lamp", "sensor"};

    CarData(Context c) {
        ctx = c.getApplicationContext();
    }

    synchronized void connect() {
        if (car != null) return;
        try {
            Class<?> carCls = Class.forName("android.car.Car");
            ServiceConnection conn = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName n, IBinder b) {
                    connected = true;
                }

                @Override
                public void onServiceDisconnected(ComponentName n) {
                    connected = false;
                    synchronized (CarData.this) {
                        managers.clear();
                    }
                }
            };
            car = carCls.getMethod("createCar", Context.class, ServiceConnection.class).invoke(null, ctx, conn);
            carCls.getMethod("connect").invoke(car);
        } catch (Throwable e) {
            Store.log(ctx, "CarService non disponibile: " + e);
        }
    }

    boolean ready() {
        return connected;
    }

    synchronized void disconnect() {
        try {
            if (car != null) car.getClass().getMethod("disconnect").invoke(car);
        } catch (Throwable ignored) {
        }
        car = null;
        connected = false;
        managers.clear();
    }

    private synchronized Object manager(String name) {
        if (!connected || car == null) return null;
        if (managers.containsKey(name)) return managers.get(name);
        Object m = null;
        try {
            m = car.getClass().getMethod("getCarManager", String.class).invoke(car, name);
        } catch (Throwable ignored) {
        }
        managers.put(name, m);
        return m;
    }

    int getInt(int id) {
        Object v = read(id, false);
        return v instanceof Integer ? (Integer) v : NONE;
    }

    float getFloat(int id) {
        Object v = read(id, true);
        if (v instanceof Float) return (Float) v;
        if (v instanceof Integer) return (Integer) v;
        return Float.NaN;
    }

    /** Proprietà a byte della configurazione di fabbrica (CarInfoManager, come l'originale), null se non leggibile. */
    byte[] getBytes(int id) {
        Object m = manager("info");
        if (m != null) {
            try {
                Object v = m.getClass().getMethod("getByteProperty", int.class).invoke(m, id);
                if (v instanceof byte[]) return (byte[]) v;
            } catch (Throwable ignored) {
            }
        }
        Object p = manager("property");
        if (p != null) {
            try {
                Object v = p.getClass().getMethod("getProperty", Class.class, int.class, int.class).invoke(p, byte[].class, id, 0);
                if (v != null) {
                    Object val = v.getClass().getMethod("getValue").invoke(v);
                    if (val instanceof byte[]) return (byte[]) val;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 0.0.7: proprietà del CarBMSManager ("bms"), come MG4 Energia (CarBackend) su SWI69/SWI132: getProperty(Class, id,
     * 0), oppure getGlobalProperty(Class, id). null se non leggibile.
     */
    Object bms(Class<?> type, int id) {
        Object m = manager("bms");
        if (m == null) return null;
        try {
            try {
                return m.getClass().getMethod("getProperty", Class.class, int.class, int.class).invoke(m, type, id, 0);
            } catch (NoSuchMethodException e) {
                return m.getClass().getMethod("getGlobalProperty", Class.class, int.class).invoke(m, type, id);
            }
        } catch (Throwable e) {
            return null;
        }
    }

    /** 0.0.1: proprietà intera con la zona (CarPropertyManager), NONE se non leggibile. */
    int getIntArea(int id, int area) {
        Object m = manager("property");
        if (m == null) return NONE;
        try {
            Object v = m.getClass().getMethod("getIntProperty", int.class, int.class).invoke(m, id, area);
            return v instanceof Integer ? (Integer) v : NONE;
        } catch (Throwable e) {
            return NONE;
        }
    }

    /** 0.0.1: scrive una proprietà intera con la zona (solo per la chiusura delle porte della sentinella). */
    boolean setIntArea(int id, int area, int value) {
        Object m = manager("property");
        if (m == null) return false;
        try {
            m.getClass().getMethod("setIntProperty", int.class, int.class, int.class).invoke(m, id, area, value);
            return true;
        } catch (Throwable e) {
            Store.log(ctx, "scrittura " + id + " non riuscita: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** Manager che fornisce un dato (per il test automatico). */
    synchronized String sourceOf(int id) {
        Integer s = source.get(id);
        if (s == null) return "?";
        return s < 0 ? "nessuno" : SOURCES[s];
    }

    /** Pressione in bar (come il launcher), NaN se non leggibile. */
    static float toBar(int raw) {
        if (raw == NONE || raw <= 0) return Float.NaN;
        if (raw >= 100 && raw <= 500) return raw / 100f;
        if (raw >= 10 && raw < 100) return raw / 10f;
        if (raw > 500 && raw <= 5000) return raw / 1000f;
        return Float.NaN;
    }

    private Object read(int id, boolean isFloat) {
        if (!connected) return null;
        Integer s;
        synchronized (this) {
            s = source.get(id);
            if (s != null && s < 0) {
                Long t = retryAt.get(id);
                if (t != null && System.currentTimeMillis() < t) return null;
                s = null;
            }
        }
        if (s != null) {
            Object v = readFrom(s, id, isFloat);
            if (v != null) return v;
        }
        for (int i = 0; i < SOURCES.length; i++) {
            Object v = readFrom(i, id, isFloat);
            if (v != null) {
                synchronized (this) {
                    if (!Integer.valueOf(i).equals(source.get(id))) {
                        source.put(id, i);
                        Store.log(ctx, "dato " + id + " letto da " + SOURCES[i] + " = " + v);
                    }
                }
                return v;
            }
        }
        synchronized (this) {
            if (source.get(id) == null || source.get(id) >= 0) Store.log(ctx, "dato " + id + " non leggibile");
            source.put(id, -1);
            retryAt.put(id, System.currentTimeMillis() + 10_000);
        }
        return null;
    }

    private Object readFrom(int src, int id, boolean isFloat) {
        Object m = manager(SOURCES[src]);
        if (m == null) return null;
        try {
            Class<?> c = m.getClass();
            switch (SOURCES[src]) {
                case "property": {
                    Method g = isFloat ? c.getMethod("getFloatProperty", int.class, int.class)
                            : c.getMethod("getIntProperty", int.class, int.class);
                    return g.invoke(m, id, 0);
                }
                case "parkingassistance":
                case "lamp": {
                    Method g = c.getMethod("getGlobalProperty", Class.class, int.class);
                    return g.invoke(m, isFloat ? Float.class : Integer.class, id);
                }
                case "sensor": {
                    Object ev = c.getMethod("getLatestSensorEvent", int.class).invoke(m, id);
                    if (ev == null) return null;
                    if (isFloat) {
                        float[] f = (float[]) ev.getClass().getField("floatValues").get(ev);
                        return f != null && f.length > 0 ? f[0] : null;
                    }
                    int[] iv = (int[]) ev.getClass().getField("intValues").get(ev);
                    return iv != null && iv.length > 0 ? iv[0] : null;
                }
                default:
                    return null;
            }
        } catch (Throwable e) {
            return null;
        }
    }
}
