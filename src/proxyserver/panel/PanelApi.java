package proxyserver.panel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import github.alexozekoski.http.proxyio.ProxyAdmin;
import github.alexozekoski.http.proxyio.ProxyServer;
import github.alexozekoski.http.route.RouteGroup;
import github.alexozekoski.http.server.Client;
import github.alexozekoski.http.server.ClientExecutor;
import github.alexozekoski.http.server.ConnectionRecord;
import github.alexozekoski.http.server.HttpVersion;
import github.alexozekoski.http.server.Request;
import github.alexozekoski.http.server.Response;
import github.alexozekoski.http.server.Server;
import github.alexozekoski.http.server.WebSocketClient;
import github.alexozk.scheduler.Scheduler;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The panel on an admin server of the proxy ({@code admin.port}, or the
 * routes {@link PanelFront} serves on {@code admin.host}): its pages
 * (the build of {@code panel/}, from the {@code public} folder next to the
 * jar) and its API under {@code /api/panel/}. Same origin as the login of
 * {@link ProxyAdmin}, so its cookie works here; every API call needs the
 * login and an address of {@code admin.allow}. Saving the settings also asks
 * for the admin password again.
 *
 * @author alexo
 */
public final class PanelApi {

    /**
     * Security policy of the pages: everything from here, no frames; the
     * images of the map of an IP come from the tiles of OpenStreetMap.
     */
    static final String PAGE_POLICY = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; "
            + "img-src 'self' data: https://tile.openstreetmap.org; font-src 'self' data:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

    /**
     * Completed tasks a scheduler keeps once it is opened on the Schedulers
     * screen.
     */
    private static final int TASK_LOG = 30;

    private static final int MAX_SAVE_FAILURES = 5;

    private static final long SAVE_FAILURE_WINDOW = 5 * 60 * 1000;

    private final ProxyServer proxy;

    private final ProxyAdmin admin;

    private final PanelHistory history;

    private final LogFileService logFiles;

    private final ConsoleFileService console;

    private final LogCleanupService cleanup;

    private final IpLocationService ipLocations;

    private final PanelLive live;

    private final PanelConfig config;

    private final Path publicFolder;

    private final Map<String, long[]> saveFailures = new ConcurrentHashMap<>();

    private PanelApi(ProxyServer proxy, ProxyAdmin admin, PanelHistory history, LogFileService logFiles, ConsoleFileService console,
            LogCleanupService cleanup, IpLocationService ipLocations, PanelLive live, PanelConfig config, Path publicFolder) {
        this.proxy = proxy;
        this.admin = admin;
        this.history = history;
        this.logFiles = logFiles;
        this.console = console;
        this.cleanup = cleanup;
        this.ipLocations = ipLocations;
        this.live = live;
        this.config = config;
        this.publicFolder = publicFolder == null ? null : publicFolder.toAbsolutePath().normalize();
    }

