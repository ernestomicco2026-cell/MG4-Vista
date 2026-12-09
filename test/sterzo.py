#!/usr/bin/env python3
"""Prove del verso dello sterzo (0.0.6).

1. Chiama la classe Geometry VERA (compilata da build.sh in build/classes) con un piccolo programma Java:
   curvature(+100,false) > 0 (sinistra), curvature(-100,false) < 0 (destra), «Inverti» scambia i segni,
   angolo piccolo -> 0, wheelSign coerente.
2. Rifà in Python i conti del disegno (Overlay.drawPath + Geometry.move per la vista dall'alto,
   Overlay.drawRearGuides + groundPoint per la retrocamera) e controlla da che parte piega la curva.
3. Con --immagini <cartella> disegna le immagini di prova: volante a destra e a sinistra, in R e in D.

Uso: python3 test/sterzo.py [--immagini cartella]
Convenzione MG4 (log 08/12 14:12:41): WHEEL_ANGLE positivo = volante a sinistra, negativo = a destra.
"""
import math
import os
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CLASSES = os.path.join(ROOT, "build", "classes")
ANDROID_JAR = os.path.join(ROOT, "..", "tools", "android.jar")
res = []


def ok(name, cond, detail=""):
    res.append((name, bool(cond), detail))


# ---------------------------------------------------------------- 1. classe Java vera
HARNESS = r"""
package com.mg4.cam360;
public class ProvaSterzo {
    public static void main(String[] a) {
        float[] angoli = {100f, -100f, 219.0625f, -219.0625f, 1f, -1f, 2f};
        for (float g : angoli) {
            System.out.println(g + " " + Geometry.curvature(g, false) + " " + Geometry.curvature(g, true)
                    + " " + Geometry.leftDeg(g, false) + " " + Geometry.leftDeg(g, true));
        }
        System.out.println("segno " + Geometry.wheelSign(false) + " " + Geometry.wheelSign(true));
        System.out.println("nan " + Geometry.curvature(Float.NaN, false));
    }
}
"""


def java_values():
    if not os.path.isdir(CLASSES):
        return None, "build/classes mancante: prima ./build.sh"
    tmp = tempfile.mkdtemp()
    src = os.path.join(tmp, "com", "mg4", "cam360")
    os.makedirs(src)
    with open(os.path.join(src, "ProvaSterzo.java"), "w") as f:
        f.write(HARNESS)
    cp = CLASSES + os.pathsep + ANDROID_JAR
    r = subprocess.run(["javac", "-nowarn", "-cp", cp, "-d", tmp, os.path.join(src, "ProvaSterzo.java")],
                       capture_output=True, text=True)
    if r.returncode:
        return None, r.stderr[-400:]
    r = subprocess.run(["java", "-cp", tmp + os.pathsep + cp, "com.mg4.cam360.ProvaSterzo"],
                       capture_output=True, text=True)
    if r.returncode:
        return None, r.stderr[-400:]
    rows, extra = {}, {}
    for line in r.stdout.split("\n"):
        p = line.split()
        if not p:
            continue
        if p[0] in ("segno", "nan"):
            extra[p[0]] = [float(x) for x in p[1:]]
        else:
            rows[float(p[0])] = [float(x) for x in p[1:]]
    return (rows, extra), ""


v, err = java_values()
if v is None:
    ok("classe Geometry compilata e chiamata", False, err)
else:
    rows, extra = v
    ok("curvature(+100, false) > 0 (volante a sinistra -> curva a sinistra)", rows[100.0][0] > 0, "%.3g" % rows[100.0][0])
    ok("curvature(-100, false) < 0 (volante a destra -> curva a destra)", rows[-100.0][0] < 0, "%.3g" % rows[-100.0][0])
    ok("«Inverti lo sterzo» scambia i segni",
       rows[100.0][1] < 0 < rows[-100.0][1] and abs(rows[100.0][0] + rows[100.0][1]) < 1e-12,
       "+100 -> %.3g, -100 -> %.3g" % (rows[100.0][1], rows[-100.0][1]))
    ok("angolo piccolo (±1°, 2°) -> curvatura 0",
       rows[1.0][0] == 0 and rows[-1.0][0] == 0 and rows[2.0][0] == 0, "sotto 0,2° alle ruote")
    ok("log 08/12: sterzo -219° con freccia destra -> curva a destra", rows[-219.0625][0] < 0, "%.3g" % rows[-219.0625][0])
    ok("wheelSign: +1 normale, -1 invertito", extra.get("segno") == [1.0, -1.0], str(extra.get("segno")))
    ok("angolo non letto (NaN) -> 0", extra.get("nan") == [0.0], str(extra.get("nan")))

