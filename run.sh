#!/usr/bin/env bash
# macOS/Linux version of run.ps1: ANTLR code generation, compile, then either the JUnit 5 suite or the app.
#   ./run.sh                          run every test (assertions enabled)
#   ./run.sh build                    generate the parser and compile only
#   ./run.sh app demo                 Assignment 2 demo
#   ./run.sh app simulate policies/default.mimir 90 4
#   ./run.sh app serve 8080           showcase page at http://127.0.0.1:8080/
# Uses JAVA_HOME if set, else Homebrew's openjdk@17, else java and javac on PATH. Needs JDK 9+ for --release 8.
set -euo pipefail
P="$(cd "$(dirname "$0")" && pwd)"
TASK="${1:-test}"; [ $# -gt 0 ] && shift
case "$TASK" in test|build|app) ;; *) echo "usage: ./run.sh [test|build|app ...]" >&2; exit 2 ;; esac
if [ -n "${JAVA_HOME:-}" ]; then J="$JAVA_HOME/bin/"
elif [ -x /opt/homebrew/opt/openjdk@17/bin/javac ]; then J=/opt/homebrew/opt/openjdk@17/bin/
else J=""; fi
ANTLR="$P/lib/antlr4-4.9.3-complete.jar"
JUNIT="$P/lib/junit-platform-console-standalone-1.10.5.jar"
GEN="$P/build/gen/mimir/dsl/parser"; CLS="$P/build/classes"
rm -rf "$GEN" "$CLS"; mkdir -p "$GEN" "$CLS"
"${J}java" -jar "$ANTLR" -Dlanguage=Java -visitor -no-listener -package mimir.dsl.parser -Xexact-output-dir -o "$GEN" "$P/grammar/Mimir.g4"
# the project path may contain spaces, so the source list goes through an argument file
ARGF="$P/build/sources.txt"
{ find "$P/build/gen" "$P/src" -name '*.java'; if [ "$TASK" = test ]; then find "$P/test" -name '*.java'; fi; } | sed 's/.*/"&"/' > "$ARGF"
"${J}javac" --release 8 -encoding UTF-8 -Xlint:unchecked -Xlint:-options -cp "$ANTLR:$JUNIT" -d "$CLS" @"$ARGF"
[ "$TASK" = build ] && exit 0
cd "$P"
if [ "$TASK" = app ]; then exec "${J}java" -ea -cp "$CLS:$ANTLR" mimir.app.MimirApp "$@"; fi
exec "${J}java" -ea -jar "$JUNIT" execute --disable-banner --disable-ansi-colors --details=tree \
  --details-theme=ascii --class-path "$CLS:$ANTLR" --select-package mimir
