#!/bin/sh
# Star (ProxyServer) in Docker: start, stop, restart and update the container.
#
#   sh docker/proxyserver.sh start     creates the container (and the image, the first time) or starts it again
#   sh docker/proxyserver.sh restart   restarts the proxy (new ports in the settings, or a stuck process)
#   sh docker/proxyserver.sh stop      stops it; it stays stopped, even after a reboot, until "start"
#   sh docker/proxyserver.sh update    git pull, new image, new container; the settings stay in the host folder
#   sh docker/proxyserver.sh status    state, health, restart policy and since when it runs
#   sh docker/proxyserver.sh logs      follows what the proxy prints (Ctrl+C to leave)
#
# The container runs with --restart unless-stopped: when the server reboots,
# Docker (enabled on boot) starts it again by itself, and it comes back when
# java ends, unless it was stopped with "stop".
#
# Defaults, which environment variables change:
#   NAME=proxyserver  IMAGE=proxyserver  CONFIG_DIR=/etc/proxyserver  STOP_TIMEOUT=15
#   e.g.  CONFIG_DIR=/srv/proxy sh docker/proxyserver.sh start
set -eu

NAME="${NAME:-proxyserver}"
IMAGE="${IMAGE:-proxyserver}"
CONFIG_DIR="${CONFIG_DIR:-/etc/proxyserver}"
STOP_TIMEOUT="${STOP_TIMEOUT:-15}" # seconds to finish the requests in progress (more than drain_timeout)
REPO="$(cd "$(dirname "$0")/.." && pwd)"
SCRIPT="sh docker/proxyserver.sh"

exists() {
    docker container inspect "$NAME" >/dev/null 2>&1
}

running() {
    [ "$(docker container inspect -f '{{.State.Running}}' "$NAME" 2>/dev/null)" = "true" ]
}

status() {
    if ! exists; then
        echo "$NAME: no container (create it with: $SCRIPT start)"
        return 1
    fi
    docker container inspect -f '{{.Name}}: {{.State.Status}}{{if and .State.Running .State.Health}}, health {{.State.Health.Status}}{{end}}, restart {{.HostConfig.RestartPolicy.Name}}, {{if .State.Running}}since {{.State.StartedAt}}{{else}}stopped at {{.State.FinishedAt}}{{end}}' "$NAME" | sed 's#^/##'
}

build() {
    echo "Building the image $IMAGE from $REPO..."
    docker build -q -t "$IMAGE" "$REPO" >/dev/null
}

create() {
    mkdir -p "$CONFIG_DIR"
    docker run -d --name "$NAME" --restart unless-stopped --network host \
        --stop-timeout "$STOP_TIMEOUT" \
        -v "$CONFIG_DIR:/app/config" \
        "$IMAGE" >/dev/null
    echo "Created the container $NAME (settings in $CONFIG_DIR)"
}

# Waits for the summary the proxy prints once it listens, and shows it; shows
# the end of the log when the container stops instead.
wait_started() {
    since="$1"
    i=0
    while [ "$i" -lt 30 ]; do
        if ! running; then
            echo "$NAME stopped while starting:"
            docker logs --tail 30 "$NAME" 2>&1
            return 1
        fi
        if docker logs --since "$since" "$NAME" 2>&1 | grep -q 'Press Ctrl+C to stop'; then
            docker logs --since "$since" "$NAME" 2>&1 | sed -n '/^Proxy started\|^No settings file/,/Press Ctrl+C to stop/p' | grep -v 'Press Ctrl+C'
            status
            return 0
        fi
        sleep 1
        i=$((i + 1))
    done
    echo "$NAME did not finish starting in 30 seconds; see: $SCRIPT logs"
    return 1
}

now() {
    date -u +%Y-%m-%dT%H:%M:%SZ
}

case "${1:-}" in
    start)
        if running; then
            echo "$NAME is already running"
            status
            exit 0
        fi
        since="$(now)"
        if exists; then
            docker start "$NAME" >/dev/null
            echo "Started $NAME"
        else
            docker image inspect "$IMAGE" >/dev/null 2>&1 || build
            create
        fi
        wait_started "$since"
        ;;
    stop)
        if running; then
            docker stop -t "$STOP_TIMEOUT" "$NAME" >/dev/null
            echo "Stopped $NAME (it starts again only with: $SCRIPT start)"
        else
            status || true
        fi
        ;;
    restart)
        if ! exists; then
            exec sh "$0" start
        fi
        since="$(now)"
        docker restart -t "$STOP_TIMEOUT" "$NAME" >/dev/null
        echo "Restarted $NAME"
        wait_started "$since"
        ;;
    update)
        git -C "$REPO" pull --ff-only
        old="$(docker image inspect -f '{{.Id}}' "$IMAGE" 2>/dev/null || true)"
        build # while the old container still runs: it is down only for the swap
        if exists; then
            docker stop -t "$STOP_TIMEOUT" "$NAME" >/dev/null 2>&1 || true
            docker rm "$NAME" >/dev/null
        fi
        since="$(now)"
        create
        new="$(docker image inspect -f '{{.Id}}' "$IMAGE")"
        if [ -n "$old" ] && [ "$old" != "$new" ]; then
            docker image rm "$old" >/dev/null 2>&1 || true # the previous image, no longer used
        fi
        wait_started "$since"
        ;;
    status)
        status
        ;;
    logs)
        exec docker logs -f --tail "${TAIL:-100}" "$NAME"
        ;;
    *)
        echo "Usage: $SCRIPT start | stop | restart | update | status | logs"
        exit 1
        ;;
esac
