package com.agentkosticka;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import me.shedaniel.clothconfig2.api.ConfigBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;

public final class Menu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!FabricLoader.getInstance().isModLoaded("cloth-config")) return ModMenuApi.super.getModConfigScreenFactory();
        return Cloth.screen();
    }

    private static final class Cloth {
        static ConfigScreenFactory<?> screen() {
            return parent -> {
                Settings settings = PacketDelayClient.SETTINGS;
                var builder = ConfigBuilder.create().setParentScreen(parent).setTitle(Component.literal("Delay Packets"));
                var general = builder.getOrCreateCategory(Component.literal("General"));
                var entries = builder.entryBuilder();
                general.addEntry(entries.startBooleanToggle(Component.literal("Show ghost"), settings.showClone)
                        .setDefaultValue(true).setSaveConsumer(value -> settings.showClone = value).build());
                general.addEntry(entries.startBooleanToggle(Component.literal("Chat feedback"), settings.chatFeedback)
                        .setDefaultValue(true).setSaveConsumer(value -> settings.chatFeedback = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Hold outgoing"), Settings.Mode.class, settings.delayOutgoing)
                        .setDefaultValue(Settings.Mode.HOLD).setSaveConsumer(value -> settings.delayOutgoing = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Hold incoming"), Settings.Mode.class, settings.delayIncoming)
                        .setDefaultValue(Settings.Mode.HOLD).setSaveConsumer(value -> settings.delayIncoming = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Discard block updates"), Settings.Mode.class, settings.delayBU)
                        .setDefaultValue(Settings.Mode.TOGGLE).setSaveConsumer(value -> settings.delayBU = value).build());
                general.addEntry(entries.startEnumSelector(Component.literal("Discard entity updates"), Settings.Mode.class, settings.delayEU)
                        .setDefaultValue(Settings.Mode.TOGGLE).setSaveConsumer(value -> settings.delayEU = value).build());
                return builder.setSavingRunnable(() -> settings.save(PacketDelayClient.FILE)).build();
            };
        }
    }
}
