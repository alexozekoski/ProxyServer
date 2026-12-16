package proxyserver.panel;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import github.alexozekoski.http.proxyio.ProxyConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;

/**
 * The settings file as the panel sees it: without the admin user and
 * password, and with every other password replaced by {@link #MASK}. A save
 * puts back what the panel never saw (the admin user and password, and each
 * password still equal to {@link #MASK}), checks the settings and replaces
 * the file in one step.
 *
 * @author alexo
 */
public final class PanelConfig {

    /**
     * What the panel shows in place of a password.
     */
    public static final String MASK = "********";

    private final Path file;

    /**
     * Creates the view of a settings file.
     *
     * @param file the settings file
     */
    public PanelConfig(Path file) {
        this.file = file.toAbsolutePath();
    }

    /**
     * Returns the settings file.
     *
     * @return the path
     */
    public Path getFile() {
        return file;
    }

    /**
     * Returns {@code true} if the settings file exists (it does not while the
     * program runs only the panel).
     *
     * @return {@code true} if it exists
     */
    public boolean exists() {
        return Files.isRegularFile(file);
    }

    /**
     * Settings to start from when there is no file yet: one app to port 3000
     * and the panel on {@code painel.*}, with the admin user and password to
     * fill in (the only time the panel shows them).
     *
     * @return the settings
     */
    public static JsonObject starter() {
        return JsonParser.parseString("{"
                + "\"port\": 8080,"
                + "\"apps\": [{\"name\": \"app\", \"path\": \"/\", \"backends\": [{\"host\": \"127.0.0.1\", \"port\": 3000}],"
                + " \"balancer\": \"least_connections\"}],"
                + "\"watch_config\": true,"
                + "\"admin\": {\"host\": \"painel\", \"username\": \"admin\", \"password\": \"\", \"allow\": [\"127.0.0.1\", \"::1\"]}"
                + "}").getAsJsonObject();
    }

    /**
     * Reads a settings file.
     *
     * @param file the file
     * @return the JSON object
     * @throws IOException if it cannot be read or is not a JSON object
     */
    public static JsonObject readFile(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        JsonElement json;
        try {
            json = JsonParser.parseString(text);
        } catch (RuntimeException ex) {
            throw new IOException("Invalid JSON in " + file + ": " + ex.getMessage(), ex);
        }
        if (!json.isJsonObject()) {
            throw new IOException("The settings in " + file + " must be a JSON object");
        }
        return json.getAsJsonObject();
    }

    /**
     * Returns the settings without the admin user and password and with the
     * other passwords masked.
     *
     * @return the settings for the panel
     * @throws IOException if the file cannot be read
     */
    public JsonObject read() throws IOException {
        if (!exists()) {
            return starter();
        }
        JsonObject json = readFile(file).deepCopy();
        JsonElement admin = json.get("admin");
        if (admin != null && admin.isJsonObject()) {
            admin.getAsJsonObject().remove("username");
            admin.getAsJsonObject().remove("password");
        }
        mask(json);
        return json;
    }

