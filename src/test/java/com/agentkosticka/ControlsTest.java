package com.agentkosticka;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ControlsTest {
    @Test
    void holdTracksKeyAndToggleConsumesEachEdge() {
        boolean state = false;
        for (int tick = 0; tick < 100; tick++) {
            state = Controls.active(false, state, true, tick == 0 ? 1 : 0);
            assertTrue(state);
        }
        assertFalse(Controls.active(false, state, false, 0));
        assertTrue(Controls.active(true, false, false, 1));
        assertTrue(Controls.active(true, true, false, 2));
        assertFalse(Controls.active(true, true, true, 1));
    }

    @Test
    void legacyConfigRoundTripAndInvalidValues(@TempDir Path temp) throws IOException {
        var file = temp.resolve("dp-data.json");
        assertTrue(Settings.load(file).showClone);
        Files.writeString(file, "{\"showClone\":false,\"delayBU\":\"HOLD\",\"delayIncoming\":\"invalid\",\"delayEU\":null}");
        Settings s = Settings.load(file);
        assertFalse(s.showClone);
        assertEquals(Settings.Mode.HOLD, s.delayBU);
        assertEquals(Settings.Mode.HOLD, s.delayIncoming);
        assertEquals(Settings.Mode.TOGGLE, s.delayEU);
        s.delayOutgoing = Settings.Mode.TOGGLE;
        s.save(file);
        assertEquals(Settings.Mode.TOGGLE, Settings.load(file).delayOutgoing);
        Files.writeString(file, "{oops");
        assertTrue(Settings.load(file).showClone);
    }
}
