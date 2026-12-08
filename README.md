# ProxyServer

Executable of the **load-balancing reverse proxy** of the
[HttpServer](../HttpServer) project
(`github.alexozekoski.http.proxyio.ProxyServer`). This project does not
reimplement the proxy: it reads a JSON settings file, starts the proxy of the
dependency and stops it gracefully when the process ends. All the logic (apps,
backends, balancers, HTTPS/certbot, health check, admin screens, WebSocket,
HTTP/2) comes from HttpServer.

```
java -jar dist/ProxyServer.jar          (uses dist/proxy.json, the server's config)
```

---

## Contents

- [Layout](#layout)
- [Dependencies](#dependencies)
- [Build (Clean and Build)](#build-clean-and-build)
- [Running](#running)
- [Settings (`proxy.json`)](#settings-proxyjson)
- [Admin screens](#admin-screens)
- [Deploying to a server (git)](#deploying-to-a-server-git)
- [Docker](#docker)
- [Troubleshooting](#troubleshooting)

---

## Layout

```
ProxyServer/
├── src/proxyserver/ProxyServer.java   main: reads the JSON and starts proxyio.ProxyServer
├── proxy.json                         settings template (copied to dist/proxy.json)
├── docker/proxy.json                  default settings of the Docker image
├── Dockerfile                         image of the proxy (uses dist/ProxyServer.jar)
├── .dockerignore                      sends only the jar and docker/ to the image build
├── build.xml                          NetBeans build + -post-jar target (single jar)
├── nbproject/                         NetBeans project (Ant)
└── dist/                              made by Clean and Build, committed to git
    ├── ProxyServer.jar                single jar with every dependency inside
    ├── proxy.json                     the server's settings (not in git)
    └── .gitignore                     ignores dist/proxy.json
```

## Dependencies

The project references the neighbouring NetBeans projects, which must be in the
same parent folder:

| Dependency | From | Used for |
|---|---|---|
| `HttpServer.jar` | `../HttpServer` (NetBeans project) | the proxy (`proxyio`), the HTTP `Server`, the admin screens |
| `Scheduler.jar` | `../Scheduler` (NetBeans project) | threads/scheduler used by HttpServer (`ProxyIo.IO_SCHEDULER`) |
| `gson-2.15.0.jar` | `../HttpServer/lib` | reading the JSON settings |

```
projects/
├── HttpServer/
├── Scheduler/
└── ProxyServer/
```

gson is listed in `nbproject/project.properties`
(`file.reference.gson-2.15.0.jar=${project.HttpServer}/lib/gson-2.15.0.jar`)
so it goes into the build: HttpServer needs it at runtime.

## Build (Clean and Build)

In NetBeans, right-click the project → **Clean and Build**.

1. NetBeans first builds the referenced projects (Scheduler and HttpServer),
   then ProxyServer.
2. It makes `dist/ProxyServer.jar` and copies the dependencies to `dist/lib`.
3. The `-post-jar` target of `build.xml` merges everything into **one
   compressed jar** (`jar.compress=true`): the project classes + HttpServer +
   Scheduler + gson inside `dist/ProxyServer.jar`, without the dependencies'
   manifests and signatures. Then it deletes `dist/lib` and `dist/README.TXT`.
4. On every build it writes `dist/.gitignore` (ignores `proxy.json`), and it
   creates `dist/proxy.json` from the template `./proxy.json` **only when it
   does not exist yet**. A build never overwrites a settings file you already
   edited.

Result:

```
dist/
├── ProxyServer.jar   (~800 KB, runs on any machine with Java, no lib folder)
├── proxy.json        settings the proxy runs with on the server (ignored by git)
└── .gitignore
```

> NetBeans **Clean** deletes the whole `dist` folder, including your local
> `dist/proxy.json`; the build that follows creates `dist/.gitignore` and
> `dist/proxy.json` (from the template) again. This does not happen on the
> server, because there is no build there, only `git pull`.

From the command line (with Ant and the NetBeans properties set up):

```
ant clean jar
```

**Java version:** the project uses the `JDK_24` platform
(`javac.source/target=24`), so the jar made by NetBeans needs **Java 24 or
later** to run. The Docker image uses Java 25 (LTS).

## Running

```
java -jar dist/ProxyServer.jar                  (uses dist/proxy.json)
java -jar dist/ProxyServer.jar path/to/proxy.json
java -jar dist/ProxyServer.jar --help
```

Without an argument it uses the `proxy.json` **next to the jar**
(`dist/proxy.json`), whatever the current folder is. If there is none, it uses
the `proxy.json` of the current folder.

On start it prints the ports and the apps:

```
Proxy started with C:\...\ProxyServer\dist\proxy.json
  HTTP:  port 8080
  Admin: http://127.0.0.1:9090/
  App app: any host / -> http://127.0.0.1:3000 (least_connections)
Press Ctrl+C to stop.
127.0.0.1 "GET /index.html" 200 15 17ms app -> 127.0.0.1:3000
```

- Each request writes one log line (client, method and path, status, bytes,
  time, app and backend).
- **Ctrl+C** (or SIGTERM / `docker stop`) stops the proxy gracefully: no new
  connections, and it waits up to `drain_timeout` for the requests in progress.
- A missing settings file or invalid JSON prints an error and exits with code `1`.
- From the IDE: **Run** (F6) runs the classes in `build/` (not the jar), so it
  uses the `proxy.json` of the project folder.

## Settings (`proxy.json`)

The included template (all the traffic of port 8080 goes to `127.0.0.1:3000`):

```json
{
  "port": 8080,
  "apps": [
    {
      "name": "app",
      "path": "/",
      "backends": [{"host": "127.0.0.1", "port": 3000}],
      "balancer": "least_connections"
    }
  ],
  "watch_config": true,
  "admin": {"port": 9090, "username": "admin", "password": "change-me", "allow": ["127.0.0.1", "::1"]}
}
```

Main keys (times in milliseconds; a missing key keeps the default):

| Key | Default | Description |
|---|---|---|
| `port` | `8080` | HTTP port of the proxy |
| `https_port` | `443` | HTTPS port, opened only when an app has `ssl` |
| `apps` | — | list of apps; the first that matches domain + path takes the request |
| `apps[].domains` | any host | exact names or `*.example.com` |
| `apps[].path` | `/` | path prefix (`/api` takes `/api` and `/api/...`) |
| `apps[].backends` | — | `{"host", "port", "weight", "max_connections", "tls", "protocol": "h2"}` |
| `apps[].balancer` | `least_connections` | `round_robin`, `weighted_round_robin`, `ip_hash` |
| `apps[].sticky_cookie` | — | cookie that keeps a client on the same backend |
| `apps[].ssl` | — | `true` (certbot) or `{"key_store": "...", "password": "..."}` |
| `apps[].strip_prefix` / `rewrite_prefix` | `false` / — | rewrites the path sent to the backend |
| `connect_timeout` / `read_timeout` / `idle_timeout` | `5000` / `60000` / `60000` | time limits with the backend |
| `retries` | `1` | retries on another backend (only idempotent methods without a body) |
| `health_check` | off | `{"path": "/health", "interval": 5000, ...}` |
| `watch_config` | `false` | applies changes of the file without a restart (ports need a restart) |
| `drain_timeout` | `10000` | wait for the requests in progress when stopping |
| `admin` | off | monitoring screens (see below) |

Example with two apps, balancing and HTTPS:

```json
{
  "port": 80,
  "https_port": 443,
  "certbot": {"email": "admin@example.com"},
  "apps": [
    {"name": "api", "domains": ["example.com"], "path": "/api", "strip_prefix": true, "ssl": true,
     "backends": [{"host": "10.0.0.30", "port": 8081}, {"host": "10.0.0.31", "port": 8081}],
     "balancer": "round_robin"},
    {"name": "site", "domains": ["example.com", "www.example.com"], "ssl": true,
     "backends": [{"host": "10.0.0.20", "port": 8080}]}
  ]
}
```

The full reference (every key, HTTPS, certbot, health check, WebSocket,
HTTP/2, trusted connections) is in the HttpServer README, section
*Load-balancing proxy*, and in the Javadoc of `ProxyConfig` and `ProxyApp`.

## Admin screens

With `admin.port` the proxy opens a second server with monitoring screens
(apps, backends and their load, certificates, recent requests, settings):

- Open `http://127.0.0.1:9090/` and sign in with `admin.username` / `admin.password`.
- **Change the `change-me` password** before using it outside your machine.
- `admin.allow` limits the addresses that may open the screens (empty list = anyone).
- The admin server is plain HTTP: keep it on a private network or behind a tunnel.
- The API: `GET /api/status`, `GET /api/exchanges`, `GET /api/config`.

## Deploying to a server (git)

The `dist` folder is in the repository (jar + `.gitignore`), but
`dist/proxy.json` is not: each server keeps its own, with its passwords and
backends, and `git pull` never changes it.

On your machine, after changing the code:

```
Clean and Build  (NetBeans)
git add -A
git commit -m "..."
git push
```

On the server, the first time:

```
git clone https://github.com/alexozekoski/ProxyServer.git
cd ProxyServer
cp proxy.json dist/proxy.json       (Windows: copy proxy.json dist\proxy.json)
# edit dist/proxy.json: ports, apps, backends, admin password
java -jar dist/ProxyServer.jar
```

To update:

```
git pull
# restart the process (Ctrl+C and java -jar dist/ProxyServer.jar, or the service)
```

Changes only to `dist/proxy.json` need no restart when `"watch_config": true`
(except the ports).

Example systemd service (Linux), in `/etc/systemd/system/proxyserver.service`:

```ini
[Unit]
Description=ProxyServer
After=network.target

[Service]
ExecStart=/usr/bin/java -jar /opt/ProxyServer/dist/ProxyServer.jar
Restart=on-failure
TimeoutStopSec=15

[Install]
WantedBy=multi-user.target
```

```
sudo systemctl daemon-reload
sudo systemctl enable --now proxyserver
journalctl -u proxyserver -f
```

## Docker

The `Dockerfile` uses `dist/ProxyServer.jar` (from the repository or from a
Clean and Build). The settings stay **outside the container**, in a folder of
the host mounted on `/app/config`, so they survive a new image or a new
container. `dist/proxy.json` does not go into the image (`.dockerignore`).

Recommended host folder:

| Host | Folder |
|---|---|
| Linux server | `/etc/proxyserver` |
| Windows | `C:\ProxyServer\config` |

When the folder has no `proxy.json`, the container creates it on start from the
default settings (`docker/proxy.json`, which sends everything to port 3000 of
the host through `host.docker.internal`). Edit it on the host: with
`"watch_config": true` the change applies without a restart (ports need
`docker restart`).

### Build the image

```
cd ProxyServer
docker build -t proxyserver .
```

### Run the container

Linux:

```
sudo mkdir -p /etc/proxyserver
sudo chown 10001:10001 /etc/proxyserver      # the container user, so it can create the default settings
docker run -d --name proxyserver --restart unless-stopped \
  -p 8080:8080 -p 9090:9090 \
  --add-host=host.docker.internal:host-gateway \
  -v /etc/proxyserver:/app/config \
  proxyserver
```

Windows (PowerShell or cmd, Docker Desktop):

```
docker run -d --name proxyserver --restart unless-stopped -p 8080:8080 -p 9090:9090 -v C:\ProxyServer\config:/app/config proxyserver
```

Instead of `chown`, you can put your own `proxy.json` in the folder before the
first start (copy `docker/proxy.json` and edit it); the container only needs to
read it.

### Choosing the settings file

By default the container uses `/app/config/proxy.json`. To use another file,
pass it as the argument of `docker run` (after the image name), or with
`-e PROXY_CONFIG`:

```
docker run -d --name proxy-site-a -p 8080:8080 -v /etc/proxyserver:/app/config proxyserver /app/config/site-a.json
docker run -d --name proxy-site-a -p 8080:8080 -v /etc/proxyserver:/app/config -e PROXY_CONFIG=/app/config/site-a.json proxyserver
```

The path is inside the container (the host folder is seen as `/app/config`). A
file that does not exist yet is created from the default settings, like
`proxy.json`.

| Setting | How | Default |
|---|---|---|
| Settings file | argument after the image name, or `-e PROXY_CONFIG=...` | `/app/config/proxy.json` |
| JVM options | `-e JAVA_OPTS="..."` | `-XX:MaxRAMPercentage=75` |

### Useful commands

```
docker logs -f proxyserver        request log
docker stop -t 15 proxyserver     stops with drain (give it more than drain_timeout)
docker restart proxyserver        needed when the ports change
docker rm -f proxyserver          removes the container (the settings stay on the host)
```

### Notes on the container

- **Folder, not file:** mount the folder. With `"watch_config": true` the proxy
  applies the settings again when the file changes, and editors that replace
  the file are only noticed when the folder is mounted.
- **Backends:** inside the container, `127.0.0.1` is the container itself. Use
  `host.docker.internal` for services on the host (automatic on Docker
  Desktop; on Linux, `--add-host=host.docker.internal:host-gateway`), the
  container name on a Docker network, or the server's IP.
- **Admin screens:** whoever connects through the published port shows up with
  the Docker gateway's address (e.g. `172.17.0.1`), so the default settings
  allow the private ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`).
  Change the password.
- **Ports:** if you change `port` or `admin.port`, adjust `-p` in `docker run`
  and the `HEALTHCHECK` port in the Dockerfile.
- **HTTPS:** use `ssl.key_store` with a keystore in the settings folder
  (e.g. `/app/config/site.p12`) and publish the `https_port`. The certbot mode
  needs `certbot` and `openssl` on the PATH and write access to
  `/etc/letsencrypt`, which the image does not include.
- **Signals:** `java` replaces the start shell (`exec`), so `docker stop`
  (SIGTERM) reaches the proxy and it stops gracefully.
- The image runs as user `proxyserver` (uid 10001, not root) and has a
  `HEALTHCHECK` on port 8080.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| `NoClassDefFoundError: com/google/gson/...` | jar built without `-post-jar`/gson; run Clean and Build again |
| `UnsupportedClassVersionError` | Java older than 24 running the jar made by NetBeans |
| `Settings file not found` | no `proxy.json` next to the jar or in the current folder; copy the template to `dist/proxy.json` or pass the path |
| Docker: `Settings file not found: /app/config/...` | the host folder has no such file and uid 10001 cannot write there; `chown 10001:10001` the folder or put the file in it |
| `The proxy could not start: Address already in use` | another program is using `port` or `admin.port` |
| `502 Bad Gateway` | the backend did not accept the connection (down, wrong host/port) |
| `503 Service Unavailable` | every backend is out (failures/health check) or full until `queue_timeout` |
| `504 Gateway Timeout` | the backend did not answer within `read_timeout` |
| `404` for everything | no app matches the domain/path; add an app without `domains` for the rest |
| Admin screens `403` | your address is not in `admin.allow` |
