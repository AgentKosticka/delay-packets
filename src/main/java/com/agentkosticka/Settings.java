package com.agentkosticka;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class Settings {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    enum Mode { HOLD, TOGGLE }

    boolean showClone = true;
    boolean chatFeedback = true;
    Mode delayOutgoing = Mode.HOLD;
    Mode delayIncoming = Mode.HOLD;
    Mode delayBU = Mode.TOGGLE;
    Mode delayEU = Mode.TOGGLE;

    static Settings load(Path file) {
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                Settings result = JSON.fromJson(reader, Settings.class);
                if (result != null) {
                    if (result.delayOutgoing == null) result.delayOutgoing = Mode.HOLD;
                    if (result.delayIncoming == null) result.delayIncoming = Mode.HOLD;
                    if (result.delayBU == null) result.delayBU = Mode.TOGGLE;
                    if (result.delayEU == null) result.delayEU = Mode.TOGGLE;
                    return result;
                }
            } catch (IOException | JsonParseException ex) {
                LoggerFactory.getLogger("packet-delay").warn("Cannot read {}. Using defaults.", file, ex);
            }
        }
        return new Settings();
    }

    void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "dp-data-", ".tmp");
            try {
                Files.writeString(temp, JSON.toJson(this));
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException ex) {
            LoggerFactory.getLogger("packet-delay").error("Could not save {}", file, ex);
        }
    }
}
