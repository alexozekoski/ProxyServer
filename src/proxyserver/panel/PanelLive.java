package proxyserver.panel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import github.alexozekoski.http.proxyio.ProxyAdmin;
import github.alexozekoski.http.proxyio.ProxyServer;
import github.alexozekoski.http.server.Request;
import github.alexozekoski.http.server.WebSocketClient;
import github.alexozekoski.http.server.websocket.WebSocketClientListenerAdapter;
import github.alexozk.service.Service;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends the live numbers of the panel to the open pages over one WebSocket
 * each ({@code /api/panel/live}), instead of one request per screen every
 * few seconds: the status of the proxy every 2 seconds, and the metrics of
 * the range the page shows: all of its minutes when the range or the minute
 * changes, the totals and the last two minutes ({@code "tail": true}) when
 * there are new requests in the same minute.
 *
 * The page sends {@code {"type":"range","minutes":60}} to change the range
 * ({@code 0}: no metrics, for the screens that do not show them),
 * {@code {"type":"visible","visible":false}} while its tab is hidden (only
 * the pings and the login check go on) and {@code {"type":"ping"}}
 * (answered with {@code {"type":"pong"}}); this service sends a WebSocket
 * ping every 25 seconds, so proxies and routers on the way keep the
 * connection. While the page stays open the login is
 * checked on every round: when it ends (timeout, sign out, restart) the page
 * gets {@code {"type":"expired"}} and the connection closes.
 *
 * A {@link Service} of the Scheduler: one thread sends to every page.
 *
 * @author alexo
 */
public final class PanelLive extends Service<Void> {

    /**
     * Time between two rounds, in milliseconds.
     */
    static final int ROUND = 2000;

    /**
     * Time between two WebSocket pings, in milliseconds.
     */
    static final long PING = 25_000;

    /**
     * Read timeout of a page: without a frame for this long (its pings come
     * every 25 seconds) the connection is closed.
     */
    static final int READ_TIMEOUT = 90_000;

    private final ProxyServer proxy;

    private final PanelHistory history;

    private final Set<Page> pages = ConcurrentHashMap.newKeySet();

    /**
     * One open page.
     */
    private static final class Page {

        final WebSocketClient ws;

        final Request request;

        final ProxyAdmin admin;

        volatile int minutes = 60;

        volatile boolean rangeChanged = true;

        volatile boolean hidden;

        long sentVersion = -1;

        long sentMinute = -1;

        long lastPing = System.currentTimeMillis();

        Page(WebSocketClient ws, Request request, ProxyAdmin admin) {
            this.ws = ws;
            this.request = request;
            this.admin = admin;
        }
    }

    /**
     * Creates the service; call {@link #start()}.
     *
     * @param proxy the proxy
     * @param history the requests and metrics
     */
    public PanelLive(ProxyServer proxy, PanelHistory history) {
        super("Panel live", ROUND, false, true);
        this.proxy = proxy;
        this.history = history;
    }

    @Override
    protected void startup() {
        // nothing to prepare: the pages come with their connections
    }

    @Override
    protected void execute() {
        if (pages.isEmpty()) {
            return;
        }
        JsonElement status = proxy.toJson();
        Map<Integer, JsonObject> metrics = new HashMap<>();
        Map<Integer, JsonObject> tails = new HashMap<>();
        long version = history.version();
        long minute = System.currentTimeMillis() / 60_000;
        long now = System.currentTimeMillis();
        for (Page page : pages) {
            if (page.ws.isClosed()) {
                pages.remove(page);
                continue;
            }
            try {
                if (!page.admin.isAllowed(page.request) || !page.admin.isAuthenticated(page.request)) {
                    send(page, message("expired"));
                    pages.remove(page);
                    page.ws.close();
                    continue;
                }
                if (page.hidden) {
                    pingIfDue(page, now);
                    continue; // the tab is hidden: nothing to draw
                }
                JsonObject json = message("live");
                json.add("status", status);
                int minutes = page.minutes;
                if (minutes <= 0) {
                    // a screen without the charts: the status only
                } else if (page.rangeChanged || page.sentMinute != minute) {
                    // a new range or a new minute: every minute of the range
                    json.addProperty("minutes", minutes);
                    json.add("metrics", metrics.computeIfAbsent(minutes, history::metrics));
                } else if (page.sentVersion != version) {
                    // new requests in this minute: the totals and the last two minutes ("tail")
                    json.addProperty("minutes", minutes);
                    json.add("metrics", tails.computeIfAbsent(minutes, m -> history.metrics(m, 2)));
                }
                page.rangeChanged = false;
                page.sentVersion = version;
                page.sentMinute = minute;
                send(page, json);
                pingIfDue(page, now);
            } catch (IOException ex) {
                pages.remove(page);
                closeQuietly(page);
            }
        }
    }

