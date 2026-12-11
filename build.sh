#!/usr/bin/env bash
# Compila MG4 Vista (app unica per tutti i modelli, il modello si riconosce da solo) senza Gradle: aapt2 -> javac -> D8 -> firma (v1+v2).
# Uso: ./build.sh            (versione da version.properties; APK_SUFFIX=-prova ./build.sh per l'APK di prova)
#
# 0.0.8: compila da un repository appena scaricato. Strumenti in tools/ (aapt2 e src/Sign.java nel repository;
# android.jar, d8.jar e apksig.jar si scaricano da Google con sha256 controllato, come MG4 Energia e il launcher).
# Segreti MAI nel repository: chiave di firma keys/platform.p12, chiave e indirizzo del ponte dei log
# tools/log-token.txt e tools/log-relay.txt. Si cercano nel repository e, se mancano, nella cartella accanto
# (../keys, ../tools: la disposizione dell'Occorrente). Se manca qualcosa, build.sh dice quale file allegare.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
T="$ROOT/tools"
APP="$ROOT/app"
OUT="$ROOT/build"
ANDROID_JAR="$T/android.jar"
KEY_PASS="${KEY_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-platform}"

source "$ROOT/version.properties"   # VERSION_CODE, VERSION_NAME
OUT_NAME="MG4-Vista-$VERSION_NAME${APK_SUFFIX:-}.apk"

# --- strumenti esterni (esclusi da git): versioni fissate e sha256 controllati (gli stessi del launcher SWI68) ---
PLATFORM_URL="https://dl.google.com/android/repository/platform-28_r06.zip"
PLATFORM_SHA256="8452dbbf9668a428abb243c4f02a943b7aa83af3cca627629a15c4c09f28e7bd"
ANDROID_JAR_SHA256="d20853d289a5161d9cf1c1268d7923076487d4fa68c970b0733e2d5a0ccfc3c5"
R8_VERSION="8.5.35"
R8_URL="https://dl.google.com/dl/android/maven2/com/android/tools/r8/$R8_VERSION/r8-$R8_VERSION.jar"
R8_SHA256="4733945987ee0a840fafc34080b135259e01678412e07212b23f706334290294"
APKSIG_VERSION="8.5.2"
APKSIG_URL="https://dl.google.com/dl/android/maven2/com/android/tools/build/apksig/$APKSIG_VERSION/apksig-$APKSIG_VERSION.jar"
APKSIG_SHA256="c4f6fdf2148490296f422a7eb37647ea11d1c3b02f1f2349c33ce257f3c29b1f"

manca() {  # $1 = file da allegare, $2 = descrizione
  echo
  echo "ERRORE: manca $1."
  echo "  Allega il file $1 ($2) e rilancia ./build.sh"
  exit 1
}

hash_ok() {  # $1 = file, $2 = sha256 atteso
  [ "$(sha256sum "$1" | cut -d' ' -f1)" = "$2" ]
}

# strumento non segreto: prima tools/ del repository, poi ../tools (Occorrente); altrimenti si scarica
usa_vicino() {  # $1 = nome in tools/
  if [ ! -f "$T/$1" ] && [ -f "$ROOT/../tools/$1" ]; then cp "$ROOT/../tools/$1" "$T/$1"; fi
}

TMP_DL="$(mktemp -d)"
trap 'rm -rf "$TMP_DL"; rm -f "$ROOT/build/gen/com/mg4/cam360/LogConfig.java"' EXIT

[ -x "$T/aapt2" ] || { usa_vicino aapt2; [ -f "$T/aapt2" ] && chmod +x "$T/aapt2" || true; }
[ -x "$T/aapt2" ] || manca "tools/aapt2" "aapt2 per Linux x86-64, è nel repository o nell'Occorrente"
[ -f "$T/src/Sign.java" ] || manca "tools/src/Sign.java" "programma di firma, è nel repository"

usa_vicino android.jar
if [ ! -f "$T/android.jar" ]; then
  echo "==> tools/android.jar mancante: scarico la piattaforma Android API 28 (platform-28_r06)"
  if curl -fsSL --retry 3 -o "$TMP_DL/platform.zip" "$PLATFORM_URL" \
     && hash_ok "$TMP_DL/platform.zip" "$PLATFORM_SHA256" \
     && unzip -q -o "$TMP_DL/platform.zip" android-9/android.jar -d "$TMP_DL" \
     && hash_ok "$TMP_DL/android-9/android.jar" "$ANDROID_JAR_SHA256"; then
    mv "$TMP_DL/android-9/android.jar" "$T/android.jar"
    echo "    android.jar scaricato e verificato"
  else
    manca "tools/android.jar" "android.jar della piattaforma Android API 28, dall'Android SDK"
  fi
