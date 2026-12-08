package proxyserver.panel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A folder of daily files named {@code <prefix>-<yyyy-MM-dd>.log}: the request
 * log ({@code access-}) and the terminal output ({@code console-}). Lists
 * them, finds one by name (never outside the folder), reads a page of lines,
 * and deletes the old ones.
 *
 * @author alexo
 */
public final class DailyFiles {

    private final String prefix;

    private final Pattern pattern;

    /**
     * Creates the view of the daily files with a prefix.
     *
     * @param prefix {@code access} or {@code console}
     */
    public DailyFiles(String prefix) {
        this.prefix = prefix;
        this.pattern = Pattern.compile(Pattern.quote(prefix) + "-(\\d{4}-\\d{2}-\\d{2})\\.log");
    }

    /**
     * Returns the prefix of the names.
     *
     * @return the prefix
     */
    public String getPrefix() {
        return prefix;
    }

    /**
     * Returns the name of the file of a day.
     *
     * @param day the day
     * @return {@code <prefix>-<day>.log}
     */
    public String nameOf(LocalDate day) {
        return prefix + "-" + day + ".log";
    }

    /**
     * Returns the day of a file name, or {@code null} when it is not one of
     * these files.
     *
     * @param name a file name
     * @return the day, or {@code null}
     */
    public LocalDate dayOf(String name) {
        Matcher matcher = name == null ? null : pattern.matcher(name);
        if (matcher == null || !matcher.matches()) {
            return null;
        }
        try {
            return LocalDate.parse(matcher.group(1));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /**
     * Returns the files of a folder, newest first.
     *
     * @param folder the folder
     * @return the files (empty when the folder does not exist)
     * @throws IOException if the folder cannot be read
     */
    public List<Path> list(Path folder) throws IOException {
        List<Path> list = new ArrayList<>();
        if (folder == null || !Files.isDirectory(folder)) {
            return list;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, prefix + "-*.log")) {
            for (Path file : stream) {
                if (dayOf(file.getFileName().toString()) != null) {
                    list.add(file);
                }
            }
        }
        list.sort((a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString()));
        return list;
    }

    /**
     * Returns the files of a folder as JSON for the panel:
     * {@code [{"name", "size", "modified", "current"}]}, newest first.
     *
     * @param folder the folder
     * @return the list
     * @throws IOException if the folder cannot be read
     */
    public JsonArray toJson(Path folder) throws IOException {
        JsonArray files = new JsonArray();
        String today = nameOf(LocalDate.now());
        for (Path file : list(folder)) {
            JsonObject item = new JsonObject();
            item.addProperty("name", file.getFileName().toString());
            try {
                item.addProperty("size", Files.size(file));
                item.addProperty("modified", Files.getLastModifiedTime(file).toMillis());
            } catch (IOException ex) {
                item.addProperty("size", 0);
            }
            item.addProperty("current", file.getFileName().toString().equals(today));
            files.add(item);
        }
        return files;
    }

    /**
     * Returns a file of the folder by name, or {@code null} when the name is
     * not one of these files or it does not exist.
     *
     * @param folder the folder
     * @param name the file name
     * @return the file, or {@code null}
     */
    public Path file(Path folder, String name) {
        if (folder == null || dayOf(name) == null) {
            return null;
        }
        Path base = folder.toAbsolutePath().normalize();
        Path file = base.resolve(name).normalize();
        return base.equals(file.getParent()) && Files.isRegularFile(file) ? file : null;
    }

    /**
     * Deletes the files older than {@code keepDays} days: with 7, today and the
     * 6 days before stay.
     *
     * @param folder the folder
     * @param keepDays days kept; 0 or less keeps them all
     * @return the names of the files deleted
     * @throws IOException if the folder cannot be read or a file deleted
     */
    public List<String> deleteOlder(Path folder, int keepDays) throws IOException {
        List<String> deleted = new ArrayList<>();
        if (keepDays <= 0) {
            return deleted;
        }
        LocalDate oldest = LocalDate.now().minusDays(keepDays - 1L);
        for (Path file : list(folder)) {
            LocalDate day = dayOf(file.getFileName().toString());
            if (day != null && day.isBefore(oldest) && Files.deleteIfExists(file)) {
                deleted.add(file.getFileName().toString());
            }
        }
        return deleted;
    }

    /**
     * Returns a page of the lines of a file, newest page first (page 1 is the
     * end of the file); the lines of a page are in file order.
     *
     * @param file the file
     * @param page page number, from 1
     * @param size lines per page
     * @param query text the lines must contain, or {@code null}
     * @return {@code {"name", "page", "size", "total", "pages", "lines"}}
     * @throws IOException if the file cannot be read
     */
    public static JsonObject lines(Path file, int page, int size, String query) throws IOException {
        int perPage = Math.max(1, Math.min(1000, size));
        String needle = query == null || query.isBlank() ? null : query.trim();
        List<String> all = new ArrayList<>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (needle == null || line.contains(needle)) {
                    all.add(line);
                }
            }
        }
        int total = all.size();
        int pages = Math.max(1, (total + perPage - 1) / perPage);
        int current = Math.max(1, Math.min(page, pages));
        int end = total - (current - 1) * perPage;
        int start = Math.max(0, end - perPage);
        JsonArray lines = new JsonArray();
        for (int i = start; i < end; i++) {
            lines.add(all.get(i));
        }
        JsonObject json = new JsonObject();
        json.addProperty("name", file.getFileName().toString());
        json.addProperty("page", current);
        json.addProperty("size", perPage);
        json.addProperty("total", total);
        json.addProperty("pages", pages);
        json.add("lines", lines);
        return json;
    }

    /**
     * Reads a section of daily files from the settings file:
     * {@code {"enabled", "folder", "keep_days"}}, with defaults for what is
     * missing. The folder is relative to the settings file.
     *
     * @param configFile the settings file (it may not exist)
     * @param key the key of the section ({@code log_files}, {@code console_files})
     * @param defaults the values without the file or the key
     * @return the settings
     * @throws IOException if the file exists but cannot be read
     */
    public static Settings readSettings(Path configFile, String key, Settings defaults) throws IOException {
        boolean enabled = defaults.enabled;
        String folder = defaults.folderName;
        int keepDays = defaults.keepDays;
        if (Files.isRegularFile(configFile)) {
            JsonElement section = PanelConfig.readFile(configFile).get(key);
            if (section != null && section.isJsonObject()) {
                JsonObject json = section.getAsJsonObject();
                if (json.has("enabled") && !json.get("enabled").isJsonNull()) {
                    enabled = json.get("enabled").getAsBoolean();
                }
                if (json.has("folder") && !json.get("folder").isJsonNull() && !json.get("folder").getAsString().isBlank()) {
                    folder = json.get("folder").getAsString().trim();
                }
                if (json.has("keep_days") && !json.get("keep_days").isJsonNull()) {
                    keepDays = Math.max(0, json.get("keep_days").getAsInt());
                }
            }
        }
        return new Settings(enabled, folder, keepDays, configFile.toAbsolutePath().resolveSibling(folder).normalize());
    }

    /**
     * Settings of a kind of daily files.
     */
    public static final class Settings {

        /**
         * Whether the files are written.
         */
        public final boolean enabled;

        /**
         * The folder as written in the settings.
         */
        public final String folderName;

        /**
         * Days the files are kept (0 = all).
         */
        public final int keepDays;

        /**
         * The folder, absolute ({@code null} for defaults).
         */
        public final Path folder;

        /**
         * Creates the settings.
         *
         * @param enabled whether the files are written
         * @param folderName the folder as written
         * @param keepDays days kept
         * @param folder the folder, absolute
         */
        public Settings(boolean enabled, String folderName, int keepDays, Path folder) {
            this.enabled = enabled;
            this.folderName = folderName;
            this.keepDays = keepDays;
            this.folder = folder;
        }
    }
}
