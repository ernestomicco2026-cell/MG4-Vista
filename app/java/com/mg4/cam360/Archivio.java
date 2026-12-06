package com.mg4.cam360;

import android.content.Context;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 0.0.2: anche la dashcam. Chiavetta: MG4Vista/Dashcam (spezzoni continui, i più vecchi si cancellano da soli),
 * MG4Vista/Eventi (urti e "Salva evento", se l'utente li vuole sulla chiavetta), MG4Vista/Sentinella. Memoria interna
 * (sentinella/ ed eventi/, sotto lo stesso limite di spazio): gli eventi della dashcam vanno qui di serie, la
 * registrazione continua mai. Gli spezzoni continui non cancellano mai gli eventi.
 * <p>
 * 0.0.1: dove la sentinella salva le clip. Prima scelta la chiavetta USB (cartella MG4Vista/Sentinella), se non c'è la
 * memoria interna dell'app con un limite di spazio (di serie 2 GB). Quando lo spazio finisce si cancellano le clip più
 * vecchie. Le clip restano solo lì: mai inviate in rete, mai nei log (nei log solo conteggi e spazio).
 */
final class Archivio {
    static final String USB_DIR = "MG4Vista/Sentinella", USB_LOOP = "MG4Vista/Dashcam", USB_EVENTS = "MG4Vista/Eventi";
    /** Spazio da tenere libero sulla chiavetta. */
    private static final long USB_RESERVE = 300L * 1024 * 1024;
    /** Spazio stimato per una clip (60 s a 2 Mbit/s ≈ 15 MB, con margine). */
    static final long CLIP_BYTES = 24L * 1024 * 1024;

    private Archivio() {
    }

    /** Cartella della chiavetta USB scrivibile, null se non c'è. */
    static File usb(Context c) {
        return usb(c, USB_DIR);
    }

    /** Cartella della registrazione continua (solo chiavetta), null senza chiavetta. */
    static File loopDir(Context c) {
        return usb(c, USB_LOOP);
    }

    /** Cartella degli eventi della dashcam: memoria interna (di serie) o chiavetta, se scelta e presente. */
    static File eventsDir(Context c) {
        if (Store.eventsOnUsb(c)) {
            File u = usb(c, USB_EVENTS);
            if (u != null) return u;
        }
        File d = new File(c.getFilesDir(), "eventi");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static File usb(Context c, String sub) {
        try {
            StorageManager sm = c.getSystemService(StorageManager.class);
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isRemovable() || !"mounted".equals(v.getState())) continue;
                File root = volumePath(v);
                if (root == null) continue;
                File dir = new File(root, sub);
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                if (writable(dir)) return dir;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static File volumePath(StorageVolume v) {
        try {
            Object f = v.getClass().getMethod("getPathFile").invoke(v);
            if (f instanceof File) return (File) f;
        } catch (Throwable ignored) {
        }
        try {
            Object p = v.getClass().getMethod("getPath").invoke(v);
            if (p instanceof String) return new File((String) p);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean writable(File dir) {
        File t = new File(dir, ".prova");
        try (FileOutputStream o = new FileOutputStream(t)) {
            o.write(1);
        } catch (Throwable e) {
            return false;
        }
        //noinspection ResultOfMethodCallIgnored
        t.delete();
        return true;
    }

    static File internal(Context c) {
        File d = new File(c.getFilesDir(), "sentinella");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** Cartella in uso: chiavetta se c'è, altrimenti interna. */
    static File dir(Context c) {
        File u = usb(c);
        return u != null ? u : internal(c);
    }

    static boolean isUsb(Context c, File dir) {
        return !dir.getAbsolutePath().startsWith(c.getFilesDir().getAbsolutePath());
    }

    /** Tutte le clip di sentinella ed eventi (chiavetta e interna), dalla più recente; gli spezzoni continui no. */
    static List<File> clips(Context c) {
        List<File> out = new ArrayList<>();
        File inEv = new File(c.getFilesDir(), "eventi");
        for (File d : new File[]{usb(c), internal(c), usb(c, USB_EVENTS), inEv}) {
            if (d == null) continue;
            File[] f = d.listFiles((dd, n) -> n.endsWith(".mp4"));
            if (f != null) out.addAll(Arrays.asList(f));
        }
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    static long usedBytes(File dir) {
        long n = 0;
        File[] f = dir.listFiles((dd, nm) -> nm.endsWith(".mp4"));
        if (f != null) for (File x : f) n += x.length();
        return n;
    }

    /** Spazio ancora disponibile per le clip in questa cartella. */
    static long freeBytes(Context c, File dir) {
        try {
            if (isUsb(c, dir)) return new StatFs(dir.getAbsolutePath()).getAvailableBytes() - USB_RESERVE;
            long limit = Store.sentinelInternalGb(c) * 1024L * 1024 * 1024;
            long disk = new StatFs(dir.getAbsolutePath()).getAvailableBytes() - 500L * 1024 * 1024;
            long used = usedBytes(internal(c)) + usedBytes(new File(c.getFilesDir(), "eventi"));
            return Math.min(limit - used, disk);
        } catch (Throwable e) {
            return -1;
        }
    }

    /** Fa spazio per una clip nuova cancellando le più vecchie. Restituisce quante ne ha cancellate. */
    static int makeRoom(Context c, File dir) {
        int n = 0;
        File[] f = dir.listFiles((dd, nm) -> nm.endsWith(".mp4"));
        if (f == null) return 0;
        Arrays.sort(f, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        int i = 0;
        while (freeBytes(c, dir) < CLIP_BYTES && i < f.length) {
            if (f[i].delete()) n++;
            i++;
        }
        return n;
    }

    /** Registrazione continua: fa spazio cancellando gli spezzoni più vecchi (solo nella cartella Dashcam). */
    static int makeRoomLoop(Context c, File dir) {
        int n = 0;
        File[] f = dir.listFiles((dd, nm) -> nm.endsWith("_marcia.mp4"));
        if (f == null) return 0;
        Arrays.sort(f, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        int i = 0;
        try {
            while (new StatFs(dir.getAbsolutePath()).getAvailableBytes() - USB_RESERVE < CLIP_BYTES * 2 && i < f.length) {
                if (f[i].delete()) n++;
                i++;
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    static String describe(Context c) {
        File u = usb(c);
        if (u != null) return "chiavetta USB, " + (freeBytes(c, u) / (1024 * 1024)) + " MB liberi";
        File in = internal(c);
        return "memoria interna, limite " + Store.sentinelInternalGb(c) + " GB, " + (Math.max(0, freeBytes(c, in)) / (1024 * 1024)) + " MB disponibili";
    }
}
