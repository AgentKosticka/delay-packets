package com.agentkosticka;

import com.agentkosticka.mixin.ConnectionAccess;
import com.mojang.blaze3d.platform.InputConstants;
import io.netty.channel.Channel;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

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
    private Position start;

    @Override
    public void onInitializeClient() {
        out = register("hold.outgoing", GLFW.GLFW_KEY_R);
        in = register("hold.incoming", GLFW.GLFW_KEY_CAPS_LOCK);
        blocks = register("disable.bu", GLFW.GLFW_KEY_INSERT);
        entities = register("disable.eu", GLFW.GLFW_KEY_END);
        timed = register("delay.outgoing", GLFW.GLFW_KEY_UNKNOWN);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private KeyMapping register(String action, int code) {
        return KeyBindingHelper.registerKeyBinding(new KeyMapping("key.delaypackets.keybinding." + action,
                InputConstants.Type.KEYSYM, code, "key.delaypackets.category.main"));
    }

    private void tick(Minecraft client) {
        ClientPacketListener current = client.getConnection();
        if (owner != client.player || current != listener || client.level == null
                || client.player == null || !client.player.isAlive() || current == null) {
            detach();
            owner = client.player;
            listener = current;
            drainKeys();
            return;
        }
        if (handler != null && handler.resetRequested()) {
            if (SETTINGS.chatFeedback) owner.displayClientMessage(Component.translatable("delaypackets.reset"), false);
            detach();
            waitForRelease = true;
        }
        if (waitForRelease) {
            drainKeys();
            return;
        }

        Controls next = new Controls(
                read(out, SETTINGS.delayOutgoing, controls.holdOut()),
                read(in, SETTINGS.delayIncoming, controls.holdIn()),
                read(blocks, SETTINGS.delayBU, controls.blocks()),
                read(entities, SETTINGS.delayEU, controls.entities()),
                read(timed, Settings.Mode.HOLD, controls.timed()));
        if (!next.equals(controls)) {
            if (!controls.delaying() && next.delaying()) start = Position.of(owner);
            if (handler == null) attach(current);
            DelayHandler target = handler;
            Position initial = start;
            channel.eventLoop().execute(() -> target.configure(next, initial));
            controls = next;
        }
        if (SETTINGS.showClone && controls.delaying()) {
            Position sent = handler.position();
            Ghost.update(client, sent == null ? start : sent);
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
            owner.displayClientMessage(Component.translatable(value ? "delaypackets.on" : "delaypackets.off",
                    Component.translatable(key.getName())), false);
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
        controls = Controls.OFF;
        start = null;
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