# ---------------------------------------------------------------- 2. conti del disegno (copia di Overlay/Geometry)
LENGTH, WIDTH, WHEELBASE, REAR_OVERHANG = 4279.0, 1836.0, 2690.0, 745.0
FRONT_OVERHANG = LENGTH - WHEELBASE - REAR_OVERHANG
STEER_RATIO, MAX_WHEEL_DEG = 12.4, 41.6


def curvature(deg, invert=False):
    left = deg * (-1 if invert else 1)
    d = max(-MAX_WHEEL_DEG, min(MAX_WHEEL_DEG, left / STEER_RATIO))
    if abs(d) < 0.2:
        return 0.0
    return math.tan(math.radians(d)) / WHEELBASE


def move(k, x, y, s):
    if k == 0:
        return x, y + s
    cx = -1 / k
    a = s * k
    dx, dy = x - cx, y
    return cx + dx * math.cos(a) - dy * math.sin(a), dx * math.sin(a) + dy * math.cos(a)


def top_lines(deg, reverse):
    """Linee della vista dall'alto in mm (x a destra dell'auto, y avanti), come Overlay.drawPath."""
    k = curvature(deg)
    d = -1 if reverse else 1
    edge = -REAR_OVERHANG if reverse else WHEELBASE + FRONT_OVERHANG
    out = []
    for side in (-1, 1):
        out.append([move(k, side * WIDTH / 2, edge, d * s) for s in range(0, 3001, 100)])
    return out


def rear_lines(deg, w=1000, h=600):
    """Linee della retrocamera in pixel dell'immagine, come Overlay.drawRearGuides + groundPoint."""
    left = deg
    wheel = -math.radians(left / 15.8)
    out = []
    for side in (-1, 1):
        pts = []
        d = 0.2
        while d <= 3.01:
            x = side * 0.92
            px, back = x, d
            if abs(wheel) > 0.002:
                R = 2.69 / math.tan(wheel)
                th = (d + 0.745) / R
                px = R - (R - x) * math.cos(th)
                back = max(0.05, (R - x) * math.sin(th) - 0.745)
            hh, tilt, vfov, hfov = 1.0, math.radians(35), math.radians(95), math.radians(130)
            dist = math.sqrt(hh * hh + back * back)
            fy = 0.5 + (math.atan2(hh, back) - tilt) / vfov
            fx = 0.5 + math.atan2(px, dist) / hfov
            pts.append((fx * w, fy * h))
            d += 0.1
        out.append(pts)
    return out


def bend_top(lines):   # segno dello spostamento laterale della fine linea rispetto all'inizio (mm, + = destra auto)
    return sum(l[-1][0] - l[0][0] for l in lines) / 2


def bend_rear(lines):   # + = verso la destra dell'immagine
    return sum(l[-1][0] - l[0][0] for l in lines) / 2


R_DX, R_SX = -219.0625, 219.0625   # volante a destra (log 08/12), volante a sinistra
ok("vista dall'alto, D, volante a destra: le linee vanno a destra", bend_top(top_lines(R_DX, False)) > 0)
ok("vista dall'alto, D, volante a sinistra: le linee vanno a sinistra", bend_top(top_lines(R_SX, False)) < 0)
ok("vista dall'alto, R, volante a destra: il posteriore va a destra", bend_top(top_lines(R_DX, True)) > 0)
ok("vista dall'alto, R, volante a sinistra: il posteriore va a sinistra", bend_top(top_lines(R_SX, True)) < 0)
# retrocamera a specchio (come lo specchietto): destra dell'immagine = destra dell'auto
ok("retrocamera, volante a destra: le linee piegano a destra nell'immagine", bend_rear(rear_lines(R_DX)) > 0)
ok("retrocamera, volante a sinistra: le linee piegano a sinistra nell'immagine", bend_rear(rear_lines(R_SX)) < 0)
ok("retrocamera, volante dritto: linee simmetriche", abs(bend_rear(rear_lines(0.0))) < 1e-6)


