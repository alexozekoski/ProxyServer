/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Main.java to edit this template
 */
package proxyserver;

import github.alexozk.scheduler.Scheduler;
import github.alexozekoski.http.proxyio.ProxyAdmin;
import github.alexozekoski.http.proxyio.ProxyApp;
import github.alexozekoski.http.proxyio.ProxyBackend;
import github.alexozekoski.http.proxyio.ProxyConfig;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.StringJoiner;
import java.util.concurrent.CountDownLatch;
import proxyserver.panel.ConsoleFileService;
import proxyserver.panel.IpLocationService;
import proxyserver.panel.LogCleanupService;
import proxyserver.panel.LogFileService;
import proxyserver.panel.PanelApi;
import proxyserver.panel.PanelConfig;
import proxyserver.panel.PanelFront;
import proxyserver.panel.PanelHistory;
import proxyserver.panel.PanelLive;

/**
 * Executable of the load-balancing reverse proxy of the HttpServer project
 * ({@link github.alexozekoski.http.proxyio.ProxyServer}): reads the settings
 * from a JSON file, starts the proxy and stops it gracefully when the process
 * ends (Ctrl+C or a stop signal).
 *
 * <pre>
 * java -jar ProxyServer.jar [env.json]
 * </pre>
 *
 * Without an argument it uses {@value #DEFAULT_CONFIG} next to the jar (the
 * server's config in {@code dist/}), or else the one in the current folder
 * ({@value #LEGACY_CONFIG}, the name of older versions, when there is no
 * {@value #DEFAULT_CONFIG}).
 * When neither exists (running from the IDE, for instance) it runs only the
 * panel, on port {@value #PANEL_ONLY_PORT}, only for this machine, with the
 * login {@value #PANEL_ONLY_LOGIN} / {@value #PANEL_ONLY_LOGIN}; saving the
 * settings in the panel creates the file.
 *
 * Every setting (ports, apps, backends, HTTPS, health check, admin server) is
 * in the file; see {@link ProxyConfig} and the HttpServer README. With
 * {@code admin.host} the panel (the build of {@code panel/}, in the
 * {@code public} folder next to the jar) answers on the ports of the proxy for
 * the hosts that start with that prefix ({@code painel.<ip or domain>}); with
 * {@code admin.port} it also opens on a port of its own. {@code log_files}
 * (on by default) writes the requests to daily files; {@code console_files}
 * (on by default) saves what is printed on the terminal (the start, the stop,
 * the errors) to daily files; the old files of both are deleted by a
 * background service ({@link LogCleanupService}).
 *
 * @author alexo
 */
public class ProxyServer {

    /**
     * Name of the settings file used when none is given.
     */
    public static final String DEFAULT_CONFIG = "env.json";

    /**
     * Name of the settings file of older versions, still read when there is
     * no {@value #DEFAULT_CONFIG}.
     */
    public static final String LEGACY_CONFIG = "proxy.json";

    /**
     * Port of the panel when there is no settings file (only the panel runs).
     */
    public static final int PANEL_ONLY_PORT = 9000;

    /**
     * User and password of the panel when there is no settings file (it only
     * answers this machine then).
     */
    public static final String PANEL_ONLY_LOGIN = "admin";

    /**
     * Requests kept for the list of the panel.
     */
    public static final int PANEL_REQUESTS = 10_000;

    /**
     * Closed connections kept by each server, for the panel.
     */
    public static final int RECENT_CONNECTIONS = 500;

    /**
     * Finished schedulers kept, for the panel.
     */
    public static final int RECENT_SCHEDULERS = 50;

