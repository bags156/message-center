package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class BatteryWatchTest {
    @Test public void aNightWithTheScreenOffInWords() {
        List<String[]> parts = new ArrayList<>(Arrays.asList(new String[]{"bridge", "30000"}, new String[]{"screen", "6000"}, new String[]{"panel", "2000"}, new String[]{"events", "500"}));
        String line = BatteryWatch.line(0, 8 * 3_600_000L, 8, 760, 41_000, parts, 2_200_000, 310_000, 320, 1, false);
        assertEquals("Screen off 8.0 h: phone battery 8% (1.0%/h, about 95 mA). Message Center: 41.0 s processor (bridge 30.0 s, screen 6.0 s, panel 2.0 s), 2.1 MB in, 303 KB out, 320 updates from Google, 1 reconnect.", line);
    }

    @Test public void restartedMeanwhileAndRestOn() {
        String line = BatteryWatch.line(0, 30 * 60_000L, 1, -1, -1, new ArrayList<>(), 900, 0, -1, -1, true);
        assertEquals("Screen off 30.0 min: phone battery 1% (2.0%/h). Message Center: restarted meanwhile, 900 B in, 0 B out. Rest on.", line);
    }
}
