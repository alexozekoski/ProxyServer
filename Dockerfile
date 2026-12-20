# ProxyServer: load-balancing reverse proxy (github.alexozekoski.http.proxyio.ProxyServer)
#
#   docker build -t proxyserver .
#   docker run -d --name proxyserver --restart unless-stopped --network host \
#     -v /etc/proxyserver:/app/config proxyserver [settings file]
#
# Host network: no -p. The proxy opens only the ports of its settings ("port", and
# "https_port" when an app has ssl: TCP, and UDP for HTTP/3) and every other port
# of the host stays free for other containers. It sees the real client IPs and
# reaches the services of the host at 127.0.0.1. The panel answers on the same
# port, for the hosts of admin.host (painel.<IP or domain>).
#
# The settings live outside the container: /app/config is a folder of the host
# (Linux: /etc/proxyserver). When that folder has no env.json, the default
# settings (docker/env.json) are copied there on start; a proxy.json of older
# versions is used while there is no env.json. See README.md, Docker.
#
# HTTPS: certbot and openssl are in the image, so an app with "ssl": true gets its
# certificate from Let's Encrypt by the proxy itself. /etc/letsencrypt points to
# /app/config/letsencrypt: the certificates stay in the host folder too.

FROM eclipse-temurin:25-jre

LABEL org.opencontainers.image.title="ProxyServer" \
      org.opencontainers.image.description="Load-balancing reverse proxy built on HttpServer (proxyio)"

WORKDIR /app

# Runs without root as "proxyserver" (the base image already has a "proxy" user, uid 13),
# with a fixed uid so a host folder can be given to it (chown 10001).
# On the host network a user that is not root cannot open ports below 1024, so java
# gets that one capability (cap_net_bind_service); a program with file capabilities
# ignores its relative library path, so the JDK's lib folders go to ld.so.conf.
RUN groupadd --system --gid 10001 proxyserver \
    && useradd --system --uid 10001 --gid proxyserver --home-dir /app --shell /usr/sbin/nologin proxyserver \
    && mkdir -p /app/config /var/lib/letsencrypt /var/log/letsencrypt \
    && chown proxyserver:proxyserver /app/config /var/lib/letsencrypt /var/log/letsencrypt \
    && apt-get update \
    && apt-get install -y --no-install-recommends libcap2-bin certbot openssl \
    && rm -rf /etc/letsencrypt \
    && ln -s /app/config/letsencrypt /etc/letsencrypt \
    && setcap 'cap_net_bind_service=+ep' "$(readlink -f "$JAVA_HOME/bin/java")" \
    && printf '%s\n' "$JAVA_HOME/lib" "$JAVA_HOME/lib/server" > /etc/ld.so.conf.d/java.conf \
    && ldconfig \
    && apt-get purge -y libcap2-bin \
    && apt-get autoremove -y \
    && rm -rf /var/lib/apt/lists/*

COPY --chown=proxyserver:proxyserver dist/ProxyServer.jar /app/ProxyServer.jar
COPY --chown=proxyserver:proxyserver dist/public /app/public
COPY --chown=proxyserver:proxyserver docker/env.json /app/env.default.json

USER proxyserver

# Settings folder: mount a host folder here
VOLUME ["/app/config"]

ENV PROXY_CONFIG=/app/config/env.json \
    JAVA_OPTS="-XX:MaxRAMPercentage=75" \
    HEALTH_PORT=80

# 80 = proxy and panel, 443 = HTTPS of the apps with ssl, 443/udp = HTTP/3 (QUIC)
# (documentation only: with --network host nothing is published; open UDP 443 on
# the firewall of the host for HTTP/3)
EXPOSE 80 443 443/udp

# Healthy while the proxy port accepts connections (HEALTH_PORT = "port" of the settings)
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/${HEALTH_PORT}' || exit 1

# The folder of the certificates (/etc/letsencrypt) is created in the host folder first.
# Settings file: the argument of docker run (docker run ... proxyserver /app/config/other.json),
# else $PROXY_CONFIG (-e PROXY_CONFIG=...), else /app/config/env.json (or the proxy.json of
# older versions, while there is no env.json). When it does not
# exist it is created from the default settings; then java runs in place of the shell
# (exec), so docker stop (SIGTERM) reaches the proxy and it stops gracefully.
ENTRYPOINT ["/bin/sh", "-c", "mkdir -p /app/config/letsencrypt 2>/dev/null; CONFIG=\"${1:-$PROXY_CONFIG}\"; if [ -z \"$1\" ] && [ ! -f \"$CONFIG\" ] && [ -f /app/config/proxy.json ]; then CONFIG=/app/config/proxy.json; echo \"Using /app/config/proxy.json: rename it to env.json in the host folder.\"; fi; if [ ! -f \"$CONFIG\" ]; then if cp /app/env.default.json \"$CONFIG\" 2>/dev/null; then echo \"Created $CONFIG with the default settings: edit it in the host folder.\"; else echo \"Settings file not found: $CONFIG. Put it in the host folder mounted on /app/config, or let uid $(id -u) write there.\" >&2; exit 1; fi; fi; exec java $JAVA_OPTS -jar /app/ProxyServer.jar \"$CONFIG\"", "proxyserver"]
