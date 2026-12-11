#!/usr/bin/env python3
"""Prove della protezione del motore (0.0.7) e della prova del verso dello sterzo.

Chiama le classi VERE (compilate da build.sh in build/classes) con un piccolo programma Java:
- Motore.decide: anteprima chiusa a 10 immagini, auto spenta durante l'avvio, sospensione lunga, processo chiuso da
  Android (1ª e 2ª volta), crash finto della libreria (tombstone), stesso processo, segno illeggibile, il caso vero
  di 4dfcf430 (segno del 09/12 15:49 letto l'11/12 07:37);
- Motore.OURS: riconosce il nostro processo in tombstone e DropBox (non la guardia, non altre app);
- file del segno: scritto, riletto, tolto;
- Sterzo.Prova: freccia, angolo oltre 90°, velocità sotto 20 km/h, freccia e angolo fermi da 1 s.
Uso: python3 test/motore.py
"""
import os
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CLASSES = os.path.join(ROOT, "build", "classes")
ANDROID_JAR = os.path.join(ROOT, "..", "tools", "android.jar")

HARNESS = r"""
package com.mg4.cam360;
import java.io.File;
public class ProvaMotore {
    static int n = 0, bad = 0;
    static void ok(String name, boolean c) { n++; if (!c) bad++; System.out.println((c ? "✓ " : "✗ ") + name); }
    static Motore.Mark m(String boot, int pid, long el, String who) { return new Motore.Mark(boot, pid, el, 1000L, who); }
    public static void main(String[] a) throws Exception {
        long MIN = 60_000L;
        String B = "boot-A";
        // nessun segno (anteprima chiusa a 10 immagini: end() lo toglie in releaseOnThread)
        ok("anteprima chiusa a 10 immagini: segno tolto all'uscita → nessun blocco", Motore.decide(null, B, 200, 5 * MIN, false, null, 0) == Motore.NONE);
        // auto spenta durante l'avvio: il processo riparte in un avvio diverso
        ok("auto spenta durante l'avvio (boot id diverso) → segno vecchio ignorato",
           Motore.decide(m(B, 100, 3 * MIN, "schermata"), "boot-B", 200, 1 * MIN, false, null, 0) == Motore.IGNORE_OLD);
        ok("anche con una prova trovata, un altro avvio non blocca",
           Motore.decide(m(B, 100, 3 * MIN, "schermata"), "boot-B", 200, 1 * MIN, false, "tombstone tombstone_01", 1) == Motore.IGNORE_OLD);
        ok("sospensione lunga (stesso boot, 2 ore dopo) → segno vecchio ignorato",
           Motore.decide(m(B, 100, 3 * MIN, "anteprima"), B, 200, 123 * MIN, false, null, 0) == Motore.IGNORE_OLD);
        ok("caso 4dfcf430: segno del 09/12 15:49 letto l'11/12 07:37 → ignorato",
           Motore.decide(m(B, 100, 50 * MIN, "schermata"), B, 300, 50 * MIN + 40L * 60 * MIN, false, null, 0) == Motore.IGNORE_OLD);
        ok("processo chiuso da Android durante l'avvio, 1ª volta senza prove → non blocca",
           Motore.decide(m(B, 100, 3 * MIN, "test"), B, 200, 3 * MIN + 5000, false, null, 0) == Motore.DIED_NO_PROOF);
        ok("processo chiuso durante l'avvio per la 2ª volta di fila → blocca (doppio arresto)",
           Motore.decide(m(B, 100, 3 * MIN, "test"), B, 200, 3 * MIN + 5000, false, null, 1) == Motore.BLOCK_TWICE);
        ok("crash finto della libreria (tombstone del nostro processo) → blocca subito (crash vero)",
           Motore.decide(m(B, 100, 3 * MIN, "schermata"), B, 200, 3 * MIN + 4000, false, "tombstone tombstone_03", 0) == Motore.BLOCK_CRASH);
        ok("stesso processo con l'avvio in corso → niente",
           Motore.decide(m(B, 100, 3 * MIN, "anteprima"), B, 100, 3 * MIN + 2000, true, null, 0) == Motore.SAME_PROCESS_RUNNING);
        ok("stesso processo, segno rimasto senza avvio in corso → tolto, non è un crash",
           Motore.decide(m(B, 100, 3 * MIN, "schermata"), B, 100, 4 * MIN, false, null, 1) == Motore.SAME_PROCESS_LEFT);
        ok("orologio dall'accensione tornato indietro (riavvio non visto) → ignorato",
           Motore.decide(m(B, 100, 30 * MIN, "schermata"), B, 200, 2 * MIN, false, null, 0) == Motore.IGNORE_OLD);
        ok("segno illeggibile → ignorato", Motore.Mark.parse("motoreInAvvio=true") == null
           && Motore.decide(new Motore.Mark("?", -1, 0, 0, "?"), B, 200, 1 * MIN, false, null, 0) == Motore.IGNORE_OLD);
        // riconoscimento del nostro processo
        ok("tombstone del nostro processo riconosciuto", Motore.OURS.matcher("pid: 1234, tid: 1240, name: GLThread  >>> com.mg4.cam360 <<<").find());
        ok("DropBox del nostro processo riconosciuto", Motore.OURS.matcher("Process: com.mg4.cam360\nPID: 1234\n").find());
        ok("crash della guardia non conta", !Motore.OURS.matcher(">>> com.mg4.cam360:guardia <<<").find());
        ok("crash di un'altra app non conta", !Motore.OURS.matcher(">>> com.saicmotor.hmi.aroundview <<<").find()
           && !Motore.OURS.matcher("Process: com.mg4.cam360x\n").find());
        // file del segno
        File d = new File(a[0]);
        Motore.writeMark(d, new Motore.Mark("abc-123", 4321, 99999L, 1700000000000L, "anteprima"));
        Motore.Mark r = Motore.mark(d);
        ok("segno scritto e riletto (boot, processo, tempo, chi)", r != null && r.boot.equals("abc-123") && r.pid == 4321
           && r.elapsed == 99999L && r.wall == 1700000000000L && r.who.equals("anteprima"));
        Motore.clearMark(d);
        ok("segno tolto", Motore.mark(d) == null);
        // 0.0.8 (c2): la guardia che vede morire il processo con il segno acceso
        Motore.Mark gm = new Motore.Mark("boot-A", 4321, 99999L, 1_000_000L, "schermata");
        ok("guardia: morte dello stesso processo, stesso avvio, 3 s dopo l'inizio → prova di crash",
           Motore.guardEvidence("v1 boot-A 4321 1003000", gm) != null
           && Motore.decide(gm, "boot-A", 5555, 99999L + 5000, false, Motore.guardEvidence("v1 boot-A 4321 1003000", gm), 0) == Motore.BLOCK_CRASH);
        ok("guardia: processo diverso → non conta", Motore.guardEvidence("v1 boot-A 1111 1003000", gm) == null);
        ok("guardia: altro avvio → non conta", Motore.guardEvidence("v1 boot-B 4321 1003000", gm) == null);
        ok("guardia: morte 2 minuti dopo l'inizio (segno rimasto) → non conta", Motore.guardEvidence("v1 boot-A 4321 1120000", gm) == null);
        ok("guardia: nessuna morte vista (chiusura normale) → non conta", Motore.guardEvidence(null, gm) == null);
        // 0.0.8: nomi dei file condivisi con MG4 Store
        ok("file per MG4 Store: solo MG4-Vista-<versione>.apk", ApkCondiviso.validName("MG4-Vista-0.0.9.apk")
           && !ApkCondiviso.validName("../shared_prefs/mg4cam360.xml") && !ApkCondiviso.validName("MG4-Vista-0.0.9.apk/../x")
           && !ApkCondiviso.validName("altro.apk") && !ApkCondiviso.validName(null));
        // sterzo
        Sterzo.Prova p = new Sterzo.Prova();
        int res = 0;
        for (long t = 0; t <= 3000; t += 250) res = p.feed(2, 32f, 8f, t);
        ok("sterzo: caso del 09/12 (freccia dx, +32°) → non conta", res == 0);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 1500; t += 250) res = p.feed(2, -219f, 5f, t);
        ok("sterzo: freccia dx, −219° fermo per 1,5 s a 5 km/h → verso MG4", res == 1);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 1500; t += 250) res = p.feed(1, 150f, 5f, t);
        ok("sterzo: freccia sx, +150° fermo → verso MG4", res == 1);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 1500; t += 250) res = p.feed(2, 150f, 5f, t);
        ok("sterzo: freccia dx, +150° fermo → verso opposto", res == -1);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 750; t += 250) res = p.feed(2, -219f, 5f, t);
        ok("sterzo: freccia accesa da meno di 1 s → non conta", res == 0);
        p = new Sterzo.Prova(); res = 0;
        float deg = -400f;
        for (long t = 0; t <= 3000; t += 250) { res = p.feed(2, deg, 5f, t); if (res != 0) break; deg += 40f; }
        ok("sterzo: volante che torna dritto (angolo che cambia) → non conta", res == 0);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 1500; t += 250) res = p.feed(2, -219f, 25f, t);
        ok("sterzo: sopra i 20 km/h → non conta", res == 0);
        p = new Sterzo.Prova(); res = 0;
        for (long t = 0; t <= 1500; t += 250) res = p.feed(2, -219f, Float.NaN, t);
        ok("sterzo: velocità non letta → non conta", res == 0);
        System.out.println("TOTALE " + n + " " + bad);
        System.exit(bad == 0 ? 0 : 1);
    }
}
"""


def main():
    if not os.path.isdir(CLASSES):
        print("✗ build/classes mancante: prima ./build.sh")
        return 1
    tmp = tempfile.mkdtemp()
    src = os.path.join(tmp, "com", "mg4", "cam360")
    os.makedirs(src)
    with open(os.path.join(src, "ProvaMotore.java"), "w") as f:
        f.write(HARNESS)
    cp = CLASSES + os.pathsep + ANDROID_JAR
    r = subprocess.run(["javac", "-nowarn", "-cp", cp, "-d", tmp, os.path.join(src, "ProvaMotore.java")], capture_output=True, text=True)
    if r.returncode:
        print("✗ compilazione della prova\n" + r.stderr[-800:])
        return 1
    work = tempfile.mkdtemp()
    r = subprocess.run(["java", "-cp", tmp + os.pathsep + cp, "com.mg4.cam360.ProvaMotore", work], capture_output=True, text=True)
    out = r.stdout.strip().split("\n")
    for line in out:
        if not line.startswith("TOTALE"):
            print(line)
    if r.returncode and "TOTALE" not in r.stdout:
        print("✗ esecuzione\n" + r.stderr[-800:])
    return r.returncode


if __name__ == "__main__":
    sys.exit(main())
