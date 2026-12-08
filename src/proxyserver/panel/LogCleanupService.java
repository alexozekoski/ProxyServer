package proxyserver.panel;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import github.alexozk.service.Service;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Background service of the Scheduler that deletes the old daily files: the
 * terminal output ({@code console_files.keep_days}, 7 days by default) and the
 * request log ({@code log_files.keep_days}, 30 days by default). A value of
 * {@code 0} keeps them all.
 *
 * It checks every minute and cleans when it starts, when the day changes and
 * when the folder or the days of a kind of files change in the settings. The
 * files are cleaned whether their writing is on or off.
 *
 * @author alexo
 */
public final class LogCleanupService extends Service<Void> {

    /**
     * How often the service checks, in milliseconds.
     */
    public static final long INTERVAL = 60_000;

    private final List<DailyLog> logs;

    private final List<String> lastSettings = new ArrayList<>();

    private LocalDate lastDay;

    private volatile long lastRun = 0;

    private volatile int lastDeleted = 0;

    private volatile long totalDeleted = 0;

    private volatile String lastError = null;

    // cleaning happens under this lock (not the service's own monitor, which its toJson uses)
    private final Object lock = new Object();

    /**
     * Creates the service; call {@link #start()}.
     *
     * @param logs the kinds of daily files to clean
     */
    public LogCleanupService(DailyLog... logs) {
        super("Log cleanup", INTERVAL, false, true);
        this.logs = List.of(logs);
    }

    @Override
    protected void startup() {
        clean();
    }

    @Override
    protected void execute() {
        boolean due;
        synchronized (lock) {
            due = !LocalDate.now().equals(lastDay) || !settings().equals(lastSettings);
        }
        if (due) {
            clean();
        }
    }

    private List<String> settings() {
        List<String> list = new ArrayList<>();
        for (DailyLog log : logs) {
            list.add(log.getFolder() + "|" + log.getKeepDays());
        }
        return list;
    }

    /**
     * Deletes the old files of every kind now.
     */
    public void clean() {
        synchronized (lock) {
            cleanLocked();
        }
    }

    private void cleanLocked() {
        lastDay = LocalDate.now();
        lastSettings.clear();
        lastSettings.addAll(settings());
        int deleted = 0;
        String error = null;
        for (DailyLog log : logs) {
            try {
                List<String> names = log.files().deleteOlder(log.getFolder(), log.getKeepDays());
                if (!names.isEmpty()) {
                    System.out.println("Log cleanup: deleted " + String.join(", ", names) + " (older than " + log.getKeepDays()
                            + " days, in " + log.getFolder() + ")");
                }
                deleted += names.size();
            } catch (IOException | RuntimeException ex) {
                error = log.files().getPrefix() + ": " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
            }
        }
        lastRun = System.currentTimeMillis();
        lastDeleted = deleted;
        totalDeleted += deleted;
        lastError = error;
    }

    /**
     * Returns when it last cleaned and what it deleted, for the panel (not
     * {@code toJson()}, which the Schedulers screen uses for the service).
     *
     * @return {@code {"last_run", "interval", "last_deleted", "total_deleted", "error", "kinds"}}
     */
    public JsonObject state() {
        JsonObject json = new JsonObject();
        json.addProperty("last_run", lastRun);
        json.addProperty("interval", INTERVAL);
        json.addProperty("last_deleted", lastDeleted);
        json.addProperty("total_deleted", totalDeleted);
        json.addProperty("error", lastError);
        JsonArray kinds = new JsonArray();
        for (DailyLog log : logs) {
            JsonObject kind = new JsonObject();
            kind.addProperty("prefix", log.files().getPrefix());
            kind.addProperty("folder", log.getFolder().toString());
            kind.addProperty("keep_days", log.getKeepDays());
            kinds.add(kind);
        }
        json.add("kinds", kinds);
        return json;
    }
}
