package com.mg4.cam360;

import android.content.Context;
import android.os.DropBoxManager;
import android.os.Process;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * 0.0.7: protezione del motore della 360 in un solo punto.
 * <p>
 * Fino alla 0.0.6 il segno «motore in avvio» si metteva e si toglieva in più file (schermata, anteprima, test). Se
 * l'avvio si interrompeva senza crash (schermata chiusa prima delle prime immagini, auto spenta, sospensione, processo
 * chiuso da Android) il segno restava acceso e al risveglio successivo valeva come «crash dentro la libreria": motore
 * bloccato senza motivo (log 4dfcf430 dell'11/12 07:37 e 7662e0f1).
 * <ul>
 *   <li>{@link #begin}/{@link #end}: unico posto che mette e toglie il segno. È un file (non le preferenze), così lo
 *       legge giusto anche la guardia in un altro processo, e porta l'identità dell'avvio: boot id dell'infotainment,
 *       processo, tempo dall'accensione, ora e chi lo ha messo;</li>
 *   <li>{@link #check}: alla ripartenza decide. Segno di un altro avvio o vecchio di oltre 10 minuti (auto spenta e
 *       riaccesa, sospensione lunga) → ignorato. Stesso processo ancora vivo → non è un crash. Processo morto mentre
 *       il motore partiva nello stesso avvio → si blocca solo con una prova: la guardia che ha visto morire il processo
 *       (0.0.8), tombstone o DropBox del nostro processo, oppure la seconda volta di fila;</li>
 *   <li>sblocco da solo: {@link #unblockedByTest} al primo test automatico riuscito (motore partito e 30 immagini, ad
 *       auto ferma). «Riprova» a mano resta. Finché il motore è bloccato, in retromarcia parte la 360 originale.</li>
 * </ul>
 * Le decisioni stanno in {@link #decide}, senza Android, per le prove in test/motore.py.
 */
final class Motore {
    static final String FILE = "motore-in-avvio", DEATH_FILE = "motore-morte-guardia";
    /** 0.0.8: la guardia vale come prova solo se la morte arriva entro questo tempo dall'inizio dell'avvio. */
    static final long GUARD_WINDOW_MS = 30_000L;
    /** Oltre questo tempo il segno non può essere di un crash appena successo: il servizio riparte in pochi secondi. */
    static final long STALE_MS = 10 * 60_000L;
    static final String WHO_SCREEN = "schermata", WHO_PREVIEW = "anteprima", WHO_TEST = "test";
    /** Motivi del blocco: iniziano con «arresto» come prima, così una nuova accensione li toglie (BootReceiver). */
    static final String WHY_CRASH = "arresto durante l'avvio del motore: crash vero", WHY_TWICE = "arresto durante l'avvio del motore: due volte di fila";

    static final int NONE = 0, IGNORE_OLD = 1, SAME_PROCESS_RUNNING = 2, SAME_PROCESS_LEFT = 3, DIED_NO_PROOF = 4,
            BLOCK_CRASH = 5, BLOCK_TWICE = 6;

    private static volatile String owner;

    private Motore() {
    }

    // ---------------------------------------------------------------- segno

    /** Il motore sta per partire (prima di caricare le librerie). */
    static void begin(Context c, String who) {
        owner = who;
        writeMark(dir(c), new Mark(bootId(), Process.myPid(), SystemClock.elapsedRealtime(), System.currentTimeMillis(), who));
    }

    /** Fine dell'avvio (riuscito o no) o uscita: il segno si toglie solo se è di chi chiama (o con who null). */
    static void end(Context c, String who) {
        if (who != null && owner != null && !who.equals(owner)) return;
        owner = null;
        clearMark(dir(c));
    }

    /** Avvio riuscito (30 immagini): segno tolto e conteggio degli arresti di fila azzerato. */
    static void ok(Context c, String who) {
        end(c, who);
        if (Store.sp(c).getInt("motoreMortiDiFila", 0) != 0) Store.sp(c).edit().putInt("motoreMortiDiFila", 0).apply();
    }

    /** Spegnimento dell'auto: il processo sta per chiudersi senza crash, il segno non deve restare. */
    static void endAll(Context c, String why) {
        boolean had = owner != null || mark(dir(c)) != null;
        owner = null;
        clearMark(dir(c));
        if (had) Store.log(c, "motore: segno di avvio tolto (" + why + ")");
    }

    /** Schermo spento o sospensione: si toglie un segno rimasto senza nessuno che stia avviando il motore. */
    static void sweep(Context c, String why) {
        if (ownerRunning()) return;
        if (mark(dir(c)) == null) return;
        owner = null;
        clearMark(dir(c));
        Store.log(c, "motore: segno di avvio rimasto tolto (" + why + ")");
    }

    private static boolean ownerRunning() {
        String o = owner;
        if (o == null) return false;
        switch (o) {
            case WHO_SCREEN:
                return Cam360Activity.visible;
            case WHO_PREVIEW:
                return Anteprima.busy();
            case WHO_TEST:
                return AutoTest.running;
            default:
                return false;
        }
    }

    // ---------------------------------------------------------------- controllo alla ripartenza

    /**
     * Chiamata all'avvio del servizio e all'apertura della schermata. true se il motore è stato bloccato adesso (il
     * chiamante manda il log crash-motore e, se serve, apre l'originale).
     */
    static synchronized boolean check(Context c, String where) {
        // segno della 0.0.6 nelle preferenze: senza identità dell'avvio non è una prova
        if (Store.sp(c).getBoolean("motoreInAvvio", false)) {
            Store.sp(c).edit().remove("motoreInAvvio").putInt("motoreFalsiEvitati", Store.sp(c).getInt("motoreFalsiEvitati", 0) + 1).commit();
            Store.log(c, "motore: segno di avvio vecchio ignorato (versione precedente, senza identità dell'avvio)");
        }
        File d = dir(c);
        Mark m = mark(d);
        if (m == null) return false;
        String evidence = null;
        boolean sameBootRecent = m.boot.equals(bootId()) && SystemClock.elapsedRealtime() >= m.elapsed
                && SystemClock.elapsedRealtime() - m.elapsed <= STALE_MS;
        if (sameBootRecent && m.pid != Process.myPid()) {
            evidence = guardEvidence(readLine(new File(d, DEATH_FILE)), m);
            if (evidence == null) evidence = crashEvidence(c, m.wall - 2000);
        }
        //noinspection ResultOfMethodCallIgnored
        new File(d, DEATH_FILE).delete();
        int streak = Store.sp(c).getInt("motoreMortiDiFila", 0);
        int r = decide(m, bootId(), Process.myPid(), SystemClock.elapsedRealtime(), ownerRunning(), evidence, streak);
        String what = m.who + " del " + new java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.US).format(new java.util.Date(m.wall));
        switch (r) {
            case IGNORE_OLD:
                clearMark(d);
                falseAvoided(c);
                Store.log(c, "motore: segno di avvio vecchio ignorato (avvio diverso) · " + what + " · " + where);
                return false;
            case SAME_PROCESS_RUNNING:
                return false;
            case SAME_PROCESS_LEFT:
                clearMark(d);
                owner = null;
                falseAvoided(c);
                Store.log(c, "motore: segno di avvio rimasto nello stesso processo, non è un crash · " + what + " · " + where);
                return false;
            case DIED_NO_PROOF:
                clearMark(d);
                Store.sp(c).edit().putInt("motoreMortiDiFila", streak + 1).commit();
                falseAvoided(c);
                Store.log(c, "motore: processo chiuso durante l'avvio (" + what + "), nessuna prova di crash: non blocco (1ª volta) · " + where);
                return false;
            case BLOCK_CRASH:
            case BLOCK_TWICE:
                clearMark(d);
                Store.sp(c).edit().putInt("motoreMortiDiFila", 0)
                        .putString("motoreMotivo", r == BLOCK_CRASH ? "crash vero (" + evidence + ")" : "doppio arresto").commit();
                Store.blockEngine(c, r == BLOCK_CRASH ? WHY_CRASH + " (" + evidence + ")" : WHY_TWICE);
                return true;
            default:
                return false;
        }
    }

    /** Regola pura (provata in test/motore.py). */
    static int decide(Mark m, String bootNow, int pidNow, long elapsedNow, boolean ownerRunning, String evidence, int streak) {
        if (m == null) return NONE;
        if (!m.boot.equals(bootNow) || elapsedNow < m.elapsed || elapsedNow - m.elapsed > STALE_MS) return IGNORE_OLD;
        if (m.pid == pidNow) return ownerRunning ? SAME_PROCESS_RUNNING : SAME_PROCESS_LEFT;
        if (evidence != null) return BLOCK_CRASH;
        if (streak + 1 >= 2) return BLOCK_TWICE;
        return DIED_NO_PROOF;
    }

    private static void falseAvoided(Context c) {
        Store.sp(c).edit().putInt("motoreFalsiEvitati", Store.sp(c).getInt("motoreFalsiEvitati", 0) + 1).apply();
    }

    // ---------------------------------------------------------------- sblocco da solo

    /** Test automatico riuscito (motore partito, almeno 30 immagini, auto ferma): se era bloccato si sblocca. */
    static void unblockedByTest(Context c) {
        ok(c, WHO_TEST);
        if (!Store.engineBlocked(c)) return;
        String was = Store.engineError(c);
        Store.unblockEngine(c);
        Store.log(c, "motore sbloccato: test riuscito (era: " + was + ")");
    }

    /** La prova di sblocco si fa una volta per accensione dell'infotainment. */
    static boolean unblockTestDue(Context c) {
        return Store.engineBlocked(c) && !bootId().equals(Store.sp(c).getString("motoreProvaSblocco", ""));
    }

    static void unblockTestStarted(Context c) {
        Store.sp(c).edit().putString("motoreProvaSblocco", bootId()).apply();
    }

    /** Riga per verifica.motore. */
    static String describe(Context c) {
        int avoided = Store.sp(c).getInt("motoreFalsiEvitati", 0);
        String motive = Store.sp(c).getString("motoreMotivo", "");
        return (Store.engineBlocked(c) && !motive.isEmpty() ? "motivo: " + motive + " · " : "")
                + "blocchi falsi evitati: " + avoided;
    }

    // ---------------------------------------------------------------- prove di un crash vero

    /**
     * 0.0.8 (c2): la guardia (processo :guardia) ha visto morire il processo principale senza la chiusura normale. Se il
     * segno del motore era di quel processo, nello stesso avvio e da meno di 30 s, lo scrive: è una prova di crash.
     */
    static void guardSawDeath(Context c, int mainPid) {
        try {
            File d = dir(c);
            Mark m = mark(d);
            if (m == null || mainPid <= 0 || m.pid != mainPid || !m.boot.equals(bootId())) return;
            long now = System.currentTimeMillis();
            if (now - m.wall < 0 || now - m.wall > GUARD_WINDOW_MS) return;
            try (FileOutputStream o = new FileOutputStream(new File(d, DEATH_FILE))) {
                o.write(("v1 " + m.boot + " " + m.pid + " " + now).getBytes(StandardCharsets.UTF_8));
                o.getFD().sync();
            }
            Store.log(c, "motore: la guardia ha visto morire il processo durante l'avvio (" + m.who + ")");
        } catch (Throwable ignored) {
        }
    }

    /** Prova della guardia valida per questo segno (stesso avvio, stesso processo), o null. Provata in test/motore.py. */
    static String guardEvidence(String line, Mark m) {
        if (line == null || m == null) return null;
        String[] p = line.trim().split(" ");
        try {
            if (p.length >= 4 && "v1".equals(p[0]) && p[1].equals(m.boot) && Integer.parseInt(p[2]) == m.pid
                    && Long.parseLong(p[3]) >= m.wall && Long.parseLong(p[3]) - m.wall <= GUARD_WINDOW_MS)
                return "guardia: processo morto durante l'avvio";
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String readLine(File f) {
        try {
            return f.exists() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
        } catch (Throwable e) {
            return null;
        }
    }

    static final Pattern OURS = Pattern.compile("(>>> com\\.mg4\\.cam360 <<<|Process: com\\.mg4\\.cam360\\s|cmdline: com\\.mg4\\.cam360\\s)");
    private static final String[] TAGS = {"data_app_native_crash", "system_app_native_crash", "SYSTEM_TOMBSTONE",
            "data_app_crash", "system_app_crash"};

    /** Tombstone o voce DropBox del nostro processo dopo {@code since} (sola lettura, come il launcher), o null. */
    static String crashEvidence(Context c, long since) {
        try {
            DropBoxManager db = c.getSystemService(DropBoxManager.class);
            if (db != null) {
                for (String tag : TAGS) {
                    long t = since;
                    for (int n = 0; n < 20; n++) {
                        DropBoxManager.Entry e = db.getNextEntry(tag, t);
                        if (e == null) break;
                        try {
                            t = e.getTimeMillis();
                            String s = e.getText(8192);
                            if (s != null && OURS.matcher(s).find()) return "DropBox " + tag;
                        } finally {
                            e.close();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            File[] fs = new File("/data/tombstones").listFiles();
            if (fs != null) for (File f : fs) {
                if (!f.isFile() || f.lastModified() < since) continue;
                byte[] b = new byte[4096];
                int n;
                try (FileInputStream in = new FileInputStream(f)) {
                    n = in.read(b);
                }
                if (n > 0 && OURS.matcher(new String(b, 0, n, StandardCharsets.UTF_8)).find()) return "tombstone " + f.getName();
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ---------------------------------------------------------------- file del segno

    static final class Mark {
        final String boot, who;
        final int pid;
        final long elapsed, wall;

        Mark(String boot, int pid, long elapsed, long wall, String who) {
            this.boot = boot;
            this.pid = pid;
            this.elapsed = elapsed;
            this.wall = wall;
            this.who = who;
        }

        String line() {
            return "v1 " + boot + " " + pid + " " + elapsed + " " + wall + " " + who;
        }

        static Mark parse(String s) {
            try {
                String[] p = s.trim().split(" ");
                if (p.length < 6 || !"v1".equals(p[0])) return null;
                return new Mark(p[1], Integer.parseInt(p[2]), Long.parseLong(p[3]), Long.parseLong(p[4]), p[5]);
            } catch (Throwable e) {
                return null;
            }
        }
    }

    static File dir(Context c) {
        return c.getApplicationContext().createDeviceProtectedStorageContext().getFilesDir();
    }

    static void writeMark(File dir, Mark m) {
        try (FileOutputStream o = new FileOutputStream(new File(dir, FILE))) {
            o.write(m.line().getBytes(StandardCharsets.UTF_8));
            o.getFD().sync();
        } catch (Throwable ignored) {
        }
    }

    static Mark mark(File dir) {
        File f = new File(dir, FILE);
        if (!f.exists()) return null;
        try {
            Mark m = Mark.parse(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            // segno illeggibile: vale come vecchio (non è una prova)
            return m != null ? m : new Mark("?", -1, 0, f.lastModified(), "?");
        } catch (Throwable e) {
            return null;
        }
    }

    static void clearMark(File dir) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir, FILE).delete();
    }

    /** Identità dell'accensione: boot id del kernel, altrimenti l'ora dell'accensione al minuto. */
    static String bootId() {
        try {
            String s = new String(java.nio.file.Files.readAllBytes(new File("/proc/sys/kernel/random/boot_id").toPath()),
                    StandardCharsets.UTF_8).trim();
            if (!s.isEmpty()) return s;
        } catch (Throwable ignored) {
        }
        return "t" + (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000L;
    }
}
