package proxyserver.panel;

import com.google.gson.JsonObject;
import github.alexozk.service.Service;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Saves what the program prints on the terminal ({@code System.out} and
 * {@code System.err}) to daily files, on by default:
 *
 * <pre>{@code
 * "console_files": {"enabled": true, "folder": "logs", "keep_days": 7}
 * }</pre>
 *
 * {@link #capture()} puts a copy in front of both streams: everything still
 * goes to the terminal, and each finished line also goes to a queue, with the
 * time ({@code 2026-12-08T19:05:01.123}) and {@code [err]} for the error
 * stream. This {@link Service} of the Scheduler writes the queue to the file
 * of the day ({@code console-2026-12-08.log}) every second, keeps it open,
 * opens the next one when the day changes, and reads the settings again when
 * the settings file changes. The old files are deleted by the
 * {@link LogCleanupService}.
 *
 * @author alexo
 */
public final class ConsoleFileService extends Service<Void> implements DailyLog {

    /**
     * Key of the settings.
     */
    public static final String KEY = "console_files";

    /**
     * Default folder, next to the settings file.
     */
    public static final String DEFAULT_FOLDER = "logs";

    /**
     * Default days the files are kept.
     */
    public static final int DEFAULT_KEEP_DAYS = 7;

    /**
     * Lines waiting to be written, at most; more are dropped (and counted)
     * while the disk cannot keep up.
     */
    public static final int MAX_QUEUED_LINES = 200_000;

    /**
     * Longest line kept; the rest of a longer line is cut.
     */
    public static final int MAX_LINE_LENGTH = 16 * 1024;

    private static final DailyFiles FILES = new DailyFiles("console");

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");

    private final Path configFile;

    private final ConcurrentLinkedQueue<String> queue = new ConcurrentLinkedQueue<>();

    private final AtomicInteger queued = new AtomicInteger();

    private final AtomicLong dropped = new AtomicLong();

    private volatile boolean enabled = true;

    private volatile Path folder;

    private volatile int keepDays = DEFAULT_KEEP_DAYS;

    private volatile String lastError = null;

    private volatile long linesWritten = 0;

    private volatile boolean captured = false;

    private long configModified = -1;

    // the file and the settings change under this lock (not the service's own monitor)
    private final Object lock = new Object();

    // only used on the service thread (and by shutdown, after it stopped)
    private BufferedWriter writer;

    private LocalDate writerDay;

    /**
     * Creates the service for a settings file; call {@link #capture()} and
     * {@link #start()}.
     *
     * @param configFile the settings file of the proxy (it may not exist yet)
     */
    public ConsoleFileService(Path configFile) {
        super("Terminal files", 1000, false, true);
        this.configFile = configFile.toAbsolutePath();
        this.folder = this.configFile.resolveSibling(DEFAULT_FOLDER);
        readSettings();
    }

    /**
     * Puts the copy in front of {@code System.out} and {@code System.err}
     * (once). What was printed before is not in the files.
     */
    public void capture() {
        synchronized (lock) {
            if (captured) {
                return;
            }
            captured = true;
        }
        PrintStream out = System.out;
        PrintStream err = System.err;
        Charset outCharset = out.charset();
        Charset errCharset = err.charset();
        System.setOut(new PrintStream(new Tee(out, outCharset, false), true, outCharset));
        System.setErr(new PrintStream(new Tee(err, errCharset, true), true, errCharset));
    }

    /**
     * Copies a stream to the terminal and its lines to the queue.
     */
    private final class Tee extends OutputStream {

        private final OutputStream terminal;

        private final Charset charset;

        private final boolean error;

        private final ByteArrayOutputStream line = new ByteArrayOutputStream(256);

        Tee(OutputStream terminal, Charset charset, boolean error) {
            this.terminal = terminal;
            this.charset = charset;
            this.error = error;
        }

        @Override
        public synchronized void write(int b) throws IOException {
            terminal.write(b);
            take(b);
        }

        @Override
        public synchronized void write(byte[] bytes, int offset, int length) throws IOException {
            terminal.write(bytes, offset, length);
            for (int i = offset; i < offset + length; i++) {
                take(bytes[i]);
            }
        }

        private void take(int b) {
            if (b == '\n') {
                emit();
            } else if (line.size() < MAX_LINE_LENGTH) {
                line.write(b);
            }
        }

        private void emit() {
            String text = line.toString(charset);
            line.reset();
            if (text.endsWith("\r")) {
                text = text.substring(0, text.length() - 1);
            }
            add((error ? " [err] " : " ") + text);
        }

        @Override
        public synchronized void flush() throws IOException {
            terminal.flush();
        }
    }

    private void add(String text) {
        if (!enabled || isShutdown()) {
            return;
        }
        if (queued.incrementAndGet() > MAX_QUEUED_LINES) {
            queued.decrementAndGet();
            dropped.incrementAndGet();
            return;
        }
        queue.add(LocalDateTime.now().format(TIME) + text);
    }

    @Override
    protected void startup() {
        // nothing to prepare: the first line opens the file
    }

    @Override
    protected void execute() {
        readSettingsIfChanged();
        drain();
    }

    /**
     * Writes the queue to the file of the day.
     */
    private void drain() {
        synchronized (lock) {
            drainLocked();
        }
    }

    private void drainLocked() {
        if (writer != null && !LocalDate.now().equals(writerDay)) {
            closeWriter(); // the day ended: the next line opens the file of the new day
        }
        String text = queue.poll();
        if (text == null) {
            return;
        }
        try {
            if (writer == null) {
                LocalDate today = LocalDate.now();
                Files.createDirectories(folder);
                writer = Files.newBufferedWriter(folder.resolve(FILES.nameOf(today)), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                writerDay = today;
            }
            int count = 0;
            while (text != null) {
                queued.decrementAndGet();
                writer.write(text);
                writer.newLine();
                count++;
                text = queue.poll();
            }
            writer.flush();
            linesWritten += count;
            lastError = null;
        } catch (IOException ex) {
            // never printed: it would come back here as a line
            lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            closeWriter();
            while (queue.poll() != null) {
                queued.decrementAndGet();
                dropped.incrementAndGet();
            }
        }
    }

    private void closeWriter() {
        if (writer != null) {
            try {
                writer.close();
            } catch (IOException ex) {
                lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            }
            writer = null;
            writerDay = null;
        }
    }

    // ============================================================ settings

    private void readSettingsIfChanged() {
        try {
            long modified = Files.exists(configFile) ? Files.getLastModifiedTime(configFile).toMillis() : -1;
            if (modified != configModified) {
                readSettings();
            }
        } catch (IOException ex) {
            // the file may be in the middle of a save: keep the settings
        }
    }

    /**
     * Reads {@code console_files} of the settings file again.
     */
    @Override
    public final void readSettings() {
        synchronized (lock) {
            readSettingsLocked();
        }
    }

    private void readSettingsLocked() {
        try {
            configModified = Files.exists(configFile) ? Files.getLastModifiedTime(configFile).toMillis() : -1;
            DailyFiles.Settings settings = DailyFiles.readSettings(configFile, KEY,
                    new DailyFiles.Settings(true, DEFAULT_FOLDER, DEFAULT_KEEP_DAYS, null));
            if (!settings.folder.equals(folder) || !settings.enabled) {
                closeWriter(); // the next line opens the file in the (new) folder
            }
            enabled = settings.enabled;
            folder = settings.folder;
            keepDays = settings.keepDays;
        } catch (IOException | RuntimeException ex) {
            lastError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }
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
     * Returns the settings, the counters and the files, newest first (not
     * {@code toJson()}, which the Schedulers screen uses for the service).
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
        json.addProperty("lines_dropped", dropped.get());
        json.addProperty("error", lastError);
        try {
            json.add("files", FILES.toJson(folder));
        } catch (IOException ex) {
            json.add("files", new com.google.gson.JsonArray());
        }
        return json;
    }

    /**
     * Writes what is left in the queue, closes the file and stops the service.
     * The terminal keeps working.
     */
    @Override
    public void shutdown() {
        super.shutdown();
        synchronized (lock) {
            drainLocked();
            closeWriter();
        }
    }
}
