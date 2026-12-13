#!/bin/bash
# Host only: SoftapEntry against the two-entry vendor file.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
JAVAC=${JAVAC:-javac}
JAVA=${JAVA:-java}
"$JAVAC" --release 8 -nowarn -Xlint:-options -d "$W" "$ROOT/native/SoftapEntry.java" "$ROOT/native/tests/SoftapEntryTest.java"
"$JAVA" -cp "$W" SoftapEntryTest "$W"
