#!/usr/bin/env bash
# Gradle nel container (JDK 17 + SDK 36), mai sull'host. Stesso schema di ron1n-tv/tools/gradle.sh:
# container acceso con il daemon, cache Gradle nel volume ron1n-gradle condiviso.
# Firma: se c'è ~/.android/debug.keystore (o RON1N_KEYSTORE) le build release la usano.
# Uso: tools/gradle.sh :app:assembleRelease test     |  tools/gradle.sh --stop
set -euo pipefail
cd "$(dirname "$0")/.."
IMAGE=ron1n/android-builder:36
NAME=ron1n-tvos-gradle
if [ "${1:-}" = "--stop" ]; then
  docker exec "$NAME" ./gradlew --stop >/dev/null 2>&1 || true
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  exit 0
fi
if [ "$(docker inspect -f '{{.State.Running}}' "$NAME" 2>/dev/null)" != "true" ]; then
  docker rm -f "$NAME" >/dev/null 2>&1 || true
  docker volume create ron1n-gradle >/dev/null
  KEYSTORE="${RON1N_KEYSTORE:-$HOME/.android/debug.keystore}"
  KEY_ARGS=()
  [ -f "$KEYSTORE" ] && KEY_ARGS=(-v "$KEYSTORE":/keys/release.keystore:ro \
    -e RON1N_STORE_FILE=/keys/release.keystore -e RON1N_KEY_ALIAS="${RON1N_KEY_ALIAS:-androiddebugkey}" \
    -e RON1N_KEY_PASSWORD="${RON1N_KEY_PASSWORD:-android}" -e RON1N_STORE_PASSWORD="${RON1N_STORE_PASSWORD:-android}")
  docker run -d --name "$NAME" --init -u "$(id -u):$(id -g)" -e HOME=/tmp "${KEY_ARGS[@]}" \
    -v "$PWD":/work -v ron1n-gradle:/gradle -w /work "$IMAGE" sleep infinity >/dev/null
fi
exec docker exec "$NAME" ./gradlew --daemon -Dorg.gradle.daemon.idletimeout=3600000 "$@"
