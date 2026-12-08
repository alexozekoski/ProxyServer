/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Main.java to edit this template
 */
package proxyserver;

import github.alexozekoski.http.proxyio.ProxyAccessLog;
import github.alexozekoski.http.proxyio.ProxyApp;
import github.alexozekoski.http.proxyio.ProxyBackend;
import github.alexozekoski.http.proxyio.ProxyConfig;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.StringJoiner;
import java.util.concurrent.CountDownLatch;

/**
 * Executable of the load-balancing reverse proxy of the HttpServer project
 * ({@link github.alexozekoski.http.proxyio.ProxyServer}): reads the settings
 * from a JSON file, starts the proxy and stops it gracefully when the process
 * ends (Ctrl+C or a stop signal).
 *
 * <pre>
 * java -jar ProxyServer.jar [proxy.json]
 * </pre>
 *
 * Without an argument it uses {@value #DEFAULT_CONFIG} next to the jar (the
 * server's config in {@code dist/}), or else the one in the current folder.
 *
 * Every setting (ports, apps, backends, HTTPS, health check, admin server) is
 * in the file; see {@link ProxyConfig} and the HttpServer README.
 *
 * @author alexo
 */
public class ProxyServer {

    /**
     * Name of the settings file used when none is given.
     */
    public static final String DEFAULT_CONFIG = "proxy.json";

    /**
     * @param args the command line arguments: the settings file (default
     * {@value #DEFAULT_CONFIG} next to the jar, or in the current folder)
     */
    public static void main(String[] args) {
        if (args.length > 0 && (args[0].equals("-h") || args[0].equals("--help"))) {
            printUsage();
            return;
        }
        Path configFile = (args.length > 0 ? Path.of(args[0]) : defaultConfig()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(configFile)) {
            System.err.println("Settings file not found: " + configFile);
            printUsage();
            System.exit(1);
            return;
        }

        github.alexozekoski.http.proxyio.ProxyServer proxy;
        try {
            proxy = github.alexozekoski.http.proxyio.ProxyServer.fromFile(configFile);
        } catch (IOException | IllegalArgumentException ex) {
            System.err.println("Invalid settings in " + configFile + ": " + ex.getMessage());
            System.exit(1);
            return;
        }
        proxy.setAccessLog(ProxyAccessLog.to(System.out));

        try {
            proxy.start();
        } catch (IOException | RuntimeException ex) {
            System.err.println("The proxy could not start: " + ex.getMessage());
            System.exit(1);
            return;
        }

        CountDownLatch stopped = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("Stopping the proxy...");
            try {
                proxy.stop();
            } catch (IOException ex) {
                System.err.println("Error while stopping the proxy: " + ex.getMessage());
            } finally {
                stopped.countDown();
            }
        }, "proxy-shutdown"));

        printSummary(proxy, configFile);

        try {
            stopped.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * {@value #DEFAULT_CONFIG} next to the jar when it exists (dist/proxy.json
     * on the server, whatever the current folder), otherwise in the current
     * folder.
     */
    private static Path defaultConfig() {
        try {
            Path code = Path.of(ProxyServer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(code)) {
                Path besideJar = code.resolveSibling(DEFAULT_CONFIG);
                if (Files.isRegularFile(besideJar)) {
                    return besideJar;
                }
            }
        } catch (URISyntaxException | RuntimeException ex) {
            // not run from a jar file: use the current folder
        }
        return Path.of(DEFAULT_CONFIG);
    }

    private static void printSummary(github.alexozekoski.http.proxyio.ProxyServer proxy, Path configFile) {
        ProxyConfig config = proxy.getConfig();
        System.out.println("Proxy started with " + configFile);
        System.out.println("  HTTP:  port " + config.getPort());
        if (config.isHttps()) {
            System.out.println("  HTTPS: port " + config.getHttpsPort());
        }
        if (config.getAdminPort() > 0) {
            System.out.println("  Admin: http://127.0.0.1:" + config.getAdminPort() + "/");
        }
        for (ProxyApp app : proxy.getApps()) {
            StringJoiner backends = new StringJoiner(", ");
            for (ProxyBackend backend : app.getBackends()) {
                backends.add(backend.toString());
            }
            String domains = app.getDomains().isEmpty() ? "any host" : String.join(", ", app.getDomains());
            System.out.println("  App " + app.getName() + ": " + domains + " " + app.getPathPrefix()
                    + " -> " + backends + " (" + app.getBalancer() + ")");
        }
        System.out.println("Press Ctrl+C to stop.");
    }

    private static void printUsage() {
        System.err.println("Usage: java -jar ProxyServer.jar [settings.json]");
        System.err.println("Default: " + DEFAULT_CONFIG + " next to the jar, or else in the current folder");
    }

}