# ---------------------------------------------------------------- 3. immagini
def draw(folder):
    from PIL import Image, ImageDraw, ImageFont
    try:
        font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 22)
        small = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 17)
    except OSError:
        font = small = ImageFont.load_default()
    BG, PANEL, TXT, YEL, BLUE = (14, 17, 22), (28, 33, 41), (230, 236, 242), (255, 211, 77), (79, 179, 255)
    files = []
    for name, deg, label in (("destra", R_DX, "volante a DESTRA (−219°, freccia dx)"),
                             ("sinistra", R_SX, "volante a SINISTRA (+219°, freccia sx)")):
        W, H = 1500, 640
        im = Image.new("RGB", (W, H), BG)
        g = ImageDraw.Draw(im)
        g.text((24, 16), "MG4 Vista 0.0.6 — prova del verso: " + label, fill=TXT, font=font)
        # tre riquadri: dall'alto in D, dall'alto in R, retrocamera in R
        boxes = [(24, 60, 484, 620, "Dall'alto, marcia D"), (520, 60, 980, 620, "Dall'alto, marcia R"),
                 (1016, 60, 1476, 620, "Retrocamera (immagine a specchio), R")]
        for i, (l, t, r, b, title) in enumerate(boxes):
            g.rounded_rectangle((l, t, r, b), 22, fill=PANEL)
            g.text((l + 16, t + 12), title, fill=TXT, font=small)
            if i < 2:
                rev = i == 1
                sc = 0.055   # px per mm
                cx, cy = (l + r) / 2, (t + b) / 2 + (60 if not rev else -60)

                def P(x, y):
                    return cx + x * sc, cy - (y - WHEELBASE / 2) * sc
                # auto
                x0, y0 = P(-WIDTH / 2, WHEELBASE + FRONT_OVERHANG)
                x1, y1 = P(WIDTH / 2, -REAR_OVERHANG)
                g.rounded_rectangle((x0, y0, x1, y1), 14, outline=TXT, width=3)
                fx, fy = P(0, WHEELBASE + FRONT_OVERHANG)
                g.polygon([(fx, fy - 14), (fx - 10, fy + 2), (fx + 10, fy + 2)], fill=BLUE)   # muso
                for line in top_lines(deg, rev):
                    g.line([P(x, y) for x, y in line], fill=YEL, width=5)
                g.text((l + 16, b - 34), "muso in alto (triangolo blu), destra auto = destra",
                       fill=(150, 160, 170), font=small)
            else:
                iw, ih = r - l - 32, b - t - 80
                ox, oy = l + 16, t + 50
                g.rectangle((ox, oy, ox + iw, oy + ih), fill=(40, 48, 58))
                g.line([(ox, oy + ih * 0.45), (ox + iw, oy + ih * 0.45)], fill=(70, 80, 92), width=2)   # orizzonte
                for line in rear_lines(deg, iw, ih):
                    pts = [(ox + x, oy + y) for x, y in line if 0 <= y <= ih]
                    if len(pts) > 1:
                        g.line(pts, fill=(0, 0, 0), width=9)
                        g.line(pts, fill=YEL, width=5)
                g.text((l + 16, b - 28), "sx immagine = sx auto (come lo specchietto)",
                       fill=(150, 160, 170), font=small)
        path = os.path.join(folder, "sterzo-prova-%s.png" % name)
        im.save(path)
        files.append(path)
    return files


if __name__ == "__main__":
    for name, good, detail in res:
        print(("✓ " if good else "✗ ") + name + (("  (" + detail + ")") if detail else ""))
    if "--immagini" in sys.argv:
        folder = sys.argv[sys.argv.index("--immagini") + 1]
        os.makedirs(folder, exist_ok=True)
        for f in draw(folder):
            print("immagine: " + f)
    sys.exit(0 if all(g for _, g, _ in res) else 1)