    /**
     * Adds the panel to the routes of an admin server: the one of
     * {@code admin.port}, or one that is not listening and only lends its
     * routes (login and API) to {@link PanelFront} on the ports of the proxy.
     *
     * @param proxy the proxy, started
     * @param admin the admin server whose routes get the panel
     * @param history the requests and metrics
     * @param logFiles the request log files
     * @param console the files of the terminal output
     * @param cleanup the service that deletes the old files
     * @param ipLocations where the client IPs are
     * @param live the live numbers of the open pages (WebSocket)
     * @param config the settings file
     * @param publicFolder the build of the panel ({@code index.html},
     * {@code js/}, {@code css/}...), or {@code null}
     * @return the panel
     */
    public static PanelApi attach(ProxyServer proxy, ProxyAdmin admin, PanelHistory history, LogFileService logFiles,
            ConsoleFileService console, LogCleanupService cleanup, IpLocationService ipLocations, PanelLive live, PanelConfig config,
            Path publicFolder) {
        PanelApi panel = new PanelApi(proxy, admin, history, logFiles, console, cleanup, ipLocations, live, config, publicFolder);
        RouteGroup routes = admin.getServer().getRouteGroup();
        // pages
        routes.addCallback("/", "GET", (client, request, response) -> panel.page(request, response, "index.html"));
        routes.addCallback("/index.html", "GET", (client, request, response) -> panel.page(request, response, "index.html"));
        routes.addCallback("/favicon.ico", "GET", (client, request, response) -> panel.page(request, response, "favicon.ico"));
        routes.addCallback("/favicon.svg", "GET", (client, request, response) -> panel.page(request, response, "favicon.svg"));
        for (String folder : new String[]{"js", "css", "fonts", "img", "media", "flags"}) { // flags: the country flags by the IPs
            routes.addCallback("/" + folder + "/*", "GET", (client, request, response) -> panel.page(request, response,
                    request.getPath().substring(1)));
        }
        // API
        routes.addCallback("/api/panel/metrics", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                response.sendJson(200, history.metrics(panel.intParameter(request, "minutes", 60)));
            }
        });
        routes.addCallback("/api/panel/requests", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                Map<String, String> q = request.getParameters();
                JsonObject page = history.requests(panel.intParameter(request, "page", 1), panel.intParameter(request, "size", 25),
                        q.get("q"), q.get("status"), q.get("app"), q.get("method"), q.get("protocol"));
                panel.addPlaces(page.getAsJsonArray("items"), "client_ip");
                response.sendJson(200, page);
            }
        });
        routes.addCallback("/api/panel/live", "GET", (client, request, response) -> {
            if (!(client instanceof WebSocketClient ws)) {
                response.sendJson(400, error("Open it as a WebSocket."));
            } else if (panel.guard(request, response)) {
                live.serve(ws, request, admin);
            }
        });
        routes.addCallback("/api/panel/ip-location", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                String ip = request.getParameters().get("ip");
                if (ip == null || ip.isBlank()) {
                    response.sendJson(400, error("Give the IP: ?ip=..."));
                } else {
                    response.sendJson(200, ipLocations.location(ip.trim()));
                }
            }
        });
        routes.addCallback("/api/panel/ip-locations", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                response.sendJson(200, ipLocations.state());
            }
        });
        routes.addCallback("/api/panel/connections", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                response.sendJson(200, panel.connections());
            }
        });
        routes.addCallback("/api/panel/schedulers", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                response.sendJson(200, panel.schedulers());
            }
        });
        routes.addCallback("/api/panel/schedulers/{id}", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                panel.scheduler(client, response);
            }
        });
        routes.addCallback("/api/panel/server", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                response.sendJson(200, PanelServer.overview(proxy));
            }
        });
        routes.addCallback("/api/panel/threads", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                Map<String, String> q = request.getParameters();
                response.sendJson(200, PanelServer.threads(panel.intParameter(request, "page", 1), panel.intParameter(request, "size", 50),
                        q.get("q"), q.get("state"), q.get("sort")));
            }
        });
        routes.addCallback("/api/panel/threads/{id}", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                JsonObject thread = null;
                try {
                    thread = PanelServer.thread(Long.parseLong(client.getPathParameters().get("id")));
                } catch (NumberFormatException ex) {
                    // not a number: no such thread
                }
                if (thread == null) {
                    response.sendJson(404, error("This thread has ended."));
                } else {
                    response.sendJson(200, thread);
                }
            }
        });
        routes.addCallback("/api/panel/config", "GET", (client, request, response) -> {
            if (panel.guard(request, response)) {
                JsonObject json = new JsonObject();
                json.addProperty("file", config.getFile().toString());
                json.addProperty("exists", config.exists());
                json.add("config", config.read());
                response.sendJson(200, json);
            }
        });
        routes.addCallback("/api/panel/config", "POST", (client, request, response) -> {
            if (panel.guard(request, response)) {
                panel.saveConfig(request, response);
            }
        });
        panel.dailyRoutes(routes, "/api/panel/log-files", logFiles);
        panel.dailyRoutes(routes, "/api/panel/console-files", console);
        return panel;
    }

    // ========================================================== daily files

    /**
     * The routes of a kind of daily files: the state with the files,
     * {@code /{name}} with a page of lines, {@code /{name}/download}.
     */
    private void dailyRoutes(RouteGroup routes, String base, DailyLog log) {
        routes.addCallback(base, "GET", (client, request, response) -> {
            if (guard(request, response)) {
                JsonObject state = log.state();
                state.add("cleanup", cleanup.state());
                response.sendJson(200, state);
            }
        });
        routes.addCallback(base + "/{name}", "GET", (client, request, response) -> {
            if (guard(request, response)) {
                Path file = log.file(client.getPathParameters().get("name"));
                if (file == null) {
                    response.sendJson(404, error("No file with this name."));
                    return;
                }
                response.sendJson(200, DailyFiles.lines(file, intParameter(request, "page", 1), intParameter(request, "size", 200),
                        request.getParameters().get("q")));
            }
        });
        routes.addCallback(base + "/{name}/download", "GET", (client, request, response) -> {
            if (guard(request, response)) {
                Path file = log.file(client.getPathParameters().get("name"));
                if (file == null) {
                    response.sendJson(404, error("No file with this name."));
                    return;
                }
                response.getHeaders().put("content-type", "text/plain; charset=utf-8");
                response.getHeaders().put("content-disposition", "attachment; filename=\"" + file.getFileName() + "\"");
                response.sendData(200, Files.readAllBytes(file));
            }
        });
    }

    // ================================================================ pages

    private void page(Request request, Response response, String name) throws Exception {
        securityHeaders(response, PAGE_POLICY);
        if (!admin.isAllowed(request)) {
            response.getHeaders().put("content-type", "text/plain; charset=utf-8");
            response.sendData(403, "This address may not open the panel.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (publicFolder == null || !Files.isDirectory(publicFolder)) {
            response.getHeaders().put("content-type", "text/plain; charset=utf-8");
            response.sendData(404, ("The panel is not built: run Clean and Build (or npm run build in panel/). "
                    + "Looked for " + publicFolder).getBytes(StandardCharsets.UTF_8));
            return;
        }
        Path file = publicFolder.resolve(name).normalize();
        if (!file.startsWith(publicFolder) || !Files.isRegularFile(file)) {
            response.getHeaders().put("content-type", "text/plain; charset=utf-8");
            response.sendData(404, "Not found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        response.getHeaders().put("content-type", contentType(name));
        // the build names the files after their content: they never change
        response.getHeaders().put("cache-control", name.equals("index.html") ? "no-cache" : "public, max-age=31536000, immutable");
        response.sendData(200, Files.readAllBytes(file));
    }

    private static String contentType(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".html")) {
            return "text/html; charset=utf-8";
        } else if (lower.endsWith(".js")) {
            return "text/javascript; charset=utf-8";
        } else if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        } else if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        } else if (lower.endsWith(".png")) {
            return "image/png";
        } else if (lower.endsWith(".ico")) {
            return "image/x-icon";
        } else if (lower.endsWith(".woff2")) {
            return "font/woff2";
        } else if (lower.endsWith(".woff")) {
            return "font/woff";
        } else if (lower.endsWith(".json") || lower.endsWith(".map")) {
            return "application/json";
        }
        return "application/octet-stream";
    }

    private static void securityHeaders(Response response, String policy) {
        Map<String, String> headers = response.getHeaders();
        headers.put("content-security-policy", policy);
        headers.put("x-content-type-options", "nosniff");
        headers.put("x-frame-options", "DENY");
        headers.put("referrer-policy", "no-referrer");
    }

    // ================================================================ API

    private boolean guard(Request request, Response response) throws Exception {
        securityHeaders(response, "default-src 'none'; frame-ancestors 'none'");
        response.getHeaders().put("cache-control", "no-store");
        if (!admin.isAllowed(request)) {
            response.sendJson(403, error("This address may not use the panel."));
            return false;
        }
        if (!admin.isAuthenticated(request)) {
            response.sendJson(401, error("Login required."));
            return false;
        }
        return true;
    }

    private int intParameter(Request request, String name, int fallback) {
        String value = request.getParameters().get(name);
        try {
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static JsonObject error(String message) {
        JsonObject json = new JsonObject();
        json.addProperty("error", message);
        return json;
    }

    // ========================================================= connections

    private JsonObject connections() {
        JsonArray active = new JsonArray();
        JsonArray closed = new JsonArray();
        Server https = proxy.getHttpsServer();
        proxy.forEachServer(server -> {
            boolean tls = server == https;
            for (ClientExecutor executor : new ArrayList<>(server.getHttpClients())) {
                HttpVersion version = executor.getHttpVersion();
                active.add(connection(executor, server, tls, version == HttpVersion.HTTP_2 ? "http2" : version == HttpVersion.HTTP_3 ? "http3" : "http"));
            }
            for (ClientExecutor executor : new ArrayList<>(server.getWsClients())) {
                active.add(connection(executor, server, tls, "websocket"));
            }
            List<ConnectionRecord> records = server.getRecentConnections().snapshot();
            for (int i = records.size() - 1; i >= 0; i--) {
                JsonObject item = records.get(i).toJson();
                item.remove("headers");
                item.addProperty("server_port", server.getPort());
                String protocol = item.has("protocol") && !item.get("protocol").isJsonNull() ? item.get("protocol").getAsString() : "";
                item.addProperty("kind", protocol.toLowerCase(java.util.Locale.ROOT).contains("websocket") ? "websocket"
                        : protocol.contains("2") ? "http2" : protocol.contains("3") ? "http3" : "http");
                closed.add(item);
            }
        });
        addPlaces(active, "ip");
        addPlaces(closed, "address");
        JsonObject json = new JsonObject();
        json.add("active", active);
        json.add("closed", closed);
        return json;
    }

    /**
     * Adds to each item the place of its IP that is already in the cache
     * ({@code place}: flag, country code, country and city), without
     * looking anything up.
     */
    private void addPlaces(JsonArray items, String ipKey) {
        if (items == null || ipLocations == null) {
            return;
        }
        for (JsonElement element : items) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject item = element.getAsJsonObject();
            JsonElement ip = item.get(ipKey);
            JsonObject entry = ip == null || ip.isJsonNull() ? null : ipLocations.cached(ip.getAsString());
            if (entry != null && entry.has("success") && entry.get("success").getAsBoolean()) {
                JsonObject place = new JsonObject();
                for (String key : new String[]{"flag", "country_code", "country", "city"}) {
                    if (entry.has(key)) {
                        place.add(key, entry.get(key));
                    }
                }
                item.add("place", place);
            }
        }
    }

    private static JsonObject connection(ClientExecutor executor, Server server, boolean tls, String kind) {
        JsonObject item = new JsonObject();
        item.addProperty("id", executor.getId());
        item.addProperty("kind", kind);
        item.addProperty("protocol", executor.getHttpVersion().getProtocol());
        item.addProperty("ip", executor.getIp());
        item.addProperty("server_port", server.getPort());
        item.addProperty("tls", tls);
        long start = executor.getStart() == null ? 0 : executor.getStart().getTime();
        item.addProperty("started_at", start);
        item.addProperty("duration_ms", start == 0 ? 0 : System.currentTimeMillis() - start);
        item.addProperty("requests", executor.getRequestNumber());
        item.addProperty("status", executor.getResponseCode());
        item.addProperty("blocked", executor.isBlocked());
        Client client = executor.getClient();
        Request request = client == null ? null : client.getRequest();
        item.addProperty("method", request == null ? null : request.getMethod());
        item.addProperty("path", request == null ? null : request.getPath());
        item.addProperty("host", request == null ? null : request.getHost());
        return item;
    }

    // ========================================================== schedulers

    private JsonObject schedulers() {
        JsonArray alive = new JsonArray();
        List<Scheduler> running;
        synchronized (Scheduler.ALL_ALIVE_SCHEDULERS) {
            running = new ArrayList<>(Scheduler.ALL_ALIVE_SCHEDULERS);
        }
        for (Scheduler scheduler : running) {
            alive.add(summary(scheduler, true));
        }
        JsonArray finished = new JsonArray();
        List<Scheduler> recent = Scheduler.getRecentlyFinishedSchedulers();
        for (int i = recent.size() - 1; i >= 0; i--) {
            finished.add(summary(recent.get(i), false));
        }
        JsonObject json = new JsonObject();
        json.add("alive", alive);
        json.add("finished", finished);
        json.addProperty("finished_kept", Scheduler.getRecentlyFinishedSize());
        return json;
    }

    private static JsonObject summary(Scheduler scheduler, boolean alive) {
        JsonObject full = scheduler.toJson();
        JsonObject item = new JsonObject();
        item.addProperty("id", scheduler.getId());
        item.addProperty("name", scheduler.getName());
        for (String key : new String[]{"is_dynamic", "is_daemon", "max_executor", "peak_executors",
            "total_tasks_completed", "total_tasks_scheduled", "total_tasks_canceled", "total_task_execution_time"}) {
            if (full.has(key)) {
                item.add(key, full.get(key));
            }
        }
        item.addProperty("alive", alive);
        item.addProperty("virtual_thread", scheduler.isVirtualThread());
        JsonArray executors = full.has("executors") && full.get("executors").isJsonArray() ? full.getAsJsonArray("executors") : new JsonArray();
        int busy = 0;
        JsonArray current = new JsonArray();
        for (JsonElement element : executors) {
            JsonObject executor = element.getAsJsonObject();
            JsonElement task = executor.get("task");
            if (task != null && task.isJsonObject()) {
                busy++;
                JsonElement name = task.getAsJsonObject().get("name");
                current.add(name == null || name.isJsonNull() ? "(task)" : name.getAsString());
            }
        }
        item.addProperty("executors", executors.size());
        item.addProperty("busy_executors", busy);
        item.add("running_tasks", current);
        item.addProperty("queued_tasks", full.has("tasks") && full.get("tasks").isJsonArray() ? full.getAsJsonArray("tasks").size() : 0);
        item.addProperty("log_size", scheduler.getLogSize());
        return item;
    }

    private void scheduler(Client client, Response response) throws Exception {
        long id;
        try {
            id = Long.parseLong(client.getPathParameters().get("id"));
        } catch (NumberFormatException ex) {
            response.sendJson(404, error("No scheduler with this id."));
            return;
        }
        List<Scheduler> all;
        synchronized (Scheduler.ALL_ALIVE_SCHEDULERS) {
            all = new ArrayList<>(Scheduler.ALL_ALIVE_SCHEDULERS);
        }
        boolean alive = true;
        Scheduler found = null;
        for (Scheduler scheduler : all) {
            if (scheduler.getId() == id) {
                found = scheduler;
            }
        }
        if (found == null) {
            alive = false;
            for (Scheduler scheduler : Scheduler.getRecentlyFinishedSchedulers()) {
                if (scheduler.getId() == id) {
                    found = scheduler;
                }
            }
        }
        if (found == null) {
            response.sendJson(404, error("This scheduler is not running and is no longer among the recent ones."));
            return;
        }
        if (alive && found.getLogSize() == 0 && !found.isShutdown()) {
            found.setLogSize(TASK_LOG); // the completed tasks are kept from the first time someone opens this scheduler
        }
        JsonObject json = found.toJson();
        json.addProperty("alive", alive);
        json.addProperty("log_size", found.getLogSize());
        // the clock of the server, in the format of the task times, so the panel can tell how long a task runs
        json.addProperty("now", new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS").format(new java.util.Date()));
        response.sendJson(200, json);
    }

    // ============================================================= config

    private void saveConfig(Request request, Response response) throws Exception {
        String ip = request.getSocket() != null && request.getSocket().getInetAddress() != null
                ? request.getSocket().getInetAddress().getHostAddress() : "";
        long now = System.currentTimeMillis();
        long[] failures = saveFailures.get(ip);
        if (failures != null && failures[0] >= MAX_SAVE_FAILURES && now - failures[1] < SAVE_FAILURE_WINDOW) {
            response.sendJson(429, error("Too many wrong passwords. Try again in a few minutes."));
            return;
        }
        JsonElement body;
        try {
            body = request.getBodyAsJson();
        } catch (Exception ex) {
            response.sendJson(400, error("The body must be JSON."));
            return;
        }
        if (body == null || !body.isJsonObject()) {
            response.sendJson(400, error("The body must be a JSON object with password and config."));
            return;
        }
        JsonObject json = body.getAsJsonObject();
        String password = json.has("password") && !json.get("password").isJsonNull() ? json.get("password").getAsString() : "";
        String expected = proxy.getConfig().getAdminPassword();
        if (expected == null || !sameText(password, expected)) {
            long[] next = failures == null || now - failures[1] >= SAVE_FAILURE_WINDOW ? new long[]{0, now} : failures;
            next[0]++;
            next[1] = now;
            saveFailures.put(ip, next);
            response.sendJson(403, error("Wrong password: the settings were not saved."));
            return;
        }
        saveFailures.remove(ip);
        if (!json.has("config") || !json.get("config").isJsonObject()) {
            response.sendJson(400, error("Missing config."));
            return;
        }
        boolean created = !config.exists();
        try {
            config.save(json.getAsJsonObject("config"));
        } catch (IllegalArgumentException ex) {
            response.sendJson(400, error(ex.getMessage()));
            return;
        } catch (IOException ex) {
            response.sendJson(500, error("The settings file could not be written: " + ex.getMessage()));
            return;
        }
        String warning = null;
        if (created) {
            // only the panel was running: the proxy starts with the new file on the next start
            warning = "Created " + config.getFile() + ". Restart the program to run the proxy with it.";
        } else {
            try {
                proxy.reload();
            } catch (IOException | RuntimeException ex) {
                warning = "Saved, but the proxy could not apply it: " + ex.getMessage();
            }
        }
        logFiles.readSettings();
        console.readSettings();
        JsonObject result = new JsonObject();
        result.addProperty("saved", true);
        result.addProperty("exists", true);
        result.addProperty("warning", warning);
        result.add("config", config.read());
        response.sendJson(200, result);
    }

    private static boolean sameText(String given, String expected) {
        return MessageDigest.isEqual(sha256(given), sha256(expected));
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
