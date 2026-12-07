#!/usr/bin/env python3
"""Controlli automatici sul codice e sull'APK di MG4 Vista (parte del controllo finale dei danni).

Uso: python3 test/controlli.py [build/MG4-Vista-<versione>[-prova].apk]  (senza argomento: l'APK più recente in build/)
Stampa una riga per controllo (✓/✗) e esce con 1 se uno fallisce.
"""
import glob
import os
import re
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA = glob.glob(os.path.join(ROOT, "app/java/**/*.java"), recursive=True)
src = {p: open(p, encoding="utf-8").read() for p in JAVA}
res = []


def ok(name, cond, detail=""):
    res.append((name, bool(cond), detail))


# 1. lingue: 8 cartelle con le stesse chiavi
vals = sorted(glob.glob(os.path.join(ROOT, "app/res/values*/strings.xml")))
keys = {}
for v in vals:
    keys[v] = set(re.findall(r'<string name="([^"]+)"', open(v, encoding="utf-8").read()))
first = next(iter(keys.values()))
ok("testi in 8 lingue con le stesse voci", len(vals) == 8 and all(k == first for k in keys.values()),
   "%d cartelle, %d voci" % (len(vals), len(first)))

# 2. nessun "MG4 360" visibile (nome nuovo ovunque, anche nei log)
bad = [v for v in vals if "MG4 360" in open(v, encoding="utf-8").read()]
bad += [p for p, s in src.items() if re.search(r'"[^"\n]*MG4 360[^"\n]*"', s)]
ok("nessun «MG4 360» nei testi e nelle stringhe del codice", not bad, ", ".join(os.path.basename(b) for b in bad))

# 3. nessun testo per l'utente scritto nel codice (setText / drawText con letterali)
lit = []
for p, s in src.items():
    for m in re.finditer(r'(setText|drawText|ov\.message\s*=)\(?\s*"([^"]{3,})"', s):
        if not re.fullmatch(r"[\W\d…·]+", m.group(2)) and m.group(2) not in ("bar", " cm", "cm"):  # unità di misura
            lit.append(os.path.basename(p) + ": " + m.group(2))
ok("nessun testo per l'utente scritto nel codice", not lit, "; ".join(lit[:5]))

# 4. date con Locale.US
dates = [os.path.basename(p) for p, s in src.items() if re.search(r"SimpleDateFormat\([^)]*Locale\.(?!US)", s)]
ok("date con Locale.US", not dates, ", ".join(dates))

# 5. clip mai nei log né in rete: LogSend non legge cartelle delle clip, i log non scrivono percorsi
net_clip = "Archivio" in src[[p for p in src if p.endswith("LogSend.java")][0]]
path_logs = [os.path.basename(p) + ":" + str(s[:m.start()].count("\n") + 1)
             for p, s in src.items() for m in re.finditer(r"Store\.(log|put)\([^;]*getAbsolutePath", s)]
ok("nessuna clip nei log o in rete", not net_clip and not path_logs, ", ".join(path_logs))

# 6. niente posizione
pos = [os.path.basename(p) for p, s in src.items() if re.search(r"LocationManager|getLastKnownLocation|ACCESS_FINE_LOCATION", s)]
man = open(os.path.join(ROOT, "app/AndroidManifest.xml"), encoding="utf-8").read()
ok("mai la posizione", not pos and "LOCATION" not in man, ", ".join(pos))

# 7. la presa sull'originale si lascia in tutti i punti previsti
need = {
    "ReverseService.java": ["Original.repair(this, \"avvio del servizio\")", "Original.release(this, \"servizio fermato\")",
                            "ACTION_SHUTDOWN", "isGuardScreen", "START_TIMEOUT_MS"],
    "BootReceiver.java": ["Original.repair("],
    "VistaApp.java": ["Original.release(c, \"crash\")"],
    "Guardia.java": ["Original.release(c, \"guardia: \""],
    "Cam360Activity.java": ["Original.repair(this, \"pulsante Disinstalla\", true)"],
    "Updater.java": ["Original.repair(c, \"installazione dell'aggiornamento"],
}
miss = []
for f, needles in need.items():
    s = [v for p, v in src.items() if p.endswith("/" + f)][0]
    miss += [f + ": " + n for n in needles if n not in s]
