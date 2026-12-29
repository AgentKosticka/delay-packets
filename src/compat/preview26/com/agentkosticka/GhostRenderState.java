package com.agentkosticka;

import net.minecraft.client.renderer.entity.state.EntityRenderState;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class GhostRenderState {
    private static final Map<EntityRenderState, Boolean> ghosts = Collections.synchronizedMap(new WeakHashMap<>());
    public static boolean isGhost(EntityRenderState state) { return ghosts.containsKey(state); }
    public static void mark(EntityRenderState state) {
        ghosts.put(state, Boolean.TRUE);
        state.nameTag = null; state.scoreText = null;
        state.shadowRadius = 0; state.shadowPieces.clear();
        state.outlineColor = EntityRenderState.NO_OUTLINE;
        state.displayFireAnimation = false;
        state.leashStates = null;
    }
}