    /**
     * Serves one page: answers the WebSocket handshake, sends the numbers at
     * once and keeps the connection until the page closes it, the login
     * ends or the proxy stops. Runs on the thread of the connection.
     *
     * @param ws the WebSocket of the page (its login already checked)
     * @param request its handshake, whose login cookie is checked on every
     * round
     * @param admin the login of the panel
     * @throws Exception if the connection fails
     */
    public void serve(WebSocketClient ws, Request request, ProxyAdmin admin) throws Exception {
        Page page = new Page(ws, request, admin);
        String minutes = request.getParameters().get("minutes");
        if (minutes != null) {
            page.minutes = range(minutes);
        }
        ws.setAsyncSend(true); // a slow page does not hold the others
        ws.addEventListener(new WebSocketClientListenerAdapter() {
            @Override
            public void onText(String text) throws Exception {
                receive(page, text);
            }

            @Override
            public void onClose() {
                pages.remove(page);
            }

            @Override
            public void onError(Exception ex) {
                if (!(ex instanceof IOException)) {
                    ex.printStackTrace(); // a bug, not a page that went away
                }
                // a lost connection (closed tab, computer asleep, network gone) just ends the page
            }
        });
        ws.sendHeader();
        ws.setTimeout(READ_TIMEOUT);
        pages.add(page);
        execute("Panel live: new page", () -> execute()); // the first numbers now, not at the next round
        try {
            ws.run();
        } finally {
            pages.remove(page);
        }
    }

    private static void pingIfDue(Page page, long now) throws IOException {
        if (now - page.lastPing >= PING) {
            page.lastPing = now;
            page.ws.sendPing();
        }
    }

    private void receive(Page page, String text) throws IOException {
        JsonObject json;
        try {
            json = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException ex) {
            return; // not ours
        }
        String type = json.has("type") ? json.get("type").getAsString() : "";
        if ("ping".equals(type)) {
            send(page, message("pong"));
        } else if ("range".equals(type) && json.has("minutes")) {
            page.minutes = range(json.get("minutes").getAsString());
            page.rangeChanged = true;
            execute("Panel live: new range", () -> execute());
        } else if ("visible".equals(type) && json.has("visible")) {
            boolean hidden = !json.get("visible").getAsBoolean();
            if (page.hidden != hidden) {
                page.hidden = hidden;
                if (!hidden) {
                    page.rangeChanged = true; // back on screen: every number again, now
                    execute("Panel live: page visible", () -> execute());
                }
            }
        }
    }

    private static int range(String value) {
        try {
            return Math.max(0, Math.min(PanelHistory.MINUTES, Integer.parseInt(value.trim())));
        } catch (NumberFormatException ex) {
            return 60;
        }
    }

    private static JsonObject message(String type) {
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        return json;
    }

    private static void send(Page page, JsonObject json) throws IOException {
        page.ws.sendText(json.toString());
    }

    private static void closeQuietly(Page page) {
        try {
            page.ws.close();
        } catch (IOException ignored) {
        }
    }

    /**
     * Returns how many pages are connected.
     *
     * @return the open pages
     */
    public int getPages() {
        return pages.size();
    }

    /**
     * Closes the pages and stops the service.
     */
    @Override
    public void shutdown() {
        for (Page page : pages) {
            closeQuietly(page);
        }
        pages.clear();
        super.shutdown();
    }
}
