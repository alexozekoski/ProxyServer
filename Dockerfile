# ProxyServer: load-balancing reverse proxy (github.alexozekoski.http.proxyio.ProxyServer)
#
#   docker build -t proxyserver .
#   docker run -d --name proxyserver --restart unless-stopped \
#     -p 8080:8080 -p 9090:9090 -v <host folder>:/app/config proxyserver [settings file]
#
# The settings live outside the container: /app/config is a folder of the host
# (Linux: /etc/proxyserver, Windows: C:\ProxyServer\config). When that folder
# has no proxy.json, the default settings (docker/proxy.json) are copied there
# on start, to be edited on the host. See README.md, section Docker.

FROM eclipse-temurin:25-jre

LABEL org.opencontainers.image.title="ProxyServer" \
      org.opencontainers.image.description="Load-balancing reverse proxy built on HttpServer (proxyio)"

WORKDIR /app

# Runs without root as "proxyserver" (the base image already has a "proxy" user, uid 13),
# with a fixed uid so a host folder can be given to it (chown 10001)
RUN groupadd --system --gid 10001 proxyserver \
    && useradd --system --uid 10001 --gid proxyserver --home-dir /app --shell /usr/sbin/nologin proxyserver \
    && mkdir -p /app/config \
    && chown proxyserver:proxyserver /app/config

COPY --chown=proxyserver:proxyserver dist/ProxyServer.jar /app/ProxyServer.jar
COPY --chown=proxyserver:proxyserver docker/proxy.json /app/proxy.default.json

USER proxyserver

# Settings folder: mount a host folder here
VOLUME ["/app/config"]

ENV PROXY_CONFIG=/app/config/proxy.json \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"

# 8080 = proxy (HTTP), 9090 = admin screens; HTTPS (https_port) only if an app has "ssl"
EXPOSE 8080 9090

# Healthy while the proxy port accepts connections (change the port if you change "port")
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080' || exit 1

# Settings file: the argument of docker run (docker run ... proxyserver /app/config/other.json),
# else $PROXY_CONFIG (-e PROXY_CONFIG=...), else /app/config/proxy.json. When it does not
# exist it is created from the default settings; then java runs in place of the shell
# (exec), so docker stop (SIGTERM) reaches the proxy and it stops gracefully.
ENTRYPOINT ["/bin/sh", "-c", "CONFIG=\"${1:-$PROXY_CONFIG}\"; if [ ! -f \"$CONFIG\" ]; then if cp /app/proxy.default.json \"$CONFIG\" 2>/dev/null; then echo \"Created $CONFIG with the default settings: edit it in the host folder.\"; else echo \"Settings file not found: $CONFIG. Put it in the host folder mounted on /app/config, or let uid $(id -u) write there.\" >&2; exit 1; fi; fi; exec java $JAVA_OPTS -jar /app/ProxyServer.jar \"$CONFIG\"", "proxyserver"]
