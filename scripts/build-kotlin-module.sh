#!/bin/sh
# Gera toolchain/kotlin-compiler.zip: o kotlin-compiler-embeddable
# sem backends JS/Wasm/Native, daemon, REPL e scripting, dexificado
# com D8 (4 dexes, ~15 MB) + recursos. A IDE carrega o módulo com
# DexClassLoader só ao compilar projetos .kt.
set -e
cd "$(dirname "$0")/.."
WORK=kotlin-test
mkdir -p "$WORK"
cd "$WORK"
if [ ! -f kotlin-compiler-embeddable.jar ]; then
  curl -L -o kotlin-compiler-embeddable.jar \
    https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-compiler-embeddable/2.1.0/kotlin-compiler-embeddable-2.1.0.jar
fi
python3 strip.py
java -Xmx3g -cp ../toolchain/d8.jar com.android.tools.r8.D8 \
  --min-api 26 --lib ../../android/jar/android.jar \
  --output d8-out.zip kotlin-stripped.jar
python3 pack.py
ls -lh ../toolchain/kotlin-compiler.zip
