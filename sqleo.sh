#!/bin/sh
set -eu
SQLEO_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
# A separate portable profile protects any pre-existing SQLeo installation.
umask 077
mkdir -p "$SQLEO_DIR/profile/.sqleo.config"
cd "$SQLEO_DIR"
SQLEO_JAVA=java
for SQLEO_CANDIDATE in /usr/lib/jvm/java-21-openjdk-*/bin/java; do
    if [ -x "$SQLEO_CANDIDATE" ]; then SQLEO_JAVA="$SQLEO_CANDIDATE"; break; fi
done
exec "$SQLEO_JAVA" -Duser.home="$SQLEO_DIR/profile" -cp "$SQLEO_DIR/SQLeoVQB.jar:$SQLEO_DIR/lib/*" com.sqleo.environment.Application "$@"
