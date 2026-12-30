package com.agentkosticka;

import com.agentkosticka.mixin.ConnectionAccess;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.channel.Channel;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

public final class PacketDelayClient implements ClientModInitializer {
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("dp-data.json");
    static final Settings SETTINGS = Settings.load(FILE);
    private KeyMapping out, in, blocks, entities, timed;
    private Channel channel;
    private DelayHandler handler;
    private ClientPacketListener listener;
    private LocalPlayer owner;
    private Controls controls = Controls.OFF;
    private boolean waitForRelease;
    private boolean framesEnabled;
    private boolean publishingPending;
    private long pausedAtRevision = -1;

    @Override
    public void onInitializeClient() {
        out = register("hold.outgoing", InputConstants.KEY_R);
        in = register("hold.incoming", InputConstants.KEY_CAPSLOCK);
        blocks = register("disable.bu", InputConstants.KEY_INSERT);
        entities = register("disable.eu", InputConstants.KEY_END);
        timed = register("delay.outgoing", InputConstants.UNKNOWN.getValue());
        ClientPlatform.registerPreview();
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    static KeyMapping[] keys() {
        return java.util.Arrays.stream(Minecraft.getInstance().options.keyMappings)
                .filter(key -> key.getName().startsWith("key.delaypackets.keybinding."))
                .toArray(KeyMapping[]::new);
    }

    private KeyMapping register(String action, int code) {
        return ClientPlatform.register(new KeyMapping("key.delaypackets.keybinding." + action,
                code, KeyCategory.VALUE));
    }

    private void tick(Minecraft client) {
        ClientPacketListener current = client.getConnection();
        if (owner != client.player || current != listener || client.level == null
                || client.player == null || !client.player.isAlive() || current == null) {
            if (current != listener) pausedAtRevision = -1;
            detach();
            owner = client.player;
            listener = current;
            GhostFrames.clear();
            drainKeys();
            return;
        }
        if (handler != null && handler.resetRequested()) {
            boolean pause = handler.safetyTripped() && controls.network().hasEffects();
            if (pause) pausedAtRevision = SETTINGS.networkRevision;
            if (SETTINGS.chatFeedback) ClientPlatform.message(owner, Component.translatable(
                    pause ? "delaypackets.sim.paused" : "delaypackets.reset",
                    handler.resetReason()));
            detach();
            waitForRelease = true;
        }
        GhostFrames.dropHiddenFrame(owner);
        if (waitForRelease) {
            drainKeys();
            return;
        }

        Controls next = new Controls(
                read(out, SETTINGS.delayOutgoing, controls.holdOut()),
                read(in, SETTINGS.delayIncoming, controls.holdIn()),
                read(blocks, SETTINGS.delayBU, controls.blocks()),
                read(entities, SETTINGS.delayEU, controls.entities()),
                read(timed, Settings.Mode.HOLD, controls.timed()),
                pausedAtRevision == SETTINGS.networkRevision ? SETTINGS.network().withoutEffects() : SETTINGS.network());
        boolean visible = GhostAppearance.playerEnabled(client);
        boolean controlsChanged = !next.equals(controls);
        boolean attached = controlsChanged && handler == null;
        if (attached) attach(current);
        if (handler != null && (controlsChanged || attached || visible != framesEnabled)) {
            DelayHandler target = handler;
            boolean appearanceChanged = attached || visible != framesEnabled;
            DelayHandler.Sent initial = !controls.trackingPlayerGhost() && next.trackingPlayerGhost()
                    ? GhostFrames.initial(owner) : null;
            GhostFrame fresh = appearanceChanged && visible && next.trackingPlayerGhost()
                    ? (initial == null ? GhostFrames.initial(owner).frame() : initial.frame()) : null;
            channel.eventLoop().execute(() -> {
                if (appearanceChanged) target.setGhostFramesEnabled(visible, fresh);
                if (controlsChanged) target.configureFrame(next, initial);
            });
        }
        controls = next;
        framesEnabled = visible;
        PendingView.predictionActive(client, controls.previewIncoming() || controls.trackingPlayerGhost());
        if (handler != null && PendingView.allowed(client) && controls.previewIncoming()) {
            publishingPending = true;
            var target = handler;
            PendingView.set(target);
            channel.eventLoop().execute(target::publishPending);
        } else {
            PendingView.clearPending();
            if (publishingPending && handler != null) {
                var target = handler; channel.eventLoop().execute(target::clearPendingSnapshot);
            }
            publishingPending = false;
        }
        if (visible && controls.trackingPlayerGhost() && handler != null) {
            Ghost.update(client, handler.sent());
        } else {
            Ghost.clear();
        }
    }

    private void drainKeys() {
        waitForRelease = false;
        for (KeyMapping key : new KeyMapping[]{out, in, blocks, entities, timed}) {
            while (key.consumeClick()) { /* ignore menu and previous session input */ }
            waitForRelease |= key.isDown();
        }
    }

    private boolean read(KeyMapping key, Settings.Mode mode, boolean previous) {
        int clicks = 0;
        while (key.consumeClick()) clicks++;
        boolean value = Controls.active(mode == Settings.Mode.TOGGLE, previous, key.isDown(), clicks);
        if (value != previous && SETTINGS.chatFeedback) {
            ClientPlatform.message(owner, Component.translatable(value ? "delaypackets.on" : "delaypackets.off",
                    Component.translatable(key.getName())));
        }
        return value;
    }

    private void attach(ClientPacketListener play) {
        Connection connection = play.getConnection();
        channel = ((ConnectionAccess) connection).delayPackets$channel();
        Channel target = channel;
        handler = new DelayHandler(() -> connection.getPacketListener() == play, System::nanoTime);
        DelayHandler added = handler;
        target.eventLoop().execute(() -> {
            var pipeline = target.pipeline();
            var vanilla = pipeline.context(connection);
            if (target.isActive() && vanilla != null) {
                pipeline.addBefore(vanilla.name(), "packet-delay", added);
            }
        });
    }

    private void detach() {
        Ghost.clear();
        PendingView.clear();
        publishingPending = false;
        controls = Controls.OFF;
        framesEnabled = false;
        if (handler == null) return;
        Channel old = channel;
        DelayHandler removed = handler;
        old.eventLoop().execute(() -> {
            if (old.pipeline().context(removed) != null) {
                removed.configure(Controls.OFF, null);
                old.pipeline().remove(removed);
            }
        });
        handler = null;
        channel = null;
    }
}
