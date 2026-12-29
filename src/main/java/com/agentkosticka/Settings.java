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
    boolean showPending = true;
    int playerGhostOpacity = 50;
    // Retained for migration from a single server opacity; category settings now own appearance.
    int serverGhostOpacity = 50;
    boolean showServerEntities = true, showServerItems = true, showServerExperience = true,
            showServerBlockGeometry = true, showServerBlockOutlines = true;
    int serverEntitiesOpacity = 50, serverItemsOpacity = 50, serverExperienceOpacity = 50,
            serverBlockGeometryOpacity = 50, serverBlockOutlinesOpacity = 50;

    boolean shown(GhostAppearance.ServerCategory category) {
        return switch (category) {
            case ENTITIES -> showServerEntities;
            case ITEMS -> showServerItems;
            case EXPERIENCE -> showServerExperience;
            case BLOCK_GEOMETRY -> showServerBlockGeometry;
            case BLOCK_OUTLINES -> showServerBlockOutlines;
        };
    }
    void setShown(GhostAppearance.ServerCategory category, boolean value) {
        switch (category) {
            case ENTITIES -> showServerEntities = value;
            case ITEMS -> showServerItems = value;
            case EXPERIENCE -> showServerExperience = value;
            case BLOCK_GEOMETRY -> showServerBlockGeometry = value;
            case BLOCK_OUTLINES -> showServerBlockOutlines = value;
        }
    }
    int opacity(GhostAppearance.ServerCategory category) {
        return switch (category) {
            case ENTITIES -> serverEntitiesOpacity;
            case ITEMS -> serverItemsOpacity;
            case EXPERIENCE -> serverExperienceOpacity;
            case BLOCK_GEOMETRY -> serverBlockGeometryOpacity;
            case BLOCK_OUTLINES -> serverBlockOutlinesOpacity;
        };
    }
    void setOpacity(GhostAppearance.ServerCategory category, int value) {
        value = GhostAppearance.percent(value);
        switch (category) {
            case ENTITIES -> serverEntitiesOpacity = value;
            case ITEMS -> serverItemsOpacity = value;
            case EXPERIENCE -> serverExperienceOpacity = value;
            case BLOCK_GEOMETRY -> serverBlockGeometryOpacity = value;
            case BLOCK_OUTLINES -> serverBlockOutlinesOpacity = value;
        }
    }
    boolean chatFeedback = true;
    Mode delayOutgoing = Mode.HOLD;
    Mode delayIncoming = Mode.HOLD;
    Mode delayBU = Mode.TOGGLE;
    Mode delayEU = Mode.TOGGLE;

    boolean networkEnabled = true;
    int outgoingDelayMs;
    int incomingDelayMs;
    double outgoingLossPercent;
    double incomingLossPercent;
    int outgoingMessageLimit = BufferLimits.DEFAULT_MESSAGES;
    int incomingMessageLimit = BufferLimits.DEFAULT_MESSAGES;
    int outgoingMemoryMiB = BufferLimits.DEFAULT_MIB;
    int incomingMemoryMiB = BufferLimits.DEFAULT_MIB;
    transient long networkRevision;

    NetworkProfile network() {
        var limits = new BufferLimits(outgoingMessageLimit, incomingMessageLimit, outgoingMemoryMiB, incomingMemoryMiB);
        var profile = new NetworkProfile(outgoingDelayMs, incomingDelayMs, outgoingLossPercent, incomingLossPercent, limits);
        return networkEnabled ? profile : profile.withoutEffects();
    }

    private void sanitizeNetwork() {
        playerGhostOpacity = GhostAppearance.percent(playerGhostOpacity);
        serverGhostOpacity = GhostAppearance.percent(serverGhostOpacity);
        for (var category : GhostAppearance.ServerCategory.values()) setOpacity(category, opacity(category));
        var safe = new NetworkProfile(outgoingDelayMs, incomingDelayMs, outgoingLossPercent, incomingLossPercent);
        outgoingDelayMs = safe.outgoingDelayMs();
        incomingDelayMs = safe.incomingDelayMs();
        outgoingLossPercent = safe.outgoingLossPercent();
        incomingLossPercent = safe.incomingLossPercent();
        var limits = new BufferLimits(outgoingMessageLimit, incomingMessageLimit, outgoingMemoryMiB, incomingMemoryMiB);
        outgoingMessageLimit = limits.outgoingMessages(); incomingMessageLimit = limits.incomingMessages();
        outgoingMemoryMiB = limits.outgoingMiB(); incomingMemoryMiB = limits.incomingMiB();
    }

    static Settings load(Path file) {
        if (Files.exists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                var json = com.google.gson.JsonParser.parseReader(reader);
                Settings result = JSON.fromJson(json, Settings.class);
                if (result != null && json.isJsonObject()) {
                    var data = json.getAsJsonObject();
                    for (var category : GhostAppearance.ServerCategory.values()) {
                        String key = category.opacityKey;
                        if (!data.has(key) || data.get(key).isJsonNull()) result.setOpacity(category, result.serverGhostOpacity);
                    }
                    if (result.delayOutgoing == null) result.delayOutgoing = Mode.HOLD;
                    if (result.delayIncoming == null) result.delayIncoming = Mode.HOLD;
                    if (result.delayBU == null) result.delayBU = Mode.TOGGLE;
                    if (result.delayEU == null) result.delayEU = Mode.TOGGLE;
                    result.sanitizeNetwork();
                    return result;
                }
            } catch (IOException | JsonParseException ex) {
                LoggerFactory.getLogger("packet-delay").warn("Cannot read {}. Using defaults.", file, ex);
            }
        }
        return new Settings();
    }

    void save(Path file) {
        sanitizeNetwork();
        networkRevision++;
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