ok("presa sull'originale lasciata ad avvio, arresto, spegnimento, crash, guardia, Disinstalla, aggiornamento", not miss, "; ".join(miss))

# 8. CHANGE_COMPONENT_ENABLED_STATE usato solo su .car.CarBroadcastReceiver (spegnimento) e a DEFAULT (riparazione)
disable_calls = []
for p, s in src.items():
    for m in re.finditer(r"COMPONENT_ENABLED_STATE_DISABLED\s*,", s):
        disable_calls.append(os.path.basename(p))
ok("unico spegnimento: il ricevitore della retromarcia, in Original.take", disable_calls == ["Original.java"], ", ".join(disable_calls))

# 8b. telecamere: una cosa alla volta (0.0.2, dashcam)
need2 = {
    "Cam360Activity.java": ["Anteprima.closeAll(", "Sentinella.stop(", "Dashcam.pause("],
    "Anteprima.java": ["Dashcam.pause(", "Cam360Activity.visible", "Sentinella.active()", "AutoTest.running"],
    "Sentinella.java": ["Dashcam.pause("],
    "AutoTest.java": ["Dashcam.pause("],
    "ReverseService.java": ["Dashcam.pause(this, \"schermata di MG4 Vista\")", "Dashcam.pause(this, \"retromarcia"],
    "Dashcam.java": ["Cam360Activity.visible", "Anteprima.busy()", "Sentinella.active()", "AutoTest.running"],
}
miss2 = []
for f, needles in need2.items():
    s2 = [v for p2, v in src.items() if p2.endswith("/" + f)][0]
    miss2 += [f + ": " + n for n in needles if n not in s2]
ok("telecamere usate da una cosa alla volta (schermata, anteprima, sentinella, dashcam, test)", not miss2, "; ".join(miss2))
arch = [v for p2, v in src.items() if p2.endswith("/Archivio.java")][0]
ok("la registrazione continua cancella solo i suoi spezzoni, mai gli eventi", 'nm.endsWith("_marcia.mp4")' in arch)

# 9. APK: niente librerie SAIC/ArcSoft, niente chiavi in chiaro
import glob
_apks = sorted(glob.glob(os.path.join(ROOT, "build/MG4-Vista-*.apk")), key=os.path.getmtime)
apk = sys.argv[1] if len(sys.argv) > 1 else (_apks[-1] if _apks else os.path.join(ROOT, "build/MG4-Vista.apk"))
if os.path.exists(apk):
    z = zipfile.ZipFile(apk)
    names = z.namelist()
    so = [n for n in names if n.endswith(".so")]
    ok("APK senza librerie native (niente SAIC/ArcSoft)", not so, ", ".join(so))
    secrets = []
    tools = os.path.join(os.path.dirname(ROOT), "tools")
    blob = b"".join(z.read(n) for n in names)
    for f in ("log-token.txt", "log-relay.txt"):
        fp = os.path.join(tools, f)
        if os.path.exists(fp):
            t = open(fp, "rb").read().strip()
            if t and t in blob:
                secrets.append(f)
    ok("APK senza chiave e indirizzo del ponte in chiaro", not secrets, ", ".join(secrets))
    ok("APK senza platform.p12", not any(n.endswith(".p12") for n in names))
else:
    ok("APK presente", False, apk)

fails = 0
for name, good, detail in res:
    print(("✓ " if good else "✗ ") + name + ((" — " + detail) if detail else ""))
    fails += 0 if good else 1
sys.exit(1 if fails else 0)
