package com.nithingodugu.tomatolive.service;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.Location;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.time.Clock;
import java.util.*;
import static java.lang.Math.*;

@Service
public class LocationService {
    private final Clock clock;

    public LocationService() {
        this(Clock.systemUTC());
    }

    LocationService(Clock clock) {
        this.clock = clock;
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Ping(String riderId, Location location, long seenAt) {}
    public record Nearby(String id, double km) {}

    private final Map<String, Ping> latest = new HashMap<>();
    private final NavigableMap<Double, Set<String>> byLatitude = new TreeMap<>();

    public synchronized Ping update(String id, Location location) {
        remove(id);
        Ping ping = new Ping(id, location, clock.millis());
        latest.put(id, ping);
        byLatitude.computeIfAbsent(location.lat(), key -> new HashSet<>()).add(id);
        return ping;
    }

    private void remove(String id) {
        Ping old = latest.remove(id);
        if (old == null) return;
        Double lat = old.location().lat();
        Set<String> ids = byLatitude.get(lat);
        ids.remove(id);
        if (ids.isEmpty()) byLatitude.remove(lat);
    }

    public synchronized Ping online(String id) {
        Ping ping = latest.get(id);
        return ping != null && ping.seenAt() > clock.millis() - 60000 ? ping : null;
    }

    @Scheduled(fixedDelay = 30000)
    public synchronized void cleanup() {
        for (String id : new ArrayList<>(latest.keySet())) {
            if (online(id) == null) remove(id);
        }
    }

    public List<Nearby> nearby(Location restaurant, double radius) {
        // One degree of latitude is roughly 111 km. Only copy pings in this band.
        double range = radius / 110;
        List<Ping> pings = new ArrayList<>();
        synchronized (this) {
            var band = byLatitude.subMap(restaurant.lat() - range, true, restaurant.lat() + range, true);
            for (var ids : band.values()) {
                for (String id : ids) {
                    Ping ping = online(id);
                    if (ping != null) pings.add(ping);
                }
            }
        }
        return pings.stream().map(p -> new Nearby(p.riderId(), distance(restaurant, p.location())))
                .filter(r -> r.km() <= radius).toList();
    }

    public static double distance(Location a, Location b) {
        double x = sin(toRadians(a.lat() - b.lat()) / 2);
        double y = sin(toRadians(a.lng() - b.lng()) / 2);
        double h = x * x + cos(toRadians(a.lat())) * cos(toRadians(b.lat())) * y * y;
        return 12742 * asin(sqrt(min(1, h)));
    }
}
