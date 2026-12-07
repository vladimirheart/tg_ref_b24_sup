#!/bin/sh
# Sourced by the project launchers. Environment changes stay in their process.
iguana_resolve_java_home() {
  if [ -n "${JAVA_HOME_25:-}" ]; then
    JAVA_HOME="$JAVA_HOME_25"
    export JAVA_HOME
  fi
  if [ -n "${JAVA_HOME:-}" ]; then
    JAVA_BIN="$JAVA_HOME/bin/java"
  else
    JAVA_BIN="$(command -v java 2>/dev/null || true)"
  fi
  if [ -z "$JAVA_BIN" ] || [ ! -x "$JAVA_BIN" ]; then
    echo '[ERROR] JDK 25 or newer is required. Set JAVA_HOME_25 or JAVA_HOME.' >&2
    return 1
  fi
  JAVA_VERSION="$("$JAVA_BIN" -version 2>&1 | awk -F\" '/version/ {print $2; exit}')"
  JAVA_MAJOR="${JAVA_VERSION%%.*}"
  case "$JAVA_MAJOR" in
    ''|*[!0-9]*) echo '[ERROR] Unable to verify the Java version.' >&2; return 1 ;;
  esac
  if [ "$JAVA_MAJOR" -lt 25 ]; then
    echo "[ERROR] JDK 25 or newer is required; found $JAVA_VERSION. Set JAVA_HOME_25 or JAVA_HOME." >&2
    return 1
  fi
  if [ -n "${JAVA_HOME:-}" ]; then PATH="$JAVA_HOME/bin:$PATH"; export PATH; fi
}