fi

usa_vicino d8.jar
if [ ! -f "$T/d8.jar" ]; then
  echo "==> tools/d8.jar mancante: scarico R8/D8 $R8_VERSION da Google Maven"
  if curl -fsSL --retry 3 -o "$TMP_DL/r8.jar" "$R8_URL" && hash_ok "$TMP_DL/r8.jar" "$R8_SHA256"; then
    mv "$TMP_DL/r8.jar" "$T/d8.jar"
    echo "    d8.jar scaricato e verificato"
  else
    manca "tools/d8.jar" "D8/R8 $R8_VERSION, com.android.tools:r8 da Google Maven"
  fi
fi

# libreria di firma: apksigner.jar (Occorrente) o apksig.jar (Google Maven), se d8.jar non la contiene già
usa_vicino apksigner.jar
SIGN_CP="$T/d8.jar"
if [ -f "$T/apksigner.jar" ]; then
  SIGN_CP="$T/apksigner.jar:$T/d8.jar"
elif ! unzip -l "$T/d8.jar" 'com/android/apksig/ApkSigner.class' >/dev/null 2>&1; then
  if [ ! -f "$T/apksig.jar" ]; then
    echo "==> tools/apksig.jar mancante: scarico apksig $APKSIG_VERSION da Google Maven"
    if curl -fsSL --retry 3 -o "$TMP_DL/apksig.jar" "$APKSIG_URL" && hash_ok "$TMP_DL/apksig.jar" "$APKSIG_SHA256"; then
      mv "$TMP_DL/apksig.jar" "$T/apksig.jar"
      echo "    apksig.jar scaricato e verificato"
    else
      manca "tools/apksig.jar" "libreria di firma com.android.tools.build:apksig da Google Maven"
    fi
  fi
  SIGN_CP="$T/d8.jar:$T/apksig.jar"
fi

# chiave di firma (segreta, mai copiata): KEYSTORE, poi keys/ del repository, poi ../keys (Occorrente)
if [ -z "${KEYSTORE:-}" ]; then
  if [ -f "$ROOT/keys/platform.p12" ]; then KEYSTORE="$ROOT/keys/platform.p12"; else KEYSTORE="$ROOT/../keys/platform.p12"; fi
fi
[ -f "$KEYSTORE" ] || manca "keys/platform.p12" "chiave di firma platform delle app MG4, dalla cartella segreti dell'Occorrente (mai nel repository)"

# ponte dei log (segreto, mai copiato): tools/ del repository, poi ../tools, poi le variabili MG4_LOG_TOKEN / MG4_LOG_RELAY
LOG_TOKEN="$T/log-token.txt"; [ -f "$LOG_TOKEN" ] || LOG_TOKEN="$ROOT/../tools/log-token.txt"
LOG_RELAY="$T/log-relay.txt"; [ -f "$LOG_RELAY" ] || LOG_RELAY="$ROOT/../tools/log-relay.txt"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/tools"

SRC="$APP/java"
MANIFEST="$APP/AndroidManifest.xml"
RENAME=()
ASSETS=()
if [ -d "$APP/assets" ]; then ASSETS=(-A "$APP/assets"); fi

echo "==> risorse (aapt2)"
"$T/aapt2" compile --dir "$APP/res" -o "$OUT/res/compiled.zip"
"$T/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" "${RENAME[@]}" "${ASSETS[@]}" \
  --min-sdk-version 26 --target-sdk-version 28 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  --java "$OUT/gen" \
  -o "$OUT/base.apk" \
  "$OUT/res/compiled.zip"

