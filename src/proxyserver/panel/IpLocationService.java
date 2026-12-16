package proxyserver.panel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import github.alexozekoski.http.client.HttpRequest;
import github.alexozekoski.http.util.IpAddress;
import github.alexozk.service.Service;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Finds where the clients of the proxy are (country, city, coordinates,
 * provider) with <a href="https://ipwho.is/">ipwho.is</a>, and keeps the
 * answers in a cache file, so each IP is looked up at most once every
 * {@code max_age_days}:
 *
 * <pre>{@code
 * "ip_locations": {"enabled": true, "folder": "logs", "max_age_days": 7, "daily_limit": 900}
 * }</pre>
 *
 * It is a {@link Service} of the Scheduler, with its single thread. Each
 * request of the proxy offers its client IP ({@link #offer(String)}): a public
 * IP that is not in the cache, or whose entry is older than
 * {@code max_age_days}, waits in a queue. The main loop (every second) looks
 * up the first IP of the queue, one at a time and at most {@code daily_limit}
 * a day (the free ipwho.is takes 1,000 a day from one server), and appends
 * the answer to {@code ip-locations.jsonl} in the folder (relative to the
 * settings file): one JSON object per line with the IP, {@code time} (when it
 * was looked up, in milliseconds since 1970), its {@code date} and the
 * location. The file is read when the service starts (the last line of an IP
 * wins) and written again without the replaced lines when they pile up.
 * Private, loopback and reserved addresses are never sent.
 *
 * @author alexo
 */
public final class IpLocationService extends Service<Void> {

    /**
     * Key of the settings.
     */
    public static final String KEY = "ip_locations";

    /**
     * Name of the cache file.
     */
    public static final String FILE_NAME = "ip-locations.jsonl";

    /**
     * Address of the lookup; the IP goes at the end.
     */
    public static final String API_URL = "https://ipwho.is/";

    /**
     * Default folder, next to the settings file.
     */
    public static final String DEFAULT_FOLDER = "logs";

    /**
     * Default days an answer is used before the IP is looked up again.
     */
    public static final int DEFAULT_MAX_AGE_DAYS = 7;

    /**
     * Default lookups a day (below the 1,000 of the free ipwho.is).
     */
    public static final int DEFAULT_DAILY_LIMIT = 900;

    /**
     * Most IPs waiting to be looked up; more are left for a later request.
     */
    static final int MAX_QUEUE = 10_000;

    /**
     * Wait after a failed lookup (no answer, or an error of the service).
     */
    static final long PAUSE_AFTER_ERROR = 10 * 60 * 1000;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private final Path configFile;

    private final Map<String, JsonObject> cache = new ConcurrentHashMap<>();

    private final LinkedHashSet<String> queue = new LinkedHashSet<>();

    private volatile boolean enabled = true;

    private volatile Path folder;

    private volatile int maxAgeDays = DEFAULT_MAX_AGE_DAYS;

    private volatile int dailyLimit = DEFAULT_DAILY_LIMIT;

    private volatile String lastError = null;

    private volatile long pausedUntil = 0;

    private volatile long totalLookups = 0;

    private volatile long totalFailures = 0;

    private volatile int lookupsToday = 0;

    private volatile boolean loaded = false;

    private LocalDate day = LocalDate.now();

    private long configModified = -1;

    // only used on the service thread
    private Path loadedFile;

    private int linesInFile = 0;

    /**
     * Creates the service for a settings file; call {@link #start()}.
     *
     * @param configFile the settings file of the proxy
     */
    public IpLocationService(Path configFile) {
        super("IP locations", 1000, false, true);
        this.configFile = configFile.toAbsolutePath();
        this.folder = this.configFile.resolveSibling(DEFAULT_FOLDER);
        readSettings();
    }

    @Override
    protected void startup() {
        load();
    }

    @Override
    protected void execute() {
        readSettingsIfChanged();
        if (!folder.resolve(FILE_NAME).equals(loadedFile)) {
            load(); // the folder changed: the cache of the new one
        }
        LocalDate today = LocalDate.now();
        if (!today.equals(day)) {
            day = today;
            lookupsToday = 0;
        }
        if (!enabled || System.currentTimeMillis() < pausedUntil || (dailyLimit > 0 && lookupsToday >= dailyLimit)) {
            return;
        }
        String ip = next();
        if (ip == null) {
            compactIfNeeded();
            return;
        }
        if (isFresh(cache.get(ip))) {
            return; // looked up while it waited
        }
        lookup(ip);
    }

    // ============================================================ queue

    /**
     * Puts the IP of a request in the queue when its location is not known
     * (or is older than {@code max_age_days}); does nothing for private and
     * reserved addresses, or when the service is off. Cheap enough for every
     * request.
     *
     * @param ip the client IP
     * @return {@code true} if it was added to the queue
     */
    public boolean offer(String ip) {
        if (!enabled || isShutdown() || ip == null) {
            return false;
        }
        String normal = IpAddress.normalize(ip);
        if (normal == null || isFresh(cache.get(normal)) || !isPublic(normal)) {
            return false;
        }
        synchronized (queue) {
            return queue.size() < MAX_QUEUE && queue.add(normal);
        }
    }

    private String next() {
        synchronized (queue) {
            Iterator<String> it = queue.iterator();
            if (!it.hasNext()) {
                return null;
            }
            String ip = it.next();
            it.remove();
            return ip;
        }
    }

    private boolean isQueued(String ip) {
        synchronized (queue) {
            return queue.contains(ip);
        }
    }

    private boolean isFresh(JsonObject entry) {
        if (entry == null || !entry.has("time")) {
            return false;
        }
        long age = System.currentTimeMillis() - entry.get("time").getAsLong();
        return age < maxAgeDays * 24L * 60 * 60 * 1000;
    }

    /**
     * Returns {@code true} for an address on the internet: not private,
     * loopback, link-local, multicast, carrier-grade NAT ({@code 100.64.0.0/10})
     * or unique local IPv6 ({@code fc00::/7}).
     *
     * @param ip an IP literal
     * @return {@code true} if it can be looked up
     */
    public static boolean isPublic(String ip) {
        byte[] address = IpAddress.parse(ip);
        if (address == null) {
            return false;
        }
        try {
            InetAddress inet = InetAddress.getByAddress(address);
            if (inet.isAnyLocalAddress() || inet.isLoopbackAddress() || inet.isLinkLocalAddress() || inet.isSiteLocalAddress()
                    || inet.isMulticastAddress()) {
                return false;
            }
        } catch (UnknownHostException ex) {
            return false;
        }
        if (address.length == 4) {
            int a = address[0] & 0xff;
            int b = address[1] & 0xff;
            return a != 0 && !(a == 100 && b >= 64 && b <= 127) && a < 224;
        }
        return (address[0] & 0xfe) != 0xfc;
    }

    // ============================================================ lookup

    private void lookup(String ip) {
        lookupsToday++;
        totalLookups++;
        HttpRequest request = new HttpRequest(API_URL + ip);
        request.setConnectTimeout(10_000);
        request.setReadTimeout(10_000);
        request.addHeaderJsonContentType();
        request.setUserAgent("Star ProxyServer");
        JsonElement answer = request.connectAsJson();
        JsonObject entry = answer != null && answer.isJsonObject() ? entryOf(ip, answer.getAsJsonObject()) : null;
        if (entry == null) {
            // no answer, or not one about the IP (a limit, a server error): try it again later
            totalFailures++;
            int code = request.getResponseCode();
            lastError = code > 0 ? "ipwho.is answered " + code
                    : "ipwho.is did not answer" + (request.getError() != null ? ": " + request.getError().getMessage() : "");
            if (answer != null && answer.isJsonObject() && answer.getAsJsonObject().has("message")) {
                lastError += ": " + answer.getAsJsonObject().get("message").getAsString();
            }
            pausedUntil = System.currentTimeMillis() + PAUSE_AFTER_ERROR;
            synchronized (queue) {
                if (queue.size() < MAX_QUEUE) {
                    queue.add(ip); // at the end: the others are not held back by this one
                }
            }
            return;
        }
        lastError = null;
        save(entry);
    }

    /**
     * Turns an answer of ipwho.is into a line of the cache, or {@code null}
     * when the answer is not about the IP (a limit or an error of the
     * service, tried again later). A refused IP ({@code "success": false},
     * for example a reserved range) is kept too, so it is not asked again
     * before {@code max_age_days}.
     */
    static JsonObject entryOf(String ip, JsonObject data) {
        JsonElement success = data.get("success");
        if (success == null || !success.isJsonPrimitive()) {
            return null;
        }
        long now = System.currentTimeMillis();
        JsonObject entry = new JsonObject();
        entry.addProperty("ip", ip);
        entry.addProperty("time", now);
        entry.addProperty("date", OffsetDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(DATE));
        if (!success.getAsBoolean()) {
            String message = text(data, "message");
            if (message == null || message.toLowerCase().contains("limit")) {
                return null; // "You've hit the limit": not an answer about the IP
            }
            entry.addProperty("success", false);
            entry.addProperty("message", message);
            return entry;
        }
        entry.addProperty("success", true);
        copy(data, entry, "type", "continent", "continent_code", "country", "country_code", "region", "region_code", "city", "postal");
        if (data.has("latitude") && data.get("latitude").isJsonPrimitive()) {
            entry.addProperty("latitude", data.get("latitude").getAsDouble());
        }
        if (data.has("longitude") && data.get("longitude").isJsonPrimitive()) {
            entry.addProperty("longitude", data.get("longitude").getAsDouble());
        }
        entry.addProperty("flag", text(data, "flag", "emoji"));
        entry.addProperty("isp", text(data, "connection", "isp"));
        entry.addProperty("org", text(data, "connection", "org"));
        entry.addProperty("domain", text(data, "connection", "domain"));
        String asn = text(data, "connection", "asn");
        if (asn != null) {
            entry.addProperty("asn", asn);
        }
        entry.addProperty("timezone", text(data, "timezone", "id"));
        entry.addProperty("utc", text(data, "timezone", "utc"));
        return entry;
    }

    private static void copy(JsonObject from, JsonObject to, String... keys) {
        for (String key : keys) {
            String value = text(from, key);
            if (value != null) {
                to.addProperty(key, value);
            }
        }
    }

    private static String text(JsonObject json, String... path) {
        JsonElement value = json;
        for (String key : path) {
            if (value == null || !value.isJsonObject()) {
                return null;
            }
            value = value.getAsJsonObject().get(key);
        }
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() ? null : value.getAsString();
    }

    // ============================================================ file

    private Path file() {
        return folder.resolve(FILE_NAME);
    }

    private void load() {
        Path path = file();
        cache.clear();
        linesInFile = 0;
        loadedFile = path;
        try {
            if (Files.isRegularFile(path)) {
                try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.isBlank()) {
                            continue;
                        }
                        linesInFile++;
                        try {
                            JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                            if (entry.has("ip") && entry.has("time")) {
                                cache.put(entry.get("ip").getAsString(), entry);
                            }
                        } catch (RuntimeException ex) {
                            // a broken line (the end of a write cut by a crash): skipped
                        }
                    }
                }
            }
            loaded = true;
        } catch (IOException ex) {
            fail(ex);
        }
    }

    private void save(JsonObject entry) {
        cache.put(entry.get("ip").getAsString(), entry);
        try {
            Files.createDirectories(folder);
            try (BufferedWriter writer = Files.newBufferedWriter(file(), StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND)) {
                writer.write(entry.toString());
                writer.newLine();
            }
            linesInFile++;
        } catch (IOException ex) {
            fail(ex);
        }
    }

    /**
     * Writes the file again with one line per IP when the replaced lines are
     * more than the kept ones.
     */
    private void compactIfNeeded() {
        if (linesInFile <= cache.size() * 2 + 100) {
            return;
        }
        Path path = file();
        Path temp = path.resolveSibling(FILE_NAME + ".saving");
        try {
            List<JsonObject> entries = new ArrayList<>(cache.values());
            entries.sort((a, b) -> Long.compare(a.get("time").getAsLong(), b.get("time").getAsLong()));
            try (BufferedWriter writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                for (JsonObject entry : entries) {
                    writer.write(entry.toString());
                    writer.newLine();
                }
            }
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            linesInFile = entries.size();
        } catch (IOException ex) {
            fail(ex);
        }
    }

    // ============================================================ settings

    private void readSettingsIfChanged() {
        try {
            long modified = Files.getLastModifiedTime(configFile).toMillis();
            if (modified != configModified) {
                readSettings();
            }
        } catch (IOException ex) {
            // the file may be in the middle of a save, or not exist yet: keep the settings
        }
    }

    /**
     * Reads {@code ip_locations} of the settings file again.
     */
    public synchronized void readSettings() {
        try {
            configModified = Files.exists(configFile) ? Files.getLastModifiedTime(configFile).toMillis() : -1;
            DailyFiles.Settings settings = DailyFiles.readSettings(configFile, KEY,
                    new DailyFiles.Settings(true, DEFAULT_FOLDER, 0, null));
            int age = DEFAULT_MAX_AGE_DAYS;
            int limit = DEFAULT_DAILY_LIMIT;
            if (Files.isRegularFile(configFile)) {
                JsonElement section = PanelConfig.readFile(configFile).get(KEY);
                if (section != null && section.isJsonObject()) {
                    JsonObject json = section.getAsJsonObject();
                    if (json.has("max_age_days") && !json.get("max_age_days").isJsonNull()) {
                        age = Math.max(1, json.get("max_age_days").getAsInt());
                    }
                    if (json.has("daily_limit") && !json.get("daily_limit").isJsonNull()) {
                        limit = Math.max(0, json.get("daily_limit").getAsInt());
                    }
                }
            }
            enabled = settings.enabled;
            folder = settings.folder;
            maxAgeDays = age;
            dailyLimit = limit;
            if (!enabled) {
                synchronized (queue) {
                    queue.clear();
                }
            }
        } catch (IOException | RuntimeException ex) {
            fail(ex);
        }
    }

    private void fail(Exception ex) {
        lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
    }

    // ============================================================ panel

    /**
     * Returns the cached location of an IP, without asking for it.
     *
     * @param ip the IP
     * @return the line of the cache, or {@code null}
     */
    public JsonObject cached(String ip) {
        String normal = IpAddress.normalize(ip);
        return normal == null ? null : cache.get(normal);
    }

    /**
     * Returns what is known of an IP, for the panel, and puts it in the
     * queue when its location is missing or old: {@code status} is
     * {@code found} (with {@code location}, which may be old while a new
     * lookup waits), {@code pending}, {@code private}, {@code invalid},
     * {@code off} or {@code unknown}.
     *
     * @param ip the IP
     * @return the answer
     */
    public JsonObject location(String ip) {
        JsonObject json = new JsonObject();
        String normal = IpAddress.normalize(ip);
        json.addProperty("ip", normal != null ? normal : ip);
        if (normal == null) {
            json.addProperty("status", "invalid");
            return json;
        }
        if (!isPublic(normal)) {
            json.addProperty("status", "private");
            return json;
        }
        JsonObject entry = cache.get(normal);
        boolean fresh = isFresh(entry);
        if (!fresh) {
            offer(normal);
        }
        if (entry != null) {
            json.addProperty("status", "found");
            json.addProperty("stale", !fresh);
            json.add("location", entry);
        } else if (!enabled) {
            json.addProperty("status", "off");
        } else {
            json.addProperty("status", isQueued(normal) ? "pending" : "unknown");
        }
        json.addProperty("queued", queueSize());
        json.addProperty("paused_until", pausedUntil > System.currentTimeMillis() ? pausedUntil : 0);
        json.addProperty("error", lastError);
        return json;
    }

    private int queueSize() {
        synchronized (queue) {
            return queue.size();
        }
    }

    /**
     * Returns the settings and the counts, for the panel.
     *
     * @return the state
     */
    public JsonObject state() {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("file", file().toString());
        json.addProperty("max_age_days", maxAgeDays);
        json.addProperty("daily_limit", dailyLimit);
        json.addProperty("loaded", loaded);
        json.addProperty("entries", cache.size());
        json.addProperty("queued", queueSize());
        json.addProperty("lookups_today", lookupsToday);
        json.addProperty("total_lookups", totalLookups);
        json.addProperty("total_failures", totalFailures);
        json.addProperty("paused_until", pausedUntil > System.currentTimeMillis() ? pausedUntil : 0);
        json.addProperty("error", lastError);
        return json;
    }
}
