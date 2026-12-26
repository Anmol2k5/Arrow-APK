#!/usr/bin/env bash
# Synthetic JDK classes exercise the auditor itself; not production Android evidence.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
d=$(mktemp -d); trap 'rm -rf -- "$d"' EXIT
option=(--add-exports java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED)
javac="${JAVA_HOME:+$JAVA_HOME/bin/}javac"; java="${JAVA_HOME:+$JAVA_HOME/bin/}java"; jar="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
mkdir -p "$d/classes" "$d/tool"
cat >"$d/Ingress.java" <<'JAVA'
package dev.arrow.apk;
final class Ingress {
  static void heard(){Bridge.choose(1);}
  static String dead(){ return "HiddenGoal.finished"; }
  static Runnable offer(){return HiddenGoal::finished;}
  static void propose$lambda$10$lambda$82(){ Accepted.review(); }
  static void inspect$walk$lambda$4$lambda$7(){ Accepted.review(); }
  static Runnable review(){return ()->{Accepted.review();};}
}
final class Bridge {
  static void choose(int user){ Accepted.review(); }
  // Referenced method name is identical, but this overload never runs from heard.
  static void choose(String privateValue){ HiddenGoal.finished(); }
}
final class Accepted { static void review(){} }
final class HiddenGoal {static void finished(){} }
JAVA
"$javac" -d "$d/classes" "$d/Ingress.java"; "$jar" cf "$d/fixture.jar" -C "$d/classes" .
"$javac" "${option[@]}" -d "$d/tool" "$root/qa/brain/ReleaseBrainPaths.java"
run(){ "$java" "${option[@]}" -cp "$d/tool" ReleaseBrainPaths "$d/fixture.jar" "$d/rules" >"$d/out" 2>&1; }
printf 'verified\tIngress\theard\tAccepted\treview\t2\n' >"$d/rules";run;grep -q 'Bridge.choose(I)V' "$d/out"
printf 'reviewed\tIngress\t@lambda:review\tAccepted\treview\t1\n' >"$d/rules";run;grep -Fq 'lambda$review$' "$d/out"
printf 'kotlin-reviewed\tIngress\t@ktlambda:propose\tAccepted\treview\t1\n' >"$d/rules";run;grep -Fq 'propose$lambda$10$lambda$82' "$d/out"
printf 'local-worker\tIngress\t@ktlocal:inspect:walk\tAccepted\treview\t1\n' >"$d/rules";run;grep -Fq 'inspect$walk$lambda$4$lambda$7' "$d/out"
for row in $'wrong-local-owner\tIngress\t@ktlocal:check:walk\tAccepted\treview\t1' $'wrong-local-method\tIngress\t@ktlocal:inspect:write\tAccepted\treview\t1' $'wrong-kotlin-enclosing\tIngress\t@ktlambda:other\tAccepted\treview\t1' $'not-a-callback\tIngress\t@lambda:heard\tAccepted\treview\t3' $'disconnected\tIngress\theard\tHiddenGoal\tfinished\t4' $'mere-string\tIngress\tdead\tHiddenGoal\tfinished\t7' $'queued-not-called\tIngress\toffer\tHiddenGoal\tfinished\t4' $'too-deep\tIngress\theard\tAccepted\treview\t1' $'missing-entry\tIngress\toffline\tAccepted\treview\t2'; do
 printf '%s\n' "$row" >"$d/rules"; if run; then echo 'Invalid execution link accepted' >&2; exit 1; fi; grep -q 'Missing compiled production path' "$d/out"
done
: >"$d/rules"; if run; then exit 1; fi; grep -q 'No compiled paths' "$d/out"
echo '14 bytecode auditor cases passed: positive and negative callback identity, real two-hop, overload isolation, inert text, unexecuted callback, hop budget, missing and empty requirements.'
