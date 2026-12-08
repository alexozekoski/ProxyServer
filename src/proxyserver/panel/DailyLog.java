package proxyserver.panel;

import com.google.gson.JsonObject;
import java.nio.file.Path;

/**
 * A kind of daily files the panel shows and the {@link LogCleanupService}
 * cleans: the request log ({@link LogFileService}) and the terminal output
 * ({@link ConsoleFileService}).
 *
 * @author alexo
 */
public interface DailyLog {

    /**
     * Returns the names and days of the files.
     *
     * @return the files
     */
    DailyFiles files();

    /**
     * Returns the folder of the files (absolute).
     *
     * @return the folder
     */
    Path getFolder();

    /**
     * Returns the days the files are kept (0 = all).
     *
     * @return days
     */
    int getKeepDays();

    /**
     * Reads the settings again from the settings file.
     */
    void readSettings();

    /**
     * Returns the settings, the counters and the files, for the panel.
     *
     * @return the state
     */
    JsonObject state();

    /**
     * Returns a file of the folder by name, or {@code null}.
     *
     * @param name the file name
     * @return the file, or {@code null}
     */
    default Path file(String name) {
        return files().file(getFolder(), name);
    }
}