    /**
     * @param args the command line arguments: the settings file (default
     * {@value #DEFAULT_CONFIG} next to the jar, or in the current folder)
     */
    public static void main(String[] args) {
        if (args.length > 0 && (args[0].equals("-h") || args[0].equals("--help"))) {
            printUsage();
            return;
        }
        Path configFile;
        boolean panelOnly = false;
        if (args.length > 0) {
            configFile = Path.of(args[0]).toAbsolutePath().normalize();
            if (!Files.isRegularFile(configFile)) {
                System.err.println("Settings file not found: " + configFile);
                printUsage();
                System.exit(1);
                return;
            }
        } else {
            Path found = defaultConfig();
            panelOnly = found == null;
            configFile = (panelOnly ? newConfig() : found).toAbsolutePath().normalize();
        }

        // from here on, what is printed also goes to the daily files of the terminal (console_files)
        ConsoleFileService console = new ConsoleFileService(configFile);
        console.capture();
        console.start();
        if (args.length == 0 && LEGACY_CONFIG.equals(String.valueOf(configFile.getFileName()))) {
            System.out.println("Settings read from " + configFile + ": rename it to " + DEFAULT_CONFIG
                    + " (" + LEGACY_CONFIG + " is the name of older versions)");
        }

        github.alexozekoski.http.proxyio.ProxyServer proxy;
        if (panelOnly) {
            // no settings yet: no apps, only the panel, for this machine (admin / admin)
            ProxyConfig config = new ProxyConfig().setPort(PANEL_ONLY_PORT).setAdminLogin(PANEL_ONLY_LOGIN, PANEL_ONLY_LOGIN);
            config.getAdminAllow().add("127.0.0.1");
            config.getAdminAllow().add("::1");
            proxy = new github.alexozekoski.http.proxyio.ProxyServer(config);
        } else {
            try {
                proxy = github.alexozekoski.http.proxyio.ProxyServer.fromFile(configFile);
            } catch (IOException | IllegalArgumentException ex) {
                System.err.println("Invalid settings in " + configFile + ": " + ex.getMessage());
                console.shutdown();
                System.exit(1);
                return;
            }
        }
        PanelHistory history = new PanelHistory(PANEL_REQUESTS);
        LogFileService logFiles = new LogFileService(configFile);
        IpLocationService ipLocations = new IpLocationService(configFile); // where the clients are: ipwho.is, cached a week
        PanelLive live = new PanelLive(proxy, history); // the live numbers of the open pages, over WebSocket
        Scheduler.setRecentlyFinishedSize(RECENT_SCHEDULERS); // the Schedulers screen lists the last finished ones
        proxy.forEachServer(server -> {
            server.setRecentConnectionsSize(RECENT_CONNECTIONS);
            server.setAction(null); // no line per route from the Server: the requests go to the log files
        });
        // the requests go to the history of the panel and to the request log files, not to the
        // terminal: the terminal is for the start, the stop and the errors
        proxy.setAccessLog(exchange -> {
            history.add(exchange);
            logFiles.log(exchange);
            ipLocations.offer(exchange.getClientIp());
        });

        try {
            proxy.start();
        } catch (IOException | RuntimeException ex) {
            System.err.println((panelOnly ? "The panel could not start on port " + PANEL_ONLY_PORT + ": " : "The proxy could not start: ")
                    + ex.getMessage());
            console.shutdown();
            System.exit(1);
            return;
        }
        logFiles.start();
        ipLocations.start();
        live.start();
        LogCleanupService cleanup = new LogCleanupService(console, logFiles); // deletes the old files of both
        cleanup.start();
        Path publicFolder = publicFolder();
        PanelConfig panelConfig = new PanelConfig(configFile);
        // the panel on the ports of the proxy, for the hosts of admin.host
        ProxyAdmin hostAdmin = new ProxyAdmin(proxy, 0); // not listening: lends its login and API routes
        PanelApi.attach(proxy, hostAdmin, history, logFiles, console, cleanup, ipLocations, live, panelConfig, publicFolder);
        PanelFront front = panelOnly
                ? PanelFront.installForEveryHost(proxy, configFile, hostAdmin.getServer().getRouteGroup())
                : PanelFront.install(proxy, configFile, hostAdmin.getServer().getRouteGroup());
        // and on admin.port, when set
        if (proxy.getAdmin() != null) {
            proxy.getAdmin().getServer().setAction(null);
            PanelApi.attach(proxy, proxy.getAdmin(), history, logFiles, console, cleanup, ipLocations, live, panelConfig, publicFolder);
        }

        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("Stopping the proxy...");
            try {
                proxy.stop();
            } catch (IOException ex) {
                System.err.println("Error while stopping the proxy: " + ex.getMessage());
            } finally {
                logFiles.shutdown();
                ipLocations.shutdown();
                live.shutdown();
                cleanup.shutdown();
                console.shutdown(); // last: it saves the lines printed while stopping
                stopped.countDown();
            }
        }, "proxy-shutdown"));

        if (panelOnly) {
            printPanelOnly(configFile, publicFolder);
        } else {
            printSummary(proxy, configFile, front.getPrefix(), publicFolder);
        }

        try {
            stopped.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * {@value #DEFAULT_CONFIG} next to the jar when it exists (dist/env.json
     * on the server, whatever the current folder), otherwise in the current
     * folder; then the same for {@value #LEGACY_CONFIG}, the name of older
     * versions; {@code null} when none exists.
     */
    private static Path defaultConfig() {
        for (String name : new String[]{DEFAULT_CONFIG, LEGACY_CONFIG}) {
            Path besideJar = besideJar(name);
            if (besideJar != null && Files.isRegularFile(besideJar)) {
                return besideJar;
            }
            Path current = Path.of(name);
            if (Files.isRegularFile(current)) {
                return current;
            }
        }
        return null;
    }

    /**
     * Where the panel creates the settings file when there is none: next to
     * the jar, or in the current folder (running from the IDE).
     */
    private static Path newConfig() {
        Path besideJar = besideJar(DEFAULT_CONFIG);
        return besideJar != null ? besideJar : Path.of(DEFAULT_CONFIG);
    }

    /**
     * A file next to the jar, or {@code null} when not run from a jar.
     */
    private static Path besideJar(String name) {
        try {
            Path code = Path.of(ProxyServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(code)) {
                return code.resolveSibling(name);
            }
        } catch (URISyntaxException | RuntimeException ex) {
            // not run from a jar file
        }
        return null;
    }

    private static void printPanelOnly(Path configFile, Path panel) {
        String built = Files.isRegularFile(panel.resolve("index.html")) ? "" : "  (not built yet: " + panel + ")";
        System.out.println("No settings file: running only the panel.");
        System.out.println("  Panel: http://localhost:" + PANEL_ONLY_PORT + "/  (only from this machine)" + built);
        System.out.println("  Login: " + PANEL_ONLY_LOGIN + " / " + PANEL_ONLY_LOGIN);
        System.out.println("  Settings > Edit settings creates " + configFile + ";");
        System.out.println("  restart afterwards to run the proxy with it.");
        System.out.println("Press Ctrl+C to stop.");
    }

    /**
     * The build of the panel: {@code public} next to the jar ({@code dist/public}
     * after Clean and Build), else {@code dist/public} or {@code panel/dist}
     * of the current folder (running from the IDE).
     */
    private static Path publicFolder() {
        try {
            Path code = Path.of(ProxyServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(code)) {
                Path besideJar = code.resolveSibling("public");
                if (Files.isDirectory(besideJar)) {
                    return besideJar;
                }
            }
        } catch (URISyntaxException | RuntimeException ex) {
            // not run from a jar file
        }
        for (String candidate : new String[]{"dist/public", "public", "panel/dist"}) {
            Path folder = Path.of(candidate).toAbsolutePath().normalize();
            if (Files.isRegularFile(folder.resolve("index.html"))) {
                return folder;
            }
        }
        return Path.of("dist/public").toAbsolutePath().normalize();
    }

    private static void printSummary(github.alexozekoski.http.proxyio.ProxyServer proxy, Path configFile, String panelHost, Path panel) {
        ProxyConfig config = proxy.getConfig();
        System.out.println("Proxy started with " + configFile);
        System.out.println("  HTTP:  port " + config.getPort());
        if (config.isHttps()) {
            System.out.println("  HTTPS: port " + config.getHttpsPort());
        }
        String built = Files.isRegularFile(panel.resolve("index.html")) ? "" : "  (not built yet: " + panel + ")";
        if (panelHost != null) {
            String port = config.getPort() == 80 ? "" : ":" + config.getPort();
            if (panelHost.contains(".") || panelHost.contains(":")) {
                // a whole host or the IP of the server: that address itself is the panel
                System.out.println("  Panel: http://" + panelHost + port + "/" + built);
            } else {
                System.out.println("  Panel: http://" + panelHost + ".<this server's IP or domain>" + port + "/" + built);
                System.out.println("         on this machine: http://" + panelHost + ".localhost" + port + "/");
            }
        }
        if (config.getAdminPort() > 0) {
            System.out.println("  Panel: http://127.0.0.1:" + config.getAdminPort() + "/" + built);
        }
        if (panelHost == null && config.getAdminPort() <= 0) {
            System.out.println("  Panel: off (set admin.host, e.g. \"painel\", in the settings)");
        }
        for (ProxyApp app : proxy.getApps()) {
            StringJoiner backends = new StringJoiner(", ");
            for (ProxyBackend backend : app.getBackends()) {
                backends.add(backend.toString());
            }
            String domains = app.getDomains().isEmpty() ? "any host" : String.join(", ", app.getDomains());
            if (app.isFolder()) {
                System.out.println("  App " + app.getName() + ": " + domains + " " + app.getPathPrefix()
                        + " -> folder " + app.getFolderFile());
            } else {
                System.out.println("  App " + app.getName() + ": " + domains + " " + app.getPathPrefix()
                        + " -> " + backends + " (" + app.getBalancer() + ")");
            }
        }
        System.out.println("Press Ctrl+C to stop.");
    }

    private static void printUsage() {
        System.err.println("Usage: java -jar ProxyServer.jar [settings.json]");
        System.err.println("Default: " + DEFAULT_CONFIG + " next to the jar, or else in the current folder;");
        System.err.println("without either, only the panel runs, on port " + PANEL_ONLY_PORT + " of this machine");
    }

}