    private static void mask(JsonElement element) {
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                JsonElement value = entry.getValue();
                if (isSecret(entry.getKey()) && value.isJsonPrimitive()) {
                    entry.setValue(new com.google.gson.JsonPrimitive(MASK));
                } else {
                    mask(value);
                }
            }
        } else if (element.isJsonArray()) {
            element.getAsJsonArray().forEach(PanelConfig::mask);
        }
    }

    private static boolean isSecret(String key) {
        String name = key.toLowerCase(Locale.ROOT);
        return name.contains("password") || name.contains("secret") || name.contains("token");
    }

    /**
     * Saves settings edited in the panel: puts back the admin user and
     * password and the masked passwords, checks them with
     * {@link ProxyConfig#fromJson(JsonObject, Path)} (relative folders of the
     * apps are relative to the settings file) and replaces the file.
     *
     * When the file does not exist yet it is created, with the admin user and
     * password typed in the panel.
     *
     * @param edited the settings from the panel
     * @return the settings written
     * @throws IOException if the file cannot be read or written
     * @throws IllegalArgumentException if the settings are invalid, or a
     * masked password has nothing to come back from
     */
    public synchronized JsonObject save(JsonObject edited) throws IOException {
        if (!exists()) {
            return create(edited);
        }
        JsonObject current = readFile(file);
        JsonObject merged = edited.deepCopy();
        // the admin user and password never leave the file
        JsonObject currentAdmin = current.has("admin") && current.get("admin").isJsonObject() ? current.getAsJsonObject("admin") : null;
        if (!merged.has("admin") || !merged.get("admin").isJsonObject()) {
            if (currentAdmin != null) {
                merged.add("admin", new JsonObject());
            }
        }
        if (merged.has("admin") && merged.get("admin").isJsonObject()) {
            JsonObject admin = merged.getAsJsonObject("admin");
            admin.remove("username");
            admin.remove("password");
            if (currentAdmin != null) {
                if (currentAdmin.has("username")) {
                    admin.add("username", currentAdmin.get("username"));
                }
                if (currentAdmin.has("password")) {
                    admin.add("password", currentAdmin.get("password"));
                }
            }
        }
        unmask(merged, current, "");
        write(merged);
        return merged;
    }

    /**
     * Creates the settings file (there was none): the admin user and password
     * come from the panel this time, and both are required.
     */
    private JsonObject create(JsonObject edited) throws IOException {
        JsonObject merged = edited.deepCopy();
        JsonObject admin = merged.has("admin") && merged.get("admin").isJsonObject() ? merged.getAsJsonObject("admin") : null;
        if (admin == null || blank(admin.get("username")) || blank(admin.get("password"))) {
            throw new IllegalArgumentException("Fill in admin.username and admin.password: they are the login of the panel in the new settings file");
        }
        if (MASK.equals(admin.get("password").getAsString())) {
            throw new IllegalArgumentException("Type a password in admin.password");
        }
        Path folder = file.getParent();
        if (folder != null) {
            Files.createDirectories(folder);
        }
        write(merged);
        return merged;
    }

    private static boolean blank(JsonElement value) {
        return value == null || value.isJsonNull() || !value.isJsonPrimitive() || value.getAsString().isBlank();
    }

    private void write(JsonObject merged) throws IOException {
        validateDailyFiles(LogFileService.KEY, merged.get(LogFileService.KEY));
        validateDailyFiles(ConsoleFileService.KEY, merged.get(ConsoleFileService.KEY));
        validateDailyFiles(IpLocationService.KEY, merged.get(IpLocationService.KEY));
        validateIpLocations(merged.get(IpLocationService.KEY));
        ProxyConfig.fromJson(merged, file.toAbsolutePath().getParent()).validate(); // throws IllegalArgumentException
        String text = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(merged) + System.lineSeparator();
        Path temp = file.resolveSibling(file.getFileName() + ".saving");
        Files.writeString(temp, text, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void unmask(JsonElement edited, JsonElement current, String path) {
        if (edited.isJsonObject()) {
            JsonObject object = edited.getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                String key = entry.getKey();
                JsonElement value = entry.getValue();
                JsonElement before = current != null && current.isJsonObject() ? current.getAsJsonObject().get(key) : null;
                if (isSecret(key) && value.isJsonPrimitive() && MASK.equals(value.getAsString())) {
                    if (before == null || before.isJsonNull()) {
                        throw new IllegalArgumentException("Type the value of " + path + key + " again: it is not in the file");
                    }
                    entry.setValue(before);
                } else {
                    unmask(value, before, path + key + ".");
                }
            }
        } else if (edited.isJsonArray()) {
            for (int i = 0; i < edited.getAsJsonArray().size(); i++) {
                JsonElement before = current != null && current.isJsonArray() && i < current.getAsJsonArray().size()
                        ? current.getAsJsonArray().get(i) : null;
                unmask(edited.getAsJsonArray().get(i), before, path + i + ".");
            }
        }
    }

    private static void validateIpLocations(JsonElement section) {
        if (section == null || !section.isJsonObject()) {
            return; // validateDailyFiles already refused a section that is not an object
        }
        JsonObject json = section.getAsJsonObject();
        String key = IpLocationService.KEY;
        try {
            if (json.has("max_age_days") && !json.get("max_age_days").isJsonNull() && json.get("max_age_days").getAsInt() < 1) {
                throw new IllegalArgumentException(key + ".max_age_days must be 1 or more");
            }
            if (json.has("daily_limit") && !json.get("daily_limit").isJsonNull() && json.get("daily_limit").getAsInt() < 0) {
                throw new IllegalArgumentException(key + ".daily_limit must be 0 (no limit) or more");
            }
        } catch (ClassCastException | IllegalStateException | NumberFormatException | UnsupportedOperationException ex) {
            throw new IllegalArgumentException("Invalid " + key + ": " + ex.getMessage(), ex);
        }
    }

    private static void validateDailyFiles(String key, JsonElement section) {
        if (section == null || section.isJsonNull()) {
            return;
        }
        if (!section.isJsonObject()) {
            throw new IllegalArgumentException(key + " must be an object");
        }
        JsonObject json = section.getAsJsonObject();
        try {
            if (json.has("enabled") && !json.get("enabled").isJsonNull()) {
                json.get("enabled").getAsBoolean();
            }
            if (json.has("keep_days") && !json.get("keep_days").isJsonNull() && json.get("keep_days").getAsInt() < 0) {
                throw new IllegalArgumentException(key + ".keep_days must be 0 (keep all) or more");
            }
            if (json.has("folder") && !json.get("folder").isJsonNull()) {
                json.get("folder").getAsString();
            }
        } catch (ClassCastException | IllegalStateException | NumberFormatException | UnsupportedOperationException ex) {
            throw new IllegalArgumentException("Invalid " + key + ": " + ex.getMessage(), ex);
        }
    }
}