echo "==> ponte dei log"
# 0.3.1: i log passano dal ponte Cloudflare come il launcher (PUT <ponte>/repos/…/contents/<percorso>), non più
# da api.github.com. Chiave del ponte: tools/log-token.txt (o MG4_LOG_TOKEN); indirizzo: tools/log-relay.txt
# (o MG4_LOG_RELAY). Mai nel repository, mai stampati; diventano una classe generata offuscata con XOR.
python3 - "$LOG_TOKEN" "$LOG_RELAY" "$OUT/gen/com/mg4/cam360/LogConfig.java" <<'PY'
import os, random, re, sys
src, rsrc, dst = sys.argv[1], sys.argv[2], sys.argv[3]
def leggi(path, env):
    if os.path.exists(path):
        return open(path).read().strip()
    return os.environ.get(env, "").strip()
tok = re.sub(r"[^A-Za-z0-9_\-]", "", leggi(src, "MG4_LOG_TOKEN"))
relay = leggi(rsrc, "MG4_LOG_RELAY").rstrip("/")
if relay and not re.fullmatch(r"https://[A-Za-z0-9.\-]+(/[A-Za-z0-9._\-/]*)?", relay):
    print("    ATTENZIONE: indirizzo del ponte non valido: non usato.")
    relay = ""
if tok.startswith(("ghp_", "github_pat_", "gho_", "ghs_")):
    print("    tools/log-token.txt contiene un token GitHub, non la chiave del ponte: non usato (mai token GitHub nell'APK).")
    tok = ""
def enc(txt):
    key = [random.randrange(1, 255) for _ in txt] or [0]
    return [ord(ch) ^ key[i] for i, ch in enumerate(txt)], key[:len(txt)]
ta, tb = enc(tok); ra, rb = enc(relay)
os.makedirs(os.path.dirname(dst), exist_ok=True)
j = lambda v: ",".join(map(str, v))
open(dst, "w").write(
    "package com.mg4.cam360;\n\n/** Generato da build.sh: non modificare, non salvare in git. */\n"
    "final class LogConfig {\n    private LogConfig() {}\n"
    "    private static final int[] A = {%s};\n    private static final int[] B = {%s};\n"
    "    private static final int[] C = {%s};\n    private static final int[] D = {%s};\n"
    "    private static String dec(int[] x, int[] y) {\n        char[] c = new char[x.length];\n"
    "        for (int i = 0; i < x.length; i++) c[i] = (char) (x[i] ^ y[i]);\n        return new String(c);\n    }\n"
    "    static String token() {\n        return dec(A, B);\n    }\n"
    "    static String relay() {\n        return dec(C, D);\n    }\n}\n"
    % (j(ta), j(tb), j(ra), j(rb)))
print("    chiave del ponte:", "presente" if tok else "ASSENTE")
print("    indirizzo del ponte:", "presente" if relay else "ASSENTE")
if not tok or not relay:
    print("    Compilo lo stesso, ma questo APK NON invierà i log (allega tools/log-token.txt e tools/log-relay.txt).")
PY

echo "==> java (javac, bytecode 8)"
find "$SRC" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
# API Java 8 dal JDK (lambda), API Android da android.jar
if ! javac -nowarn -encoding UTF-8 --release 8 -classpath "$ANDROID_JAR" \
     -d "$OUT/classes" @"$OUT/sources.txt" > "$OUT/javac.log" 2>&1; then
  grep -v 'Picked up JAVA_TOOL_OPTIONS' "$OUT/javac.log"
  echo "compilazione fallita"; exit 1
fi
grep -v -E '^(Picked up JAVA_TOOL_OPTIONS|Note: )' "$OUT/javac.log" || true

echo "==> dex (D8)"
find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
java -cp "$T/d8.jar" com.android.tools.r8.D8 --release --min-api 26 \
  --lib "$ANDROID_JAR" --output "$OUT/dex" @"$OUT/classes.txt" 2>&1 | grep -v 'Picked up JAVA_TOOL_OPTIONS' || true
test -f "$OUT/dex/classes.dex" || { echo "D8 fallito"; exit 1; }

echo "==> pacchetto"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/unsigned.apk" classes*.dex)

echo "==> firma"
javac -nowarn -d "$OUT/tools" -cp "$SIGN_CP" "$T/src/Sign.java" 2>&1 | grep -v 'Picked up' || true
java -cp "$OUT/tools:$SIGN_CP" Sign "$KEYSTORE" "$KEY_PASS" "$KEY_ALIAS" \
  "$OUT/unsigned.apk" "$OUT/$OUT_NAME" 2>&1 | grep -v 'Picked up' || true
test -f "$OUT/$OUT_NAME"
ls -la "$OUT/$OUT_NAME"
