package proxyserver.panel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import github.alexozekoski.http.proxyio.ProxyExchange;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;

/**
 * What the panel shows about the traffic: the last requests (for the paged
 * list) and totals per minute of the last 24 hours (for the charts). Fed by
 * the proxy's access log; everything is in memory and starts empty when the
 * proxy starts.
 *
 * @author alexo
 */
public final class PanelHistory {

    /**
     * Minutes kept for the charts (24 hours).
     */
    public static final int MINUTES = 24 * 60;

    private static final int LATENCY_SAMPLES = 256;

    private final int capacity;

    private final ArrayDeque<JsonObject> requests;

    private final Minute[] minutes = new Minute[MINUTES];

    private long nextId = 1;

    private long version = 0;

    /**
     * Totals of one minute.
     */
    private static final class Minute {

        long minute = -1;

        int count;

        final int[] statusClass = new int[6]; // [0] = no response, [1..5] = 1xx..5xx

        long sumMillis;

        long maxMillis;

        long bytesIn;

        long bytesOut;

        int websockets;

        final int[] protocols = new int[4]; // [0] = not known, [1] = HTTP/1.x, [2] = HTTP/2, [3] = HTTP/3

        final int[] samples = new int[LATENCY_SAMPLES];

        int seen;

        final Map<String, Integer> apps = new HashMap<>();

        void reset(long minute) {
            this.minute = minute;
            count = 0;
            Arrays.fill(statusClass, 0);
            sumMillis = 0;
            maxMillis = 0;
            bytesIn = 0;
            bytesOut = 0;
            websockets = 0;
            Arrays.fill(protocols, 0);
            seen = 0;
            apps.clear();
        }
    }

    /**
     * Creates the history.
     *
     * @param capacity how many requests the list keeps
     */
    public PanelHistory(int capacity) {
        this.capacity = Math.max(100, capacity);
        this.requests = new ArrayDeque<>(this.capacity);
        for (int i = 0; i < MINUTES; i++) {
            minutes[i] = new Minute();
        }
    }

    /**
     * Records a request that ended.
     *
     * @param exchange the request
     */
    public void add(ProxyExchange exchange) {
        JsonObject json = exchange.toJson();
        long time = number(json, "time", System.currentTimeMillis());
        int status = (int) number(json, "status", 0);
        long duration = Math.max(0, number(json, "duration_ms", 0));
        String app = text(json, "app");
        synchronized (this) {
            version++;
            json.addProperty("id", nextId++);
            requests.addFirst(json);
            while (requests.size() > capacity) {
                requests.removeLast();
            }
            long minute = time / 60_000;
            Minute bucket = minutes[(int) Math.floorMod(minute, (long) MINUTES)];
            if (bucket.minute != minute) {
                bucket.reset(minute);
            }
            bucket.count++;
            bucket.statusClass[status >= 100 && status < 600 ? status / 100 : 0]++;
            bucket.sumMillis += duration;
            bucket.maxMillis = Math.max(bucket.maxMillis, duration);
            bucket.bytesIn += Math.max(0, number(json, "bytes_from_client", 0));
            bucket.bytesOut += Math.max(0, number(json, "bytes_to_client", 0));
            bucket.protocols[protocolIndex(text(json, "protocol"))]++;
            if (json.has("websocket") && !json.get("websocket").isJsonNull() && json.get("websocket").getAsBoolean()) {
                bucket.websockets++;
            }
            // reservoir sample of the durations, for the 95th percentile
            if (bucket.seen < LATENCY_SAMPLES) {
                bucket.samples[bucket.seen] = (int) Math.min(Integer.MAX_VALUE, duration);
            } else {
                int slot = ThreadLocalRandom.current().nextInt(bucket.seen + 1);
                if (slot < LATENCY_SAMPLES) {
                    bucket.samples[slot] = (int) Math.min(Integer.MAX_VALUE, duration);
                }
            }
            bucket.seen++;
            bucket.apps.merge(app == null ? "(no app)" : app, 1, Integer::sum);
        }
    }

    /**
     * Returns a number that changes with each request recorded, for the
     * live pages to send the metrics only when there is something new.
     *
     * @return the count of requests recorded since the start
     */
    public synchronized long version() {
        return version;
    }

    /**
     * Returns the totals per minute of the last minutes, oldest first, with
     * the totals of the whole range.
     *
     * @param count how many minutes (1 to {@link #MINUTES})
     * @return the metrics
     */
    public JsonObject metrics(int count) {
        return metrics(count, count);
    }

