package com.agentkosticka;

import com.agentkosticka.mixin.DeathEventAccess;
import com.agentkosticka.mixin.LivingHealthAccess;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.entity.EntityEvent;

/** Interprets only the death information received in the ordinary client play stream. */
public final class PendingDeath {
    private PendingDeath() {}
    public static boolean isDeath(ClientboundEntityEventPacket packet) { return packet.getEventId() == EntityEvent.DEATH; }
    public static int entityId(ClientboundEntityEventPacket packet) { return ((DeathEventAccess)packet).delayPackets$entityId(); }
    public static Boolean healthChange(ClientboundSetEntityDataPacket packet) {
        var health = LivingHealthAccess.delayPackets$healthAccessor();
        for (var item : packet.packedItems()) {
            if (item.id() == health.id() && item.serializer() == health.serializer()
                    && item.value() instanceof Float value && Float.isFinite(value)) return value <= 0f;
        }
        return null;
    }
}
