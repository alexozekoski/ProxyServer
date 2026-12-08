package proxyserver.panel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import github.alexozekoski.http.proxyio.ProxyServer;
import github.alexozekoski.http.route.Route;
import github.alexozekoski.http.route.RouteGroup;
import github.alexozekoski.http.server.Server;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Serves the panel on the ports of the proxy itself, by host name: with
 *
 * <pre>{@code
 * "admin": {"host": "painel", "username": "...", "password": "...", "allow": [...]}
 * }</pre>
 *
 * a request whose host is {@code painel} or starts with {@code painel.}
 * ({@code painel.173.212.246.69}, {@code painel.example.com},
 * {@code painel.173.212.246.69.nip.io}...) goes to the panel; every other
 * request goes to the apps, as before. The prefix is read again when the
 * settings file changes.
 *
 * It works by putting one route in front of the routes of each server of the
 * proxy (HTTP and HTTPS): it hands the request to the panel's routes or to
 * the proxy's own, and passes their status on.
 *
 * @author alexo
 */
public final class PanelFront {

    private final Path configFile;

    private final RouteGroup panelRoutes;

    private volatile String prefix;

    private final boolean everyHost;

    private volatile long checkedAt = 0;

    private volatile long configModified = -1;

    private PanelFront(Path configFile, RouteGroup panelRoutes, boolean everyHost) {
        this.configFile = configFile.toAbsolutePath();
        this.panelRoutes = panelRoutes;
        this.everyHost = everyHost;
        if (!everyHost) {
            readPrefix();
        }
    }

    /**
     * Puts the panel in front of the apps on every server of the proxy.
     *
     * @param proxy the proxy
     * @param configFile its settings file ({@code admin.host})
     * @param panelRoutes the routes of the panel (login, API and pages)
     * @return the front
     */
    public static PanelFront install(ProxyServer proxy, Path configFile, RouteGroup panelRoutes) {
        PanelFront front = new PanelFront(configFile, panelRoutes, false);
        proxy.forEachServer(front::wrap);
        return front;
    }

    /**
     * Sends every request to the panel, whatever its host: for a proxy that
     * runs only the panel (no settings file yet).
     *
     * @param proxy the proxy (without apps)
     * @param configFile the settings file the panel will create
     * @param panelRoutes the routes of the panel (login, API and pages)
     * @return the front
     */
    public static PanelFront installForEveryHost(ProxyServer proxy, Path configFile, RouteGroup panelRoutes) {
        PanelFront front = new PanelFront(configFile, panelRoutes, true);
        proxy.forEachServer(front::wrap);
        return front;
    }

    private void wrap(Server server) {
        RouteGroup apps = server.getRouteGroup();
        RouteGroup routes = new RouteGroup();
        routes.addCallback("/*", Route.ANY_METHOD, (client, request, response) -> {
            RouteGroup target = isPanelHost(request.getHost()) ? panelRoutes : apps;
            int status = target.executeTrack(client);
            if (!response.isHeaderSent() && status != response.getResponseCode()) {
                response.setResponseCode(status); // the server sends its error page for it
            }
        });
        server.setRouteGroup(routes);
    }

    /**
     * Returns the host prefix of the panel ({@code admin.host}), or
     * {@code null} when it is off.
     *
     * @return the prefix, or {@code null}
     */
    public String getPrefix() {
        if (everyHost) {
            return null;
        }
        refresh();
        return prefix;
    }

    /**
     * Returns {@code true} if a request for this host goes to the panel.
     *
     * @param host the {@code Host} of the request (with or without port)
     * @return {@code true} for the panel
     */
    public boolean isPanelHost(String host) {
        if (everyHost) {
            return true;
        }
        String start = getPrefix();
        if (start == null || host == null) {
            return false;
        }
        String name = host.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("[")) {
            return false; // an IPv6 literal has no subdomain
        }
        int colon = name.lastIndexOf(':');
        if (colon > 0) {
            name = name.substring(0, colon);
        }
        return name.equals(start) || name.startsWith(start + ".");
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - checkedAt < 5000) {
            return;
        }
        checkedAt = now;
        try {
            if (Files.getLastModifiedTime(configFile).toMillis() != configModified) {
                readPrefix();
            }
        } catch (Exception ignored) {
            // keep the prefix while the file is being saved
        }
    }

    private synchronized void readPrefix() {
        try {
            configModified = Files.getLastModifiedTime(configFile).toMillis();
            JsonObject json = PanelConfig.readFile(configFile);
            String value = null;
            JsonElement admin = json.get("admin");
            if (admin != null && admin.isJsonObject()) {
                JsonElement host = admin.getAsJsonObject().get("host");
                if (host != null && !host.isJsonNull() && !host.getAsString().isBlank()) {
                    value = host.getAsString().trim().toLowerCase(Locale.ROOT);
                    while (value.endsWith(".")) {
                        value = value.substring(0, value.length() - 1);
                    }
                }
            }
            prefix = value == null || value.isEmpty() ? null : value;
        } catch (Exception ex) {
            // invalid file: keep the last prefix
        }
    }
}