    /**
     * Returns the totals of the last minutes, with only the last
     * {@code listed} of them in {@code buckets} ({@code tail} is then
     * {@code true}): what a live page that has the older minutes needs.
     *
     * @param count how many minutes the totals cover (1 to {@link #MINUTES})
     * @param listed how many of the last minutes go in the list
     * @return the metrics
     */
    public synchronized JsonObject metrics(int count, int listed) {
        int range = Math.max(1, Math.min(MINUTES, count));
        long now = System.currentTimeMillis() / 60_000;
        long firstListed = now - Math.max(1, Math.min(range, listed)) + 1;
        JsonArray list = new JsonArray();
        int[] classes = new int[6];
        long total = 0;
        long sumMillis = 0;
        long bytesIn = 0;
        long bytesOut = 0;
        Map<String, Integer> apps = new TreeMap<>();
        int[] protocols = new int[4];
        for (long minute = now - range + 1; minute <= now; minute++) {
            Minute bucket = minutes[(int) Math.floorMod(minute, (long) MINUTES)];
            boolean has = bucket.minute == minute;
            if (minute >= firstListed) {
                list.add(bucketJson(minute, bucket, has));
            }
            if (has) {
                total += bucket.count;
                sumMillis += bucket.sumMillis;
                bytesIn += bucket.bytesIn;
                bytesOut += bucket.bytesOut;
                for (int c = 0; c <= 5; c++) {
                    classes[c] += bucket.statusClass[c];
                }
                for (int p = 0; p < protocols.length; p++) {
                    protocols[p] += bucket.protocols[p];
                }
                bucket.apps.forEach((name, n) -> apps.merge(name, n, Integer::sum));
            }
        }
        JsonObject totals = new JsonObject();
        totals.addProperty("count", total);
        totals.addProperty("none", classes[0]);
        for (int c = 1; c <= 5; c++) {
            totals.addProperty("s" + c + "xx", classes[c]);
        }
        totals.addProperty("avg_ms", total > 0 ? sumMillis / total : 0);
        totals.addProperty("bytes_in", bytesIn);
        totals.addProperty("bytes_out", bytesOut);
        totals.addProperty("http1", protocols[1]);
        totals.addProperty("http2", protocols[2]);
        totals.addProperty("http3", protocols[3]);
        JsonObject appTotals = new JsonObject();
        apps.forEach(appTotals::addProperty);
        JsonObject json = new JsonObject();
        json.addProperty("minutes", range);
        json.addProperty("tail", list.size() < range);
        json.addProperty("now", System.currentTimeMillis());
        json.add("buckets", list);
        json.add("totals", totals);
        json.add("apps", appTotals);
        return json;
    }

    /**
     * Slot of a protocol in {@code Minute.protocols}: HTTP/1.0 and HTTP/1.1
     * together, HTTP/2, HTTP/3, or not known.
     */
    static int protocolIndex(String protocol) {
        if (protocol == null) {
            return 0;
        }
        if (protocol.startsWith("HTTP/1")) {
            return 1;
        }
        if (protocol.startsWith("HTTP/2")) {
            return 2;
        }
        return protocol.startsWith("HTTP/3") ? 3 : 0;
    }

    private static JsonObject bucketJson(long minute, Minute bucket, boolean has) {
        JsonObject item = new JsonObject();
        item.addProperty("t", minute * 60_000);
        item.addProperty("count", has ? bucket.count : 0);
        item.addProperty("none", has ? bucket.statusClass[0] : 0);
        for (int c = 1; c <= 5; c++) {
            item.addProperty("s" + c + "xx", has ? bucket.statusClass[c] : 0);
        }
        item.addProperty("avg_ms", has && bucket.count > 0 ? bucket.sumMillis / bucket.count : 0);
        item.addProperty("p95_ms", has ? percentile(bucket, 0.95) : 0);
        item.addProperty("max_ms", has ? bucket.maxMillis : 0);
        item.addProperty("bytes_in", has ? bucket.bytesIn : 0);
        item.addProperty("bytes_out", has ? bucket.bytesOut : 0);
        item.addProperty("websockets", has ? bucket.websockets : 0);
        item.addProperty("http1", has ? bucket.protocols[1] : 0);
        item.addProperty("http2", has ? bucket.protocols[2] : 0);
        item.addProperty("http3", has ? bucket.protocols[3] : 0);
        return item;
    }

    private static long percentile(Minute bucket, double fraction) {
        int n = Math.min(bucket.seen, LATENCY_SAMPLES);
        if (n == 0) {
            return 0;
        }
        int[] sorted = Arrays.copyOf(bucket.samples, n);
        Arrays.sort(sorted);
        return sorted[Math.min(n - 1, (int) Math.ceil(fraction * n) - 1)];
    }

