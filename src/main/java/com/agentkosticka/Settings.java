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
    int serverGhostOpacity = 50;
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
                Settings result = JSON.fromJson(reader, Settings.class);
                if (result != null) {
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
