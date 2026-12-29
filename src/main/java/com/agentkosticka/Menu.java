package com.agentkosticka;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class Menu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!FabricLoader.getInstance().isModLoaded("cloth-config")) return ModMenuApi.super.getModConfigScreenFactory();
        return Cloth.screen();
    }

    private static final class Cloth {
        private static net.minecraft.network.chat.MutableComponent text(String suffix) {
            return Component.translatable("delaypackets.sim." + suffix);
        }

        static ConfigScreenFactory<?> screen() {
            return parent -> {
                Settings settings = PacketDelayClient.SETTINGS;
                var builder = ConfigBuilder.create().setParentScreen(parent).setTitle(Component.literal("Delay Packets"));
                var entries = builder.entryBuilder();
                var network = builder.getOrCreateCategory(text("tab"));
                network.addEntry(entries.startBooleanToggle(text("enabled"), settings.networkEnabled)
                        .setDefaultValue(true).setSaveConsumer(value -> settings.networkEnabled = value).build());
                network.addEntry(entries.startTextDescription(text("out")).build());
                network.addEntry(entries.startIntField(text("out.delay"), settings.outgoingDelayMs)
                        .setMin(0).setMax(NetworkProfile.MAX_DELAY_MS).setDefaultValue(0)
                        .setSaveConsumer(value -> settings.outgoingDelayMs = value).build());
                network.addEntry(entries.startDoubleField(text("out.loss"), settings.outgoingLossPercent)
                        .setMin(0).setMax(100).setDefaultValue(0)
                        .setErrorSupplier(Cloth::finitePercent).setTooltip(text("loss.tip"))
                        .setSaveConsumer(value -> settings.outgoingLossPercent = value).build());
                network.addEntry(entries.startTextDescription(text("in")).build());
                network.addEntry(entries.startIntField(text("in.delay"), settings.incomingDelayMs)
                        .setMin(0).setMax(NetworkProfile.MAX_DELAY_MS).setDefaultValue(0)
                        .setSaveConsumer(value -> settings.incomingDelayMs = value).build());
                network.addEntry(entries.startDoubleField(text("in.loss"), settings.incomingLossPercent)
                        .setMin(0).setMax(100).setDefaultValue(0)
                        .setErrorSupplier(Cloth::finitePercent).setTooltip(text("loss.tip"))
                        .setSaveConsumer(value -> settings.incomingLossPercent = value).build());
                var buffers = builder.getOrCreateCategory(text("buffers"));
                buffers.addEntry(entries.startTextDescription(text("out")).build());
                buffers.addEntry(entries.startIntField(text("out.messages"), settings.outgoingMessageLimit)
                        .setMin(0).setMax(BufferLimits.HARD_MESSAGES).setDefaultValue(BufferLimits.DEFAULT_MESSAGES)
                        .setTooltip(text("limit.tip")).setSaveConsumer(value -> settings.outgoingMessageLimit = value).build());
                buffers.addEntry(entries.startIntField(text("out.memory"), settings.outgoingMemoryMiB)
                        .setMin(0).setMax(BufferLimits.MAX_MIB).setDefaultValue(BufferLimits.DEFAULT_MIB)
                        .setTooltip(text("memory.tip")).setSaveConsumer(value -> settings.outgoingMemoryMiB = value).build());
                buffers.addEntry(entries.startTextDescription(text("in")).build());
                buffers.addEntry(entries.startIntField(text("in.messages"), settings.incomingMessageLimit)
                        .setMin(0).setMax(BufferLimits.HARD_MESSAGES).setDefaultValue(BufferLimits.DEFAULT_MESSAGES)
                        .setTooltip(text("limit.tip")).setSaveConsumer(value -> settings.incomingMessageLimit = value).build());
                buffers.addEntry(entries.startIntField(text("in.memory"), settings.incomingMemoryMiB)
                        .setMin(0).setMax(BufferLimits.MAX_MIB).setDefaultValue(BufferLimits.DEFAULT_MIB)
                        .setTooltip(text("memory.tip")).setSaveConsumer(value -> settings.incomingMemoryMiB = value).build());
                var ghosts = builder.getOrCreateCategory(text("ghosts"));
                ghosts.addEntry(entries.startBooleanToggle(text("player.ghost"), settings.showClone)
                        .setDefaultValue(true).setTooltip(text("player.tip"))
                        .setSaveConsumer(value -> settings.showClone = value).build());
                ghosts.addEntry(entries.startIntSlider(text("player.opacity"), settings.playerGhostOpacity, 0, 100)
                        .setDefaultValue(50).setTextGetter(v -> Component.literal(v + "%"))
                        .setSaveConsumer(value -> settings.playerGhostOpacity = value).build());
                ghosts.addEntry(entries.startBooleanToggle(text("server.ghost"), settings.showPending)
                        .setDefaultValue(true).setTooltip(text("server.tip"))
                        .setSaveConsumer(value -> settings.showPending = value).build());
                var serverCategories = entries.startSubCategory(text("server.categories")).setExpanded(false);
                for (var category : GhostAppearance.ServerCategory.values()) {
                    var group = entries.startSubCategory(text("server.category." + category.label)).setExpanded(false);
                    group.add(entries.startBooleanToggle(text("server.category.visible"), settings.shown(category))
                            .setDefaultValue(true).setSaveConsumer(value -> settings.setShown(category, value)).build());
                    group.add(entries.startIntSlider(text("server.category.opacity"), settings.opacity(category), 0, 100)
                            .setDefaultValue(50).setTextGetter(v -> Component.literal(v + "%"))
                            .setSaveConsumer(value -> settings.setOpacity(category, value)).build());
                    serverCategories.add(group.build());
                }
                ghosts.addEntry(serverCategories.build());
                var general = builder.getOrCreateCategory(Component.literal("General"));
                general.addEntry(entries.startBooleanToggle(Component.literal("Chat messages"), settings.chatFeedback)
                        .setDefaultValue(true).setSaveConsumer(value -> settings.chatFeedback = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Outgoing hold mode"), Settings.Mode.class, settings.delayOutgoing)
                        .setDefaultValue(Settings.Mode.HOLD).setSaveConsumer(value -> settings.delayOutgoing = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Incoming hold mode"), Settings.Mode.class, settings.delayIncoming)
                        .setDefaultValue(Settings.Mode.HOLD).setSaveConsumer(value -> settings.delayIncoming = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Block discard mode"), Settings.Mode.class, settings.delayBU)
                        .setDefaultValue(Settings.Mode.TOGGLE).setSaveConsumer(value -> settings.delayBU = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Entity discard mode"), Settings.Mode.class, settings.delayEU)
                        .setDefaultValue(Settings.Mode.TOGGLE).setSaveConsumer(value -> settings.delayEU = value).build());
                general.addEntry(entries.startTextDescription(Component.literal("Keybinds")).build());
                for (KeyMapping key : PacketDelayClient.keys()) {
                    general.addEntry(entries.startKeyCodeField(Component.translatable(key.getName()),
                                    com.mojang.blaze3d.platform.InputConstants.getKey(key.saveString()))
                            .setDefaultValue(key.getDefaultKey()).setAllowModifiers(false)
                            .setKeySaveConsumer(key::setKey).build());
                }
                return builder.setSavingRunnable(() -> {
                    KeyMapping.resetMapping();
                    Minecraft.getInstance().options.save();
                    settings.save(PacketDelayClient.FILE);
                }).build();
            };
        }

        private static java.util.Optional<Component> finitePercent(Double value) {
            return value != null && Double.isFinite(value) && value >= 0 && value <= 100
                    ? java.util.Optional.empty() : java.util.Optional.of(text("invalid.loss"));
        }
    }
}
