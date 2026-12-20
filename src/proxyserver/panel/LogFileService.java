package proxyserver.panel;

import com.google.gson.JsonObject;
import github.alexozekoski.http.proxyio.ProxyExchange;
import github.alexozk.service.Service;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Writes the requests of the proxy to daily log files, unless
 * {@code log_files.enabled} is {@code false} in the settings file (on by
 * default; the terminal gets no line per request):
 *
 * <pre>{@code
 * "log_files": {"enabled": true, "folder": "logs", "keep_days": 30}
 * }</pre>
 *
 * It is a {@link Service} of the Scheduler: each request becomes a task on its
 * single thread, which appends one line to the file of the day
 * ({@code access-2026-12-08.log}), kept open. The main loop (every 10 seconds)
 * closes the file when the day changes (the next line opens the file of the
 * new day) and reads the settings again when the file changes. The folder is
 * relative to the settings file. The old files are deleted by the
 * {@link LogCleanupService}.
 *
 * @author alexo
 */
public final class LogFileService extends Service<Void> implements DailyLog {

    /**
     * Key of the settings.
     */
    public static final String KEY = "log_files";

    /**
     * Default folder, next to the settings file.
     */
    public static final String DEFAULT_FOLDER = "logs";

    /**
     * Default days the files are kept.
     */
    public static final int DEFAULT_KEEP_DAYS = 30;

    private static final DailyFiles FILES = new DailyFiles("access");

    private final Path configFile;

    private volatile boolean enabled = true;

    private volatile Path folder;

    private volatile int keepDays = DEFAULT_KEEP_DAYS;

    private volatile String lastError = null;

    private volatile long linesWritten = 0;

    private long configModified = -1;

    // only used on the service thread
    private BufferedWriter writer;

    private LocalDate writerDay;

    /**
     * Creates the service for a settings file; call {@link #start()}.
     *
     * @param configFile the settings file of the proxy
     */
    public LogFileService(Path configFile) {
        super("Proxy log files", 10_000, false, true);
        this.configFile = configFile.toAbsolutePath();
        this.folder = this.configFile.resolveSibling(DEFAULT_FOLDER);
        readSettings();
    }

    @Override
    protected void startup() {
        // nothing to prepare: the first line opens the file
    }

    @Override
    protected void execute() {
        readSettingsIfChanged();
        if (writer != null && !LocalDate.now().equals(writerDay)) {
            closeWriter(); // the day ended: the next line opens the file of the new day
        }
        if (writer != null) {
            try {
                writer.flush();
            } catch (IOException ex) {
                fail(ex);
            }
        }
    }

    /**
     * Adds a request to the log, as a task of this service (when enabled).
     *
     * @param exchange the request that ended
     */
    public void log(ProxyExchange exchange) {
        if (!enabled || isShutdown()) {
            return;
        }
        String line = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + " " + exchange;
        execute("Write log line", () -> write(line));
    }

    private void write(String line) {
        if (!enabled) {
            return;
        }
        try {
            LocalDate today = LocalDate.now();
            if (writer == null || !today.equals(writerDay)) {
                closeWriter();
                Files.createDirectories(folder);
                writer = Files.newBufferedWriter(folder.resolve(FILES.nameOf(today)), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                writerDay = today;
            }
            writer.write(line);
            writer.newLine();
            writer.flush();
            linesWritten++;
            lastError = null;
        } catch (IOException ex) {
            fail(ex);
            closeWriter();
        }
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ex) {
                fail(ex);
            }
            writer = null;
            writerDay = null;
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
     * Reads {@code log_files} of the settings file again.
     */
    @Override
    public final synchronized void readSettings() {
        try {
            configModified = Files.exists(configFile) ? Files.getLastModifiedTime(configFile).toMillis() : -1;
            DailyFiles.Settings settings = DailyFiles.readSettings(configFile, KEY,
                    new DailyFiles.Settings(true, DEFAULT_FOLDER, DEFAULT_KEEP_DAYS, null));
            boolean moved = !settings.folder.equals(folder) || settings.enabled != enabled;
            enabled = settings.enabled;
            folder = settings.folder;
            keepDays = settings.keepDays;
            if (moved && isStarted() && !isShutdown()) {
                execute("Apply log settings", this::closeWriter); // reopened in the (new) folder by the next line
            }
        } catch (IOException | RuntimeException ex) {
            fail(ex);
        }
    }

    private void fail(Exception ex) {
        lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
    }

    // ============================================================ panel

    @Override
    public DailyFiles files() {
        return FILES;
    }

    @Override
    public Path getFolder() {
        return folder;
    }

    @Override
    public int getKeepDays() {
        return keepDays;
    }

    /**
     * Returns the settings and the files, newest first (not {@code toJson()},
     * which the Schedulers screen uses for the service itself).
     *
     * @return the state, for the panel
     */
    @Override
    public JsonObject state() {
        JsonObject json = new JsonObject();
        json.addProperty("enabled", enabled);
        json.addProperty("folder", folder.toString());
        json.addProperty("keep_days", keepDays);
        json.addProperty("lines_written", linesWritten);
        json.addProperty("error", lastError);
        try {
            json.add("files", FILES.toJson(folder));
        } catch (IOException ex) {
            fail(ex);
            json.add("files", new com.google.gson.JsonArray());
        }
        return json;
    }

    /**
     * Writes what is pending, closes the file and stops the service.
     */
    @Override
    public void shutdown() {
        try {
            execute("Close log file", () -> {
                closeWriter();
                return null;
            });
        } catch (Exception ignored) {
        }
        super.shutdown();
    }
}
