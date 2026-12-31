#!/usr/bin/env bash
# Start the production backend with the same paths/profile as component-hub.service.
set -euo pipefail
umask 027

APP_HOME="${APP_HOME:-/opt/component-hub}"
APP_JAR="${APP_JAR:-$APP_HOME/app.jar}"
CONFIG_DIR="${CONFIG_DIR:-/etc/component-hub}"
LOG_DIR="${LOG_DIR:-/home/logs/component-hub}"
RUN_DIR="${RUN_DIR:-/var/lib/component-hub/run}"
HEALTH_URL="${HEALTH_URL:-http://127.0.0.1:8080/actuator/health}"
START_TIMEOUT="${START_TIMEOUT:-120}"
PID_FILE="$RUN_DIR/component-hub.pid"
CONSOLE_LOG="$LOG_DIR/console.log"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }

for directory in "$APP_HOME" "$APP_JAR" "$CONFIG_DIR" "$LOG_DIR" "$RUN_DIR"; do
    [[ "$directory" == /* ]] || fail "Use absolute directory paths: $directory"
done
[[ "$START_TIMEOUT" =~ ^[1-9][0-9]{0,3}$ ]] || fail 'START_TIMEOUT must be 1-9999 seconds.'
[[ -r "$APP_JAR" ]] || fail "JAR is not readable: $APP_JAR"
[[ -r "$CONFIG_DIR/application-prod.yml" ]] || fail "Production configuration is not readable: $CONFIG_DIR/application-prod.yml"
for tool in curl flock nohup; do
    command -v "$tool" >/dev/null 2>&1 || fail "Required command is missing: $tool"
done
if [[ -n "${JAVA_HOME:-}" ]]; then
    JAVA_BIN="$JAVA_HOME/bin/java"
else
    JAVA_BIN="$(command -v java)" || fail 'Set JAVA_HOME to a Java 21 installation.'
fi
[[ -x "$JAVA_BIN" ]] || fail "Java is not executable: $JAVA_BIN"
JAVA_VERSION="$("$JAVA_BIN" -version 2>&1)" || fail 'Cannot run Java.'
[[ "$JAVA_VERSION" =~ version[[:space:]]+\"21[.\"] ]] || fail 'This release requires Java 21.'

mkdir -p -- "$LOG_DIR/preview-build" "$RUN_DIR" || fail 'Create the log/data directories and grant the service account write permission first.'
[[ -w "$LOG_DIR" && -w "$RUN_DIR" ]] || fail 'Log and run directories must be writable by the service account.'
[[ ! -e "$CONSOLE_LOG" || -w "$CONSOLE_LOG" ]] || fail "Console log is not writable: $CONSOLE_LOG"
# Serialize starts. Close this descriptor in the Java child so the lock is released when this script exits.
exec 9>"$RUN_DIR/start.lock"
flock -n 9 || fail 'Another startup check is already running.'
if [[ -f "$PID_FILE" ]]; then
    read -r OLD_PID < "$PID_FILE" || OLD_PID=''
    if [[ "$OLD_PID" =~ ^[1-9][0-9]*$ ]] && kill -0 "$OLD_PID" 2>/dev/null; then
        fail "PID $OLD_PID is still running. Check it before starting another instance."
    fi
    rm -f -- "$PID_FILE"
fi
if curl --fail --silent --max-time 2 "$HEALTH_URL" >/dev/null 2>&1; then
    fail "A service is already responding at $HEALTH_URL. Check the existing instance first."
fi

cd -- "$APP_HOME"
printf 'Starting Component Hub: profile=prod, jar=%s, logs=%s\n' "$APP_JAR" "$LOG_DIR"
# Do not inherit a previously exported oracle/local profile or profile includes.
unset SPRING_PROFILES_INCLUDE
export SPRING_PROFILES_ACTIVE=prod
nohup "$JAVA_BIN" -jar "$APP_JAR" \
    --spring.profiles.active=prod \
    "--spring.config.additional-location=file:${CONFIG_DIR%/}/" \
    "--logging.file.path=$LOG_DIR" \
    "--component-hub.preview.bundle.log-directory=$LOG_DIR/preview-build" \
    </dev/null >>"$CONSOLE_LOG" 2>&1 9>&- &
APP_PID=$!
if ! printf '%s\n' "$APP_PID" > "$PID_FILE"; then
    kill -TERM "$APP_PID" 2>/dev/null || true
    fail 'Cannot save the PID file; stopped the process started by this script.'
fi

DEADLINE=$((SECONDS + START_TIMEOUT))
while (( SECONDS < DEADLINE )); do
    if ! kill -0 "$APP_PID" 2>/dev/null; then
        rm -f -- "$PID_FILE"
        fail "Startup process exited. Read $CONSOLE_LOG and $LOG_DIR/error.log."
    fi
    if curl --fail --silent --max-time 2 "$HEALTH_URL" >/dev/null 2>&1; then
        # Catch a bind failure when another service answered the readiness request.
        if ! kill -0 "$APP_PID" 2>/dev/null; then
            rm -f -- "$PID_FILE"
            fail "Startup process exited. Read $CONSOLE_LOG."
        fi
        printf 'Component Hub is healthy. PID=%s; PID file=%s\n' "$APP_PID" "$PID_FILE"
        printf 'Application: %s/application.log\nErrors: %s/error.log\nConsole: %s\n' "$LOG_DIR" "$LOG_DIR" "$CONSOLE_LOG"
        exit 0
    fi
    sleep 2
done
fail "Health check timed out. PID $APP_PID is still recorded; inspect logs before retrying."