    /**
     * Returns a page of the requests, newest first.
     *
     * @param page page number, from 1
     * @param size requests per page (1 to 200)
     * @param query text searched in the path, host, client, app, backend and
     * error, or {@code null}
     * @param status {@code 1xx} to {@code 5xx}, {@code none} (no response),
     * {@code error}, or {@code null} for all
     * @param app app name, or {@code null}
     * @param method HTTP method, or {@code null}
     * @return the page, with the total that matched
     */
    public synchronized JsonObject requests(int page, int size, String query, String status, String app, String method) {
        return requests(page, size, query, status, app, method, null);
    }

    /**
     * Returns a page of the requests, newest first, filtered also by protocol.
     *
     * @param page page number, from 1
     * @param size requests per page
     * @param query text in the path, host, client IP, app, backend, error or
     * method, or {@code null}
     * @param status {@code 2xx}... , {@code none}, {@code error}, or {@code null}
     * @param app app name, or {@code null}
     * @param method HTTP method, or {@code null}
     * @param protocol {@code HTTP/1.1}, {@code HTTP/2}, {@code websocket},
     * {@code https}, {@code http}, or {@code null}
     * @return the page, with the total that matched
     */
    public synchronized JsonObject requests(int page, int size, String query, String status, String app, String method, String protocol) {
        int perPage = Math.max(1, Math.min(200, size));
        int from = (Math.max(1, page) - 1) * perPage;
        String needle = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        JsonArray items = new JsonArray();
        TreeSet<String> appNames = new TreeSet<>();
        TreeSet<String> methods = new TreeSet<>();
        TreeSet<String> protocols = new TreeSet<>();
        int matched = 0;
        for (JsonObject item : requests) {
            String itemApp = text(item, "app");
            String itemMethod = text(item, "method");
            if (itemApp != null) {
                appNames.add(itemApp);
            }
            if (itemMethod != null) {
                methods.add(itemMethod);
            }
            String itemProtocol = text(item, "protocol");
            if (itemProtocol != null) {
                protocols.add(itemProtocol);
            }
            if (!matches(item, needle, status, app, method) || !protocolMatches(item, protocol)) {
                continue;
            }
            if (matched >= from && items.size() < perPage) {
                items.add(item);
            }
            matched++;
        }
        JsonObject json = new JsonObject();
        json.addProperty("page", Math.max(1, page));
        json.addProperty("size", perPage);
        json.addProperty("total", matched);
        json.addProperty("kept", requests.size());
        json.addProperty("capacity", capacity);
        json.add("items", items);
        JsonArray appList = new JsonArray();
        appNames.forEach(appList::add);
        json.add("apps", appList);
        JsonArray methodList = new JsonArray();
        methods.forEach(methodList::add);
        json.add("methods", methodList);
        JsonArray protocolList = new JsonArray();
        protocols.forEach(protocolList::add);
        json.add("protocols", protocolList);
        return json;
    }

    private static boolean protocolMatches(JsonObject item, String protocol) {
        if (protocol == null || protocol.isBlank()) {
            return true;
        }
        boolean websocket = item.has("websocket") && !item.get("websocket").isJsonNull() && item.get("websocket").getAsBoolean();
        boolean tls = item.has("tls") && !item.get("tls").isJsonNull() && item.get("tls").getAsBoolean();
        switch (protocol) {
            case "websocket":
                return websocket;
            case "https":
                return tls;
            case "http":
                return !tls;
            default:
                return protocol.equalsIgnoreCase(text(item, "protocol"));
        }
    }

    private static boolean matches(JsonObject item, String needle, String status, String app, String method) {
        if (app != null && !app.isBlank() && !app.equals(text(item, "app"))) {
            return false;
        }
        if (method != null && !method.isBlank() && !method.equalsIgnoreCase(text(item, "method"))) {
            return false;
        }
        if (status != null && !status.isBlank()) {
            int code = (int) number(item, "status", 0);
            switch (status) {
                case "none":
                    if (code >= 100 && code < 600) {
                        return false;
                    }
                    break;
                case "error":
                    if (text(item, "error") == null) {
                        return false;
                    }
                    break;
                default:
                    if (status.length() != 3 || !status.endsWith("xx") || code / 100 != status.charAt(0) - '0') {
                        return false;
                    }
            }
        }
        if (needle != null) {
            for (String key : new String[]{"target", "host", "client_ip", "app", "backend", "error", "method"}) {
                String value = text(item, key);
                if (value != null && value.toLowerCase(Locale.ROOT).contains(needle)) {
                    return true;
                }
            }
            return String.valueOf(number(item, "status", 0)).equals(needle);
        }
        return true;
    }

    private static String text(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static long number(JsonObject json, String key, long fallback) {
        JsonElement value = json.get(key);
        try {
            return value == null || value.isJsonNull() ? fallback : value.getAsLong();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
