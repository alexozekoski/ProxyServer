<p align="center"><img src="logo/star-logo.svg" alt="Star" height="64"></p>

# Star (ProxyServer)

**Star** is a load-balancing reverse proxy with a web panel. The proxy itself
comes from the [HttpServer](../HttpServer) project
(`github.alexozekoski.http.proxyio.ProxyServer`). This project does not
reimplement it: it reads a JSON settings file, starts the proxy of the
dependency, adds the **Star panel** (charts, requests, connections, schedulers,
log files, settings) and stops everything gracefully when the process ends.

The apps, backends, balancers, static sites, HTTPS/certbot, health check,
WebSocket, HTTP/2 and HTTP/3 all come from HttpServer. The panel, the daily log
files, the IP locations and the packaging (single jar, Docker image) live here.

```
java -jar dist/ProxyServer.jar          (uses dist/env.json, the server's config)
```

Panel: `http://painel.<server IP or domain>/`, on the same port as the proxy.

---

## Contents

- [Layout](#layout)
- [Dependencies](#dependencies)
- [Build (Clean and Build)](#build-clean-and-build)
- [Running](#running)
- [Settings (`env.json`)](#settings-envjson)
- [Static sites](#static-sites)
- [The Star panel](#the-star-panel)
- [Log files and the terminal](#log-files-and-the-terminal)
- [IP locations](#ip-locations)
- [Developing the panel](#developing-the-panel)
- [Brand](#brand)
- [Deploying to a server (git)](#deploying-to-a-server-git)
- [Docker](#docker)
- [Troubleshooting](#troubleshooting)

---

## Layout

```
ProxyServer/
├── src/proxyserver/ProxyServer.java   main: reads the JSON, starts proxyio.ProxyServer and the panel
├── src/proxyserver/panel/             panel back end: API, request history, log files, settings
├── panel/                             panel front end (Vue 3 + TypeScript, Vue CLI, Chart.js)
├── logo/                              Star logo (SVG)
├── env.example.json                   settings template (copied to dist/env.json)
├── docker/env.json                    default settings of the Docker image
├── docker/proxyserver.sh              start, restart, stop and update the container
├── Dockerfile                         image of the proxy (uses dist/ProxyServer.jar and dist/public)
├── .dockerignore                      sends only the jar, the panel and docker/ to the image build
├── build.xml                          NetBeans build + -post-jar targets (single jar, panel)
├── nbproject/                         NetBeans project (Ant)
└── dist/                              made by Clean and Build, committed to git
    ├── ProxyServer.jar                single jar with every dependency inside
    ├── public/                        the built panel (HTML, JS, CSS, fonts)
    ├── env.json                       the server's settings (not in git)
    ├── logs/                          terminal and request files, when run from here (not in git)
    └── .gitignore                     ignores dist/env.json and dist/logs
```

## Dependencies

The project references the neighbouring NetBeans projects, which must be in the
same parent folder:

| Dependency | From | Used for |
|---|---|---|
| `HttpServer.jar` | `../HttpServer` (NetBeans project) | the proxy (`proxyio`), the HTTP `Server`, the panel login and API |
| `Scheduler.jar` | `../Scheduler` (NetBeans project) | threads/scheduler used by HttpServer, the log file service, the Schedulers screen |
| `gson-2.15.0.jar` | `../HttpServer/lib` | reading and writing the JSON settings |

```
projects/
├── HttpServer/
├── Scheduler/
└── ProxyServer/
```

gson is listed in `nbproject/project.properties`
(`file.reference.gson-2.15.0.jar=${project.HttpServer}/lib/gson-2.15.0.jar`)
so it goes into the build: HttpServer needs it at runtime.

The panel needs **Node.js** (with npm) on the machine that builds. Run
`npm install` once in the `panel` folder.

## Build (Clean and Build)

In NetBeans, right-click the project → **Clean and Build**.

1. NetBeans first builds the referenced projects (Scheduler and HttpServer),
   then ProxyServer.
2. It makes `dist/ProxyServer.jar` and copies the dependencies to `dist/lib`.
3. The `-post-jar` target of `build.xml` merges everything into **one
   compressed jar** (`jar.compress=true`): the project classes + HttpServer +
   Scheduler + gson inside `dist/ProxyServer.jar`, without the dependencies'
   manifests and signatures. Then it deletes `dist/lib` and `dist/README.TXT`.
4. On every build it writes `dist/.gitignore` (ignores `env.json` and `logs/`), and it
   creates `dist/env.json` from the template `./env.example.json` **only when it
   does not exist yet**. A build never overwrites a settings file you already
   edited.
5. It builds the panel: when `panel/node_modules` exists it runs
   `npm run build` in `panel`, then it copies `panel/dist` to `dist/public`.
   Without `node_modules` it copies the last `panel/dist` that was built. To
   skip npm, build with `-Dpanel.skip=true`.

Result:

```
dist/
├── ProxyServer.jar   (~900 KB, runs on any machine with Java, no lib folder)
├── public/           the panel
├── env.json          settings the proxy runs with on the server (ignored by git)
└── .gitignore
```

> NetBeans **Clean** deletes the whole `dist` folder, including your local
> `dist/env.json`. The build that follows creates `dist/.gitignore`,
> `dist/public` and `dist/env.json` (from the template) again. This does not
> happen on the server, because there is no build there, only `git pull`.

From the command line (with Ant and the NetBeans properties set up):

```
ant clean jar
```

**Java version:** the project uses the `JDK_24` platform
(`javac.source/target=24`), so the jar made by NetBeans needs **Java 24 or
later** to run. The Docker image uses Java 25 (LTS).

## Running

```
java -jar dist/ProxyServer.jar                  (uses dist/env.json)
java -jar dist/ProxyServer.jar path/to/env.json
java -jar dist/ProxyServer.jar --help
```

Without an argument it uses the `env.json` **next to the jar**
(`dist/env.json`), whatever the current folder is. If there is none, it uses
the `env.json` of the current folder. The panel files come from the `public`
folder next to the jar (else `dist/public` or `panel/dist` of the current
folder).

**Without any settings file** (no argument, no `env.json` next to the jar or
in the current folder) only the panel runs, on port 9000, with the login
`admin` / `admin`. It answers only this machine (`127.0.0.1` and `::1`):

```
No settings file: running only the panel.
  Panel: http://localhost:9000/  (only from this machine)
  Login: admin / admin
  Settings > Edit settings creates C:\...\ProxyServer\env.json;
  restart afterwards to run the proxy with it.
```

In **Settings → Edit settings** the editor starts from example settings; fill
in `admin.username` and `admin.password` (the login of the new file; saving
asks for `admin` this time) and save: the file is created
(next to the jar, or in the current folder) and the next start runs the proxy
with it. The project's root `env.json` is in `.gitignore`, so settings made
this way are never committed.

On start it prints the ports, the panel address and the apps:

```
Proxy started with C:\...\ProxyServer\dist\env.json
  HTTP:  port 8080
  Panel: http://painel.<this server's IP or domain>:8080/
         on this machine: http://painel.localhost:8080/
  App app: any host / -> http://127.0.0.1:3000 (least_connections)
Press Ctrl+C to stop.
127.0.0.1 "GET /index.html HTTP/1.1" 200 15 17ms app -> 127.0.0.1:3000
```

- Each request writes one log line (client, method, path and protocol
  between the client and the proxy, status, bytes, time, app and backend).
  Browsers use HTTP/2 only over HTTPS: on plain `http://` they always use
  HTTP/1.1.
- What is printed is also saved to daily files (`logs/console-<day>.log`,
  kept 7 days), see [Log files and the terminal](#log-files-and-the-terminal).
- **Ctrl+C** (or SIGTERM / `docker stop`) stops the proxy gracefully: no new
  connections, and it waits up to `drain_timeout` for the requests in progress.
  The log file is flushed and closed.
- A missing settings file or invalid JSON prints an error and exits with code `1`.
- From the IDE: **Run** (F6) runs the classes in `build/` (not the jar), in
  the project folder: it uses the `env.json` of that folder when there is one
  (the template is `env.example.json`, so there is none at first) and runs
  only the panel on port 9000 otherwise, with the panel of `panel/dist`.

## Settings (`env.json`)

All the settings of the program are in one JSON file, `env.json`: ports, apps,
panel, limits, and the files it writes (`log_files`, `console_files`,
`ip_locations`, with their folder and the days they are kept). The panel shows
them but does not ask for them, except **Settings → Edit settings**, which
edits the file itself. Older versions called the file `proxy.json`: it is
still read while there is no `env.json` (the start prints a line asking to
rename it), and Clean and Build renames `dist/proxy.json` to `dist/env.json`.

The included template, `env.example.json` (all the traffic of port 8080 goes
to `127.0.0.1:3000`, the panel answers on `painel.*`):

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
  "admin": {"host": "painel", "username": "admin", "password": "change-me", "allow": ["127.0.0.1", "::1"]}
}
```

Main keys (times in milliseconds; a missing key keeps the default):

| Key | Default | Description |
|---|---|---|
| `port` | `8080` | HTTP port of the proxy (and of the panel) |
| `https_port` | `443` | HTTPS port, opened only when an app has `ssl` |
| `http3` | `true` | HTTP/3 (QUIC) on the UDP port of the same number as `https_port`, see [HTTP/3](#http3) |
| `apps` | — | list of apps; the first that matches domain + path takes the request |
| `apps[].domains` | any host | exact names or `*.example.com` |
| `apps[].path` | `/` | path prefix (`/api` takes `/api` and `/api/...`) |
| `apps[].backends` | — | `{"host", "port", "weight", "max_connections", "tls", "protocol": "h2"}` |
| `apps[].balancer` | `least_connections` | `round_robin`, `weighted_round_robin`, `ip_hash` |
| `apps[].sticky_cookie` | — | cookie that keeps a client on the same backend |
| `apps[].ssl` | — | `true` (certbot) or `{"key_store": "...", "password": "..."}` |
| `apps[].strip_prefix` / `rewrite_prefix` | `false` / — | rewrites the path sent to the backend (or looked up in the folder) |
| `apps[].folder` | — | serves the files of this folder instead of `backends`, see [Static sites](#static-sites) |
| `apps[].index` / `fallback` | `index.html` / — | file of a folder; file for paths without a file (single-page apps) |
| `apps[].cache` | — | `{"max_age", "html_max_age", "immutable", "memory"}`: cache of the files of a folder |
| `connect_timeout` / `read_timeout` / `idle_timeout` | `5000` / `60000` / `60000` | time limits with the backend |
| `retries` | `1` | retries on another backend (only idempotent methods without a body) |
| `health_check` | off | `{"path": "/health", "interval": 5000, ...}` |
| `watch_config` | `false` | applies changes of the file without a restart (ports need a restart) |
| `drain_timeout` | `10000` | wait for the requests in progress when stopping |
| `server` | defaults of `Server` | limits of each port, see [Connection limits](#connection-limits) |
| `admin.host` | off | first label of the panel address: `painel` → `painel.<IP or domain>` |
| `admin.username` / `admin.password` | — | panel login (both are needed to sign in) |
| `admin.allow` | `[]` | addresses or ranges (`10.0.0.0/8`) that may open the panel; empty = any address |
| `admin.session_timeout` | `43200000` (12 h) | how long a login lasts |
| `admin.port` | off | optional: also serves the panel on a port of its own |
| `log_files` | on | `{"enabled": true, "folder": "logs", "keep_days": 30}`: daily files of the requests (the terminal has no line per request), see [Log files and the terminal](#log-files-and-the-terminal) |
| `console_files` | on | `{"enabled": true, "folder": "logs", "keep_days": 7}`: daily files of the terminal output |
| `ip_locations` | on | `{"enabled": true, "folder": "logs", "max_age_days": 7, "daily_limit": 900}`: where the clients are, see [IP locations](#ip-locations) |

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
  ],
  "admin": {"host": "painel", "username": "admin", "password": "a long password", "allow": ["203.0.113.7"]}
}
```

The full reference (every key, HTTPS, certbot, health check, WebSocket,
HTTP/2, trusted connections) is in the HttpServer README, section
*Load-balancing proxy*, and in the Javadoc of `ProxyConfig` and `ProxyApp`.

### Connection limits

`server` sets how much each port takes at the same time. The HTTP port and
the HTTPS port count separately (with the redirect to HTTPS, almost all the
traffic counts on 443). The values of `env.example.json` and
`docker/env.json`, for a machine that runs only the proxy:

```json
"server": {
  "max_http_clients": 10000,
  "max_queued_http_clients": 10000,
  "max_websocket_clients": 20000,
  "max_connections_per_ip": 256,
  "max_queued_connections_per_ip": 256,
  "http2_max_concurrent_streams": 128
}
```

| Key | Without `server` | Recommended | What it counts |
|---|---|---|---|
| `max_http_clients` | `1000` | `10000` | requests being served: each HTTP/1.1 request and each HTTP/2 stream, from its header to the end of the response (for the proxy, while the backend answers too); a keep-alive connection waiting for its next request takes no place |
| `max_queued_http_clients` | `1000` | `10000` | requests waiting for a place, in arrival order; more get `503` (`0` = no queue) |
| `max_websocket_clients` | `1000` | `20000` | open WebSockets; more handshakes get `503` |
| `max_connections_per_ip` | `64` | `256` | connections of one IP (IPv6: one /64), each HTTP/2 stream in progress counting as one more; more wait (`0` = no limit) |
| `max_queued_connections_per_ip` | `64` | `256` | connections of one IP waiting for a place of that IP; more are closed (`0` = no queue) |
| `http2_max_concurrent_streams` | `100` | `128` | requests in progress on one HTTP/2 connection (nginx uses 128) |

The limits apply on start and on every reload of the settings (watch or
save from the panel), and the Server screen of the panel shows the ones in
use. They are ceilings, not memory reserved in advance: requests and
WebSockets run on virtual threads, so an idle WebSocket costs little memory.

**For comparison, the defaults of other servers:**

- **nginx:** `worker_connections 512` per worker (the Debian and Ubuntu
  packages ship `768`), times `worker_processes auto` (one per core). On 4
  cores that is 2,048 to 3,072 connections in all, and a proxied request uses
  two (client and upstream), so about 1,000 to 1,500 clients. It has no
  per-IP limit unless `limit_conn` is set.
- **Apache httpd (event MPM):** `MaxRequestWorkers` 400 (16 processes × 25
  threads) requests at the same time; the event MPM keeps idle keep-alive
  connections without a thread.
- **HAProxy:** global `maxconn` 2,000 up to version 1.8; since 2.0 it is
  computed from `ulimit -n`, often 1,024.

So the defaults of `Server` (1,000 requests and 1,000 WebSockets per port)
are of the same order as theirs, and the recommended values are for a
dedicated machine.

**Other limits of the machine:**

- **Open files:** each proxied connection uses two (client and backend). In
  the Docker image Java raises the limit to the container's (524,288 on the
  current server); check with `cat /proc/$(pgrep java)/limits`.
- **Ports to one backend:** the connections from the proxy to one backend
  address use the local ports of `net.ipv4.ip_local_port_range` (32768–60999
  by default, about 28,000). Above that, add backends (another address or
  port) or widen the range:
  `sysctl -w net.ipv4.ip_local_port_range="10240 65535"`.
- **Memory:** the image starts Java with `-XX:MaxRAMPercentage=75`.

### HTTP/3

HTTP/3 is on by default (`"http3": true`). It runs over QUIC, on the **UDP**
port with the same number as the HTTPS port (443 by default), next to HTTPS
on TCP:

- It opens with HTTPS: as soon as the first certificate is loaded (certbot or
  `ssl.key_store`), with the same certificates, chosen by the name the browser
  asks for. A certificate renewed or added later is used by HTTP/3 too.
- Browsers find it through the `Alt-Svc` header that the HTTPS responses carry
  while HTTP/3 is running (`h3=":443"`). The first visit goes over HTTP/2 and
  the next requests move to HTTP/3; when UDP does not get through, the browser
  simply stays on HTTP/2.
- **Firewall:** let UDP in on that port, e.g. `ufw allow 443/udp`. With the
  Docker host network nothing has to be published; with `-p`, add
  `-p 443:443/udp`.
- `"http3": false` turns it off. The change applies on a reload (watch or save
  from the panel): the HTTP/3 connections finish and the header goes away.

The apps need nothing: the proxy talks to the backends as before
(`x-forwarded-proto` is `https`) and the access log writes `HTTP/3` as the
protocol. On the panel, **Server** shows whether HTTP/3 runs, on which port and
with how many connections, and **Home** has a chart of the requests per HTTP
version.

## Static sites

An app can serve a folder of files (HTML, CSS, JavaScript, images) instead of
passing the requests to backends. Put `folder` in place of `backends`; the
domains, path, `ssl` and headers work as in any other app.

```json
{"name": "site", "domains": ["example.com", "www.example.com"], "folder": "sites/example"}
```

A relative folder is relative to the settings file: with
`dist/env.json` it is `dist/sites/example`, and in Docker
`/app/config/sites/example`, which is `/etc/proxyserver/sites/example` on the
host. An absolute path works too.

| Key | Default | Description |
|---|---|---|
| `folder` | — | folder of the files |
| `index` | `index.html` | file served for `/` and for any folder (`/docs/`) |
| `fallback` | off | file served (with `200`) when a path has no file and no extension |
| `cache.max_age` | `0` | ms browsers keep a file that is not HTML without asking; `0` = they ask every time |
| `cache.html_max_age` | `0` | the same for `.html` files |
| `cache.immutable` | `false` | browsers do not even check the files that are not HTML while `max_age` lasts |
| `cache.memory` | `0` | ms the files read stay in the proxy's memory; `0` = read from disk on every request |

### A Vue, React or Angular app

Build it (`npm run build`), copy the build folder to the server and point an
app to it:

```json
{
  "name": "shop",
  "domains": ["shop.example.com"],
  "folder": "/var/www/shop",
  "fallback": "index.html",
  "cache": {"max_age": 31536000000, "html_max_age": 0, "immutable": true, "memory": 600000}
}
```

- `fallback` sends `index.html` for the routes of the app (`/products/12`), so
  reloading the page or opening a link does not give `404`. Paths with an
  extension that do not exist (`/js/old.js`) still get `404`.
- The build tools put a hash in the file names (`app.3f9a1c.js`), so those files
  can stay a year in the browser (`max_age` + `immutable`). `index.html` is
  checked on every visit (`html_max_age: 0`), so a new deploy shows up at once.
- `memory` keeps the files in RAM for 10 minutes. The proxy still checks the
  date of each file on every request, so a new deploy is served at once.

### A site under a path of a domain

```json
{"name": "docs", "domains": ["example.com"], "path": "/docs", "strip_prefix": true, "folder": "/var/www/docs"},
{"name": "api",  "domains": ["example.com"], "backends": [{"host": "127.0.0.1", "port": 3000}]}
```

`/docs/guide.html` is `/var/www/docs/guide.html`. Without `strip_prefix` it
would be `/var/www/docs/docs/guide.html`: the file is the path a backend would
receive. `/docs` without the final `/` is redirected to `/docs/`. The app with
the path comes first, so the rest of `example.com` goes to the API.

### How the files are sent

- **Type and compression:** the `Content-Type` comes from the extension. HTML,
  CSS, JavaScript, JSON and SVG are compressed (gzip) when the browser accepts
  it, and videos and other media answer `Range` (seeking, resumed downloads).
- **Revalidation:** every file has `ETag` and `Last-Modified`. A browser that
  already has the file asks with `If-None-Match` / `If-Modified-Since`, and gets
  `304` without the body while the file did not change.
- **Cache headers:** `Cache-Control: public, max-age=...` and `Expires` with
  `max_age`, `no-cache` without it. `set_response_headers` comes last, so it can
  replace `Cache-Control` or add `X-Frame-Options`,
  `Content-Security-Policy`...
- **Memory:** files up to 1 MB each, at most 64 MB for the whole proxy, the
  least used leave first.
- **Never served:** paths outside the folder (`..`, links that point outside)
  and hidden files and folders (`.git`, `.env`), except `.well-known`. They get
  `404`, never the fallback, so deploying with `git pull` into the folder does
  not expose `.git`.
- **Methods:** `GET` and `HEAD`; `OPTIONS` gets the allowed methods; anything
  else `405`.
- **Checked on start and on every reload:** the folder must exist, and an app
  cannot have both `folder` and `backends`.

In the panel, **Routes** shows the folder and the cache of these apps, and the
requests, charts and log files count them like any other app (without a
backend). A missing file shows as `404` with `no such file`.

## The Star panel

### Opening it

The panel shares the proxy's port. Every request whose host starts with
`admin.host` followed by a dot (`painel.example.com`, `painel.localhost`) goes
to the panel. Every other host goes to the apps as usual. Nothing else
listens, so no extra port has to be opened.

| Where | Address |
|---|---|
| On the machine running the proxy | `http://painel.localhost:8080/` (`*.localhost` always points to the machine itself) |
| Server with a domain | `http://painel.example.com/`. Create a DNS record for `painel.example.com` (or `*.example.com`) pointing to the server |
| Server with only an IP | `http://painel.203.0.113.10.nip.io/`. A name such as `painel.203.0.113.10` does not resolve by itself, so use a wildcard DNS service (`nip.io`, `sslip.io`) or a line in your hosts file: `203.0.113.10 painel.myserver` |
| The IP of the server itself | `"host": "203.0.113.10"`: `http://203.0.113.10/` opens the panel (a value with a dot is a whole address, not a prefix). The apps then answer by their domains only |

Do not give an app a domain that starts with the panel prefix: the panel
answers first.

### Signing in

- The user, password and allowed addresses are in the `admin` block of the
  settings file. The panel never shows the user or the password.
- `admin.allow` is checked before the login: an address that is not on the
  list gets `403`, even with the right password. An empty list allows any
  address.
- After 5 wrong logins an address waits 5 minutes.
- The login is a cookie (`HttpOnly`, `SameSite=Strict`) whose session lives
  only in the proxy's memory: nothing is stored in the browser beyond the
  cookie, and **restarting the proxy signs everyone out**.
- **Change the `change-me` password** before using it outside your machine.
- The panel uses the proxy's port. On plain HTTP the password crosses the
  network unencrypted, so keep `admin.allow` short, or reach the panel through a
  VPN or a tunnel.

### Screens

| Screen | What it shows |
|---|---|
| Home | requests per minute by status class, requests by HTTP version (HTTP/1.1, HTTP/2, HTTP/3), response time (average and 95th percentile) and the busiest apps, for the last hour, 6 hours or 24 hours; updated live, see [Live data](#live-data) |
| Routes | each app: its domains, path, backends and balancer, or its folder and cache |
| Requests | the last 10,000 requests, with pagination and filters (text, status class, app, method, protocol: HTTP/1.1, HTTP/2, HTTP/3, WebSocket, HTTPS or plain HTTP) and the details of each one; the country of each client IP, and a click on the IP opens it on a map (see [IP locations](#ip-locations)) |
| Connections | open connections split into HTTP, HTTP/2, HTTP/3 and WebSocket, plus the last 500 closed ones, with filters; the IPs open the map too |
| Server | the HTTP and HTTPS ports: open connections (HTTP, WebSocket, HTTP/2, HTTP/3, idle, waiting), totals since the start, limits, timeouts, TLS, HTTP/3 and its UDP port |
| Java | the machine and the JVM: CPU, memory, swap, disks, heap, garbage collection, uptime, Java version and process |
| Threads | every thread of the JVM, most CPU first, filtered by state, with its stack and the lock it waits on; a **Native** tag marks the threads the JVM creates by itself (Reference Handler, Signal Dispatcher, Common-Cleaner, the I/O pollers such as MasterPoller, the ForkJoinPool workers that carry the virtual threads), **Star** the ones of this program |
| Schedulers | tasks per second, busy threads and waiting tasks now; a card per scheduler with its threads (busy ones filled), what it is doing, its activity of the last 2 minutes and its totals; the last 50 finished ones, with a single filter: running or finished; in the details, the threads, the queue and the last 30 tasks done as bars of their time (recorded from the first time the scheduler is opened) |
| Certificates | the certificates of the HTTPS apps |
| Terminal | what the program prints (the start, the stop, the errors), live: it follows the end of the file of today until you scroll up, and **Follow new lines** goes back to it; where the files are, how long they are kept and when the cleanup last ran (read only: set in `env.json`); the files of the other days to read with search and pagination or download |
| Log files | the same for the request log files (every request, one file per day); the client IP of a line opens the map |
| Settings | how the proxy is laid out: ports (HTTP, HTTPS, HTTP/3, panel), apps and where each one sends the traffic, limits, access, health check, log files, IP locations; plus the editor of the settings file |

The request history, the charts, the connections and the schedulers are kept in
memory (up to 24 hours of charts) and start empty after a restart. The log files
are what stays on disk.

### Live data

While someone is signed in, the page keeps **one WebSocket** open
(`/api/panel/live`) instead of asking every few seconds:

- the proxy sends the status (top bar, side bar, Home) every 2 seconds;
- while Home is open it also sends the metrics of its range: every minute of
  the range when the range or the minute changes, and only the totals and the
  last two minutes when new requests arrive in between;
- a ping every 25 seconds, from each side, keeps the connection open through
  proxies and routers;
- while the tab is hidden only the pings go on; back on screen, the numbers
  come at once;
- the login is checked on every round: when it ends (timeout, sign out,
  restart) the page goes back to the sign-in screen.

The top bar says **Live** while the WebSocket is open. When it drops, the page
tries again after 1, 2, 4... up to 30 seconds and meanwhile asks with plain
requests every 5 seconds (**Every 5 s**). The other screens (Requests,
Connections, Server...) still ask by themselves, with their **Live** box.

### Editing the settings

**Settings → Edit settings** opens the settings file as JSON. To save, the
panel asks for the admin password again. The save goes through only when:

- the password is the one of `admin.password`;
- the address is allowed by `admin.allow`;
- the new settings are valid (the same checks as on start).

After 5 wrong passwords the address waits 5 minutes. The user and password
never reach the browser: they are taken out when the file is shown and put back
from the file when it is saved, so you cannot change them from the panel (edit
the file for that). Other passwords and secrets show as `********`, and saving
`********` keeps the value of the file. The file is replaced in one step (no
half-written file), and the proxy applies it at once. Ports still need a
restart.

### API

Everything the panel shows comes from a JSON API on the panel address. It
needs the login cookie, and the address must be in `admin.allow`.

| Method and path | Returns |
|---|---|
| `POST /api/login`, `POST /api/logout`, `GET /api/session` | login (from HttpServer's `ProxyAdmin`) |
| `GET /api/status`, `GET /api/exchanges`, `GET /api/config` | proxy status, recent exchanges, settings without passwords |
| `GET /api/panel/metrics?minutes=60` | per-minute buckets: count per status class and per HTTP version (`http1`, `http2`, `http3`), avg/p95/max time, bytes, apps |
| `GET /api/panel/live?minutes=60` (WebSocket) | the live data of the page, see [Live data](#live-data); the page sends `{"type":"range","minutes":N}` (`0`: status only), `{"type":"visible","visible":false}` and `{"type":"ping"}` |
| `GET /api/panel/requests?page&size&q&status&app&method&protocol` | the request history, paginated; `place` (country, city) of each client IP already in the cache |
| `GET /api/panel/connections` | open (`http`, `http2`, `http3`, `websocket`) and recently closed connections, with `place` |
| `GET /api/panel/ip-location?ip=` | where an IP is (`found`, `pending`, `private`, `invalid`, `off`); asks for it in the background when it is not in the cache |
| `GET /api/panel/ip-locations` | the IP locations service: settings, entries, lookups today, queue, last error |
| `GET /api/panel/schedulers`, `GET /api/panel/schedulers/{id}` | running and finished schedulers, one scheduler with its log |
| `GET /api/panel/server` | the servers of the proxy, the machine, the JVM and the count of threads |
| `GET /api/panel/threads?page&size&q&state&sort`, `GET /api/panel/threads/{id}` | the threads of the JVM (each with `origin`: `jvm` for a native thread, `app` for Star's, and its `group`), one thread with its stack |
| `GET /api/panel/config`, `POST /api/panel/config` | the settings file; save with `{"password", "config"}` |
| `GET /api/panel/log-files`, `GET /api/panel/log-files/{name}?page&size&q`, `GET /api/panel/log-files/{name}/download` | the request log files (with the state of the cleanup), their lines, a download |
| `GET /api/panel/console-files`, `.../{name}?page&size&q`, `.../{name}/download` | the same for the terminal files |

## Log files and the terminal

The program keeps two kinds of daily files, in the same folder by default
(`logs`, next to the settings file):

| Files | Settings | On by default | Kept |
|---|---|---|---|
| `access-2026-12-08.log`: one line per request | `log_files` | yes | 30 days |
| `console-2026-12-08.log`: everything printed on the terminal (start, stop, errors) | `console_files` | yes | 7 days |

```json
"log_files": {"enabled": true, "folder": "logs", "keep_days": 30},
"console_files": {"enabled": true, "folder": "logs", "keep_days": 7}
```

| Key | Description |
|---|---|
| `enabled` | writes the files |
| `folder` | folder of the files; a relative path is relative to the settings file |
| `keep_days` | files older than this are deleted; `0` keeps them all |

**Request log** (`log_files`, on by default): each request becomes a task of
the `Proxy log files` service, which writes it to the open file of the day.
The requests go only there (and to the Requests screen): nothing is printed
on the terminal per request.

```
2026-12-08T17:14:02.123-03:00 189.6.234.15 "GET /v1/item1.json HTTP/2" 200 9 1ms api -> 127.0.0.1:13003
```

**Terminal output** (`console_files`): the terminal (and `docker logs`) shows
only what the program says by itself: the start and its summary, the stop,
the certificates, the cleanup, and the errors, such as an exception that
nothing handled. What goes to `System.out` and `System.err` still goes to the
terminal, and each line is also saved with its time; lines of the error stream
are marked `[err]`:

```
2026-12-08T19:10:28.820 Proxy started with /etc/proxyserver/env.json
2026-12-08T19:10:48.545 [err] Invalid settings in ...
```

A background service (`Terminal files`) writes the lines every second to the
file of the day, kept open, and opens the next file at midnight.

**Cleanup**: the `Log cleanup` service deletes the files older than
`keep_days` of each kind (with 7, today and the 6 days before stay). It runs
on start, then checks every minute and cleans when the day changes or when the
folder or the days change in the settings, whether the writing is on or off.
Each deletion is printed (and so saved in the terminal file). The three
services show up on the **Schedulers** screen.

The settings are read again when the file changes, so changing them on the
**Terminal** or **Log files** screen (which ask for the password, like the
Settings screen) needs no restart.

## IP locations

The proxy finds where its clients are (country, region, city, coordinates,
provider) with [ipwho.is](https://ipwho.is/) and keeps the answers in a cache
file, so each IP is looked up **at most once every 7 days**:

```json
"ip_locations": {"enabled": true, "folder": "logs", "max_age_days": 7, "daily_limit": 900}
```

| Key | Default | Description |
|---|---|---|
| `enabled` | `true` | looks up the IPs; `false` stops sending them to ipwho.is (the cache stays) |
| `folder` | `logs` | folder of `ip-locations.jsonl`; a relative path is relative to the settings file |
| `max_age_days` | `7` | an entry older than this is looked up again |
| `daily_limit` | `900` | lookups a day at most (`0` = no limit); the free ipwho.is takes 1,000 a day from one server |

How it works:

- Each request offers its client IP to the `IP locations` service (a
  scheduler with a single thread, on the **Schedulers** screen). A public IP
  that is not in the cache, or whose entry is older than `max_age_days`, waits
  in a queue; the service looks up one IP per second, so the requests never
  wait for it.
- Private, loopback and reserved addresses (`10.x`, `192.168.x`, `127.x`,
  `fc00::/7`...) are never sent.
- `ip-locations.jsonl` has one JSON object per line: the IP, `time` (when it
  was looked up, in milliseconds), `date`, and the location (`country`,
  `country_code`, `region`, `city`, `postal`, `latitude`, `longitude`, `isp`,
  `org`, `asn`, `domain`, `timezone`, `utc`...). The last line of an IP wins;
  the file is rewritten without the old lines when they pile up. It is read
  when the proxy starts.
- When ipwho.is refuses (limit reached) or does not answer, the IP goes back
  to the queue and the lookups wait 10 minutes. The error shows on
  **Settings → IP locations**.
- The request log files are not changed: the panel adds the place of each IP
  when it shows them (`place` in the API), from the cache.

**The flags:** next to each client IP whose country is known, the panel shows
its flag (`panel/public/flags`, the SVGs of
[country-flag-icons](https://github.com/catamphetamine/country-flag-icons),
MIT, served by the panel at `/flags/xx.svg`); a country without a flag shows
its code.

**The map:** a click on a client IP (Requests, its details, Connections, the
request log files) opens a window with the IP on an OpenStreetMap map
(Leaflet), plus country, region, city, provider, network, time zone and when
it was looked up. An IP not looked up yet is asked for at once and the window
fills in when the answer comes. The map tiles come from
`tile.openstreetmap.org`, loaded by the browser, which the page allows in its
`Content-Security-Policy`.

**Privacy:** the public IPs of the clients are sent to a third party
(ipwho.is). Turn it off with `"enabled": false` if that is not acceptable
for your users. An IP location is approximate: the country is reliable, the
city is often where the provider is.

## Developing the panel

The panel is a Vue CLI project in `panel` (Vue 3, TypeScript, vue-router,
Chart.js, Leaflet for the IP map; the Roboto font is bundled, nothing loads
from a CDN; only the map tiles come from OpenStreetMap).

```
cd panel
npm install          (once)
npm run serve        http://localhost:5173/, reloads on every change
npm run build        panel/dist (Clean and Build does this and copies it to dist/public)
npm run lint
```

`npm run serve` needs the proxy running (NetBeans **Run**, or
`java -jar dist/ProxyServer.jar`). It sends `/api` to the proxy with the panel
host:

| Variable | Default | What it is |
|---|---|---|
| `PROXY_URL` | `http://127.0.0.1:8080` | where the proxy listens |
| `PANEL_HOST` | `painel.localhost` | the `Host` header sent to it (must start with `admin.host`) |

The dev server forwards the WebSocket of the live data too (`ws: true` in
`vue.config.js`).

```
set PROXY_URL=http://127.0.0.1:9000&& npm run serve      (Windows cmd: the program running only the panel)
$env:PROXY_URL="http://127.0.0.1:9000"; npm run serve    (PowerShell)
PROXY_URL=http://127.0.0.1:9000 npm run serve             (Linux, macOS)
```

Code layout:

```
panel/src/
├── api.ts, session.ts, format.ts    API calls, login state (memory only), number and date formats
├── live.ts                          the WebSocket of the live data (status and metrics)
├── ipMap.ts                         the IP shown by the map window
├── router/                          screens and the sign-in guard
├── components/layout/               side bar, top bar, Star mark
├── components/ui/                   cards, pagination, status pills, drawer, password dialog...
├── components/charts/               Chart.js setup and the charts of Home
├── components/ip/                   the clickable IP and the map window (Leaflet, loaded on first use)
├── views/                           one file per screen
└── styles/tokens.css                colors, fonts and spacing of the whole panel
```

## Brand

The app is called **Star**. Its mark is a constellation: one bright star linked
to three others.

| File | Use |
|---|---|
| `logo/star-icon.svg` | the icon (navy square), for app icons and avatars |
| `logo/star-logo.svg` | icon + word, on light backgrounds |
| `logo/star-logo-on-dark.svg` | icon + word, on dark backgrounds |
| `panel/public/favicon.svg` | browser tab icon |

The word is drawn as outlines, so the files need no font. Colors: navy
`#0F1E4A`, light blue `#7DD3FC`, white. The word of the logo was drawn from
Barlow Semi Condensed; the panel uses Roboto.

## Deploying to a server (git)

The `dist` folder is in the repository (jar, panel and `.gitignore`), but
`dist/env.json` is not: each server keeps its own, with its passwords and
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
cp env.example.json dist/env.json         (Windows: copy env.example.json dist\env.json)
# edit dist/env.json: ports, apps, backends, admin password and allow
java -jar dist/ProxyServer.jar
```

To update:

```
git pull
# restart the process (Ctrl+C and java -jar dist/ProxyServer.jar, or the service)
```

Changes only to `dist/env.json` need no restart when `"watch_config": true`
(except the ports).

Example systemd service (Linux), in `/etc/systemd/system/proxyserver.service`:

```ini
[Unit]
Description=Star (ProxyServer)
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

The `Dockerfile` uses `dist/ProxyServer.jar` and `dist/public` (from the
repository or from a Clean and Build). The settings stay **outside the
container**, in a folder of the host mounted on `/app/config`, so they survive a
new image or a new container. `dist/env.json` does not go into the image
(`.dockerignore`).

The container runs on the **host network** (`--network host`), without `-p`:

- the proxy opens only the ports of its settings (`port`, and `https_port` when
  an app has `ssl`); every other port of the host stays free for other
  containers;
- it sees the real address of each client (logs, `admin.allow`, `ip_hash`);
- `127.0.0.1` in the settings is the host, so services of the host are reached
  as `127.0.0.1:port`.

Recommended host folder: `/etc/proxyserver`.

When the folder has no `env.json`, the container creates it on start from the
default settings (`docker/env.json`: port 80, everything to `127.0.0.1:3000`
of the host, panel on `painel.*`). Edit it on the host: with
`"watch_config": true` the change applies without a restart (ports need
`docker restart`).

### Build the image

```
cd ProxyServer
docker build -t proxyserver .
```

### Run the container

```
sudo mkdir -p /etc/proxyserver
sudo chown 10001:10001 /etc/proxyserver      # the container user, so it can create the settings and the log files
docker run -d --name proxyserver --restart unless-stopped --network host \
  -v /etc/proxyserver:/app/config \
  proxyserver
```

Instead of `chown`, you can put your own `env.json` in the folder before the
first start (copy `docker/env.json` and edit it). The container then only
needs to read it, but log files need a folder it can write to.

`--restart unless-stopped` brings the container back by itself when the server
reboots (Docker starts on boot: `systemctl is-enabled docker` shows `enabled`)
and when java ends, unless it was stopped with `docker stop`.

### Start, restart and update (script)

`docker/proxyserver.sh` does the commands above, from the folder of the
repository:

```
sh docker/proxyserver.sh start     creates the container (and the image, the first time) or starts it again
sh docker/proxyserver.sh restart   restarts the proxy (new ports in the settings, or a stuck process)
sh docker/proxyserver.sh stop      stops it; it stays stopped, even after a reboot, until start
sh docker/proxyserver.sh update    git pull, new image, new container
sh docker/proxyserver.sh status    state, health, restart policy, since when it runs
sh docker/proxyserver.sh logs      follows what the proxy prints (Ctrl+C to leave)
```

`start`, `restart` and `update` wait for the proxy to listen and print its
summary (ports, panel, apps), or the end of the log when it fails to start.
`update` builds the new image while the old container still runs, so the proxy
is down only while the container is swapped, and deletes the previous image.
The settings and the certificates stay in the host folder.

The defaults (`NAME=proxyserver`, `IMAGE=proxyserver`,
`CONFIG_DIR=/etc/proxyserver`, `STOP_TIMEOUT=15` seconds to finish the requests
in progress) change with environment variables, e.g.
`CONFIG_DIR=/srv/proxy sh docker/proxyserver.sh start`.

### Choosing the settings file

By default the container uses `/app/config/env.json`. To use another file,
pass it as the argument of `docker run` (after the image name), or with
`-e PROXY_CONFIG`:

```
docker run -d --name proxy-site-a --network host -v /etc/proxyserver:/app/config proxyserver /app/config/site-a.json
docker run -d --name proxy-site-a --network host -v /etc/proxyserver:/app/config -e PROXY_CONFIG=/app/config/site-a.json proxyserver
```

The path is inside the container (the host folder is seen as `/app/config`). A
file that does not exist yet is created from the default settings, like
`env.json`.

| Setting | How | Default |
|---|---|---|
| Settings file | argument after the image name, or `-e PROXY_CONFIG=...` | `/app/config/env.json` |
| JVM options | `-e JAVA_OPTS="..."` | `-XX:MaxRAMPercentage=75` |
| Port of the health check | `-e HEALTH_PORT=...` (the `port` of the settings) | `80` |

### Useful commands

```
docker logs -f proxyserver        what the proxy prints: start, stop, errors (the requests are in the log files)
docker stop -t 15 proxyserver     stops with drain (give it more than drain_timeout)
docker restart proxyserver        needed when the ports change
docker rm -f proxyserver          removes the container (settings and log files stay on the host)
```

### Notes on the container

- **Folder, not file:** mount the folder. With `"watch_config": true` the proxy
  applies the settings again when the file changes, and editors that replace
  the file are only noticed when the folder is mounted. Saving from the panel
  also needs the folder.
- **Log files:** `"folder": "logs"` is relative to the settings file, so the
  terminal files and the request log files end up on the host in
  `/etc/proxyserver/logs`.
- **Static sites:** a relative `folder` is inside the mounted folder
  (`"folder": "sites/shop"` is `/etc/proxyserver/sites/shop` on the host). For
  sites kept somewhere else, mount them read-only with the same path inside the
  container, e.g. `-v /var/www:/var/www:ro`, and use `"folder": "/var/www/shop"`.
  The files only need to be readable by uid 10001.
- **Port 80 without root:** the image runs as user `proxyserver` (uid 10001)
  and gives `java` only the capability to open ports below 1024
  (`cap_net_bind_service`). If the host blocks file capabilities (for example
  `"no-new-privileges": true` in the Docker daemon settings), the proxy stops
  with `Permission denied` on port 80: set a `port` above 1023 (and
  `HEALTH_PORT`), or run with `--user root`.
- **Panel:** with the host network, `admin.allow` sees the real addresses. The
  default settings allow loopback and the private ranges (`10.0.0.0/8`,
  `172.16.0.0/12`, `192.168.0.0/16`); add your own address to open it from
  outside. Change the password.
- **Backends in other containers:** publish their ports on the host (or on
  `127.0.0.1` of the host) and point the settings to `127.0.0.1:port`, or use
  their IP on the Docker network.
- **Docker Desktop (Windows, macOS):** host networking has to be turned on in
  Docker Desktop's settings. Without it, use `-p 80:80` and reach the services
  of the host through `host.docker.internal`.
- **HTTPS with certbot:** `certbot` and `openssl` are in the image, so an app
  with `"ssl": true` (and `certbot.email`) gets its certificate from Let's
  Encrypt by the proxy itself, and the proxy renews it. `/etc/letsencrypt` in
  the container points to `/app/config/letsencrypt`, so the certificates stay
  in the host folder (`/etc/proxyserver/letsencrypt`) and survive a new
  container. The domain must already resolve to the server (an `A` record) and
  port 80 must reach the proxy, because Let's Encrypt checks the domain over
  HTTP; a failure is tried again an hour later (or restart the container). The
  HTTPS port opens with the first app with `ssl`: with the host network
  nothing else is needed; with `-p`, publish `-p 443:443` too.
- **HTTPS with your own certificate:** use `ssl.key_store` with a keystore in
  the settings folder (e.g. `/app/config/site.p12`).
- **HTTP/3:** it uses UDP on the HTTPS port number. With the host network
  nothing else is needed in Docker; open UDP 443 on the firewall of the host
  (`ufw allow 443/udp`). With `-p`, publish `-p 443:443/udp` too.
- **IP locations:** the cache `ip-locations.jsonl` is in the logs folder of
  the host (`/etc/proxyserver/logs`) and survives a new container. The
  container must reach `https://ipwho.is`.
- **Signals:** `java` replaces the start shell (`exec`), so `docker stop`
  (SIGTERM) reaches the proxy and it stops gracefully.
- The `HEALTHCHECK` checks that `HEALTH_PORT` accepts connections.

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| `NoClassDefFoundError: com/google/gson/...` | jar built without `-post-jar`/gson; run Clean and Build again |
| `UnsupportedClassVersionError` | Java older than 24 running the jar made by NetBeans |
| `Settings file not found` | the file passed as argument does not exist |
| `No settings file: running only the panel` | no `env.json` next to the jar or in the current folder; create it in the panel (Settings) or copy `env.example.json` to `dist/env.json` |
| `The panel could not start on port 9000` | another program uses port 9000 |
| Start message says `(not built yet: ...)` | no `public` folder with the panel; run `npm install` in `panel`, then Clean and Build |
| `painel.<IP>` does not open | a name with an IP inside does not resolve; use `painel.<IP>.nip.io`, a DNS record or the hosts file |
| Panel `403` | your address is not in `admin.allow` |
| Panel back on the sign-in screen | the proxy restarted or the login expired (`admin.session_timeout`) |
| Saving the settings fails | wrong password, invalid settings (the message says what is wrong), or `429` after 5 wrong passwords (wait 5 minutes) |
| Docker: `Settings file not found: /app/config/...` | the host folder has no such file and uid 10001 cannot write there; `chown 10001:10001` the folder or put the file in it |
| Docker: `Permission denied` on port 80 | file capabilities blocked on the host; see *Port 80 without root* |
| No log files | `"log_files": {"enabled": false}` in the settings, or the folder is not writable (Docker: uid 10001; the error shows on the Log files screen) |
| No terminal files | `console_files.enabled` is `false`, or the folder is not writable; the error shows on the Terminal screen |
| `The folder of the app ... does not exist` | wrong `folder`, or (Docker) the folder is not mounted in the container |
| Site: `404` when reloading a page of a Vue/React app | add `"fallback": "index.html"` |
| Site: the browser shows the old version after a deploy | the HTML is cached: keep `html_max_age` at `0`, and give long `max_age` only to files whose names change with each build |
| `The proxy could not start: Address already in use` | another program (or container on the host network) is using `port` |
| `502 Bad Gateway` | the backend did not accept the connection (down, wrong host/port) |
| `503 Service Unavailable` | every backend is out (failures/health check) or full until `queue_timeout` |
| `504 Gateway Timeout` | the backend did not answer within `read_timeout` |
| `404` for everything | no app matches the domain/path; add an app without `domains` for the rest |
| The browser never uses HTTP/3 | UDP blocked on the way (open UDP 443 on the firewall), or `"http3": false`; the browser moves to HTTP/3 only from the second request, and Server shows whether it runs |
| Top bar says **Every 5 s** instead of **Live** | the WebSocket of the panel does not get through (a proxy in front of Star without WebSocket support, or the dev server without `ws: true`); the panel works with plain requests |
| An IP stays on "Looking it up" | the daily limit was reached or ipwho.is did not answer (Settings → IP locations shows the error); private addresses have no location |
| The IP map has no tiles | the browser cannot reach `tile.openstreetmap.org` |
