package com.nithingodugu.tomatolive.service;

import com.nithingodugu.tomatolive.dto.Location;
import org.junit.jupiter.api.Test;
import java.time.Clock;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LocationServiceTest {
    @Test
    void replacesOldPointAndExpiresAtSixtySeconds() {
        Clock clock = mock(Clock.class);
        when(clock.millis()).thenReturn(100000L);
        LocationService locations = new LocationService(clock);
        Location old = new Location(17.0, 78.0);
        Location current = new Location(18.0, 78.0);
        locations.update("rider", old);
        locations.update("rider", current);
        assertTrue(locations.nearby(old, 5).isEmpty());
        when(clock.millis()).thenReturn(159999L);
        assertEquals(1, locations.nearby(current, 5).size());
        when(clock.millis()).thenReturn(160000L);
        assertNull(locations.online("rider"));
        assertTrue(locations.nearby(current, 5).isEmpty());
    }

    @Test
    void identifiesBothSupportQuestions() {
        assertEquals(Intent.DELAY, Intent.classify("Why is it late?"));
        assertEquals(Intent.TRACK, Intent.classify("Where is my order?"));
        assertNull(Intent.classify("Give me a coupon"));
    }
}
