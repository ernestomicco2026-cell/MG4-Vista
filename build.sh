#!/usr/bin/env bash
# Compila MG4 Vista (app unica per tutti i modelli, il modello si riconosce da solo) senza Gradle: aapt2 -> javac -> D8 -> firma (v1+v2).
# Uso: ./build.sh            (versione da version.properties)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
T="$ROOT/../tools"
APP="$ROOT/app"
OUT="$ROOT/build"
ANDROID_JAR="$T/android.jar"
KEYSTORE="${KEYSTORE:-$ROOT/../keys/platform.p12}"
KEY_PASS="${KEY_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-platform}"

source "$ROOT/version.properties"   # VERSION_CODE, VERSION_NAME
OUT_NAME="MG4-Vista-$VERSION_NAME${APK_SUFFIX:-}.apk"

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
python3 - "$T/log-token.txt" "$T/log-relay.txt" "$OUT/gen/com/mg4/cam360/LogConfig.java" <<'PY'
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
    print("    Compilo lo stesso, ma questo APK NON invierà i log.")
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
javac -nowarn -d "$OUT/tools" -cp "$T/apksigner.jar:$T/d8.jar" "$T/src/Sign.java" 2>&1 | grep -v 'Picked up' || true
java -cp "$OUT/tools:$T/apksigner.jar:$T/d8.jar" Sign "$KEYSTORE" "$KEY_PASS" "$KEY_ALIAS" \
  "$OUT/unsigned.apk" "$OUT/$OUT_NAME" 2>&1 | grep -v 'Picked up' || true
test -f "$OUT/$OUT_NAME"
ls -la "$OUT/$OUT_NAME"
