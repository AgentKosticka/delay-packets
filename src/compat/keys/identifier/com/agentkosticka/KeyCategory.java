package com.agentkosticka;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

final class KeyCategory {
    static final KeyMapping.Category VALUE = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("packet-delay", "main"));
}
