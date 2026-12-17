#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
python3 tests/check_migration.py
# Paper runtimeの依存jarを読み取り専用で利用（サーバーの起動・変更はしない）。
PAPER_LIBRARIES=${PAPER_LIBRARIES:-/opt/minecraft/libraries}
CP='out:libs/*'
while IFS= read -r jar; do CP="$CP:$jar"; done < <(find "$PAPER_LIBRARIES" -name '*.jar')
mkdir -p tests/.classes
javac --release 21 -encoding UTF-8 -cp "$CP" -d tests/.classes tests/*.java
java -ea -cp "tests/.classes:$CP" jp.chiikawa.hwbossarena.CompatibilityChecks
