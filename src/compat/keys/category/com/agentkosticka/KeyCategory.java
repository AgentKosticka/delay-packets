package com.agentkosticka;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.ResourceLocation;

final class KeyCategory {
    static final KeyMapping.Category VALUE = KeyMapping.Category.register(
            ResourceLocation.fromNamespaceAndPath("packet-delay", "main"));
}
