package com.nithingodugu.tomatolive.service;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.Location;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.nithingodugu.tomatolive.service.LocationService.distance;

@Service
@RequiredArgsConstructor
public class RouteService {
    private final JdbcTemplate db;
    private final LocationService locations;

    private record Delivery(String id, Location pickup, Location drop, boolean ready) {}
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Stop(String orderId, String action, Location location, int etaSeconds) {}

    public List<Stop> route(String riderId) {
        var ping = locations.online(riderId);
        if (ping == null) return List.of();
        var orders = db.query("""
                select o.id, a.lat, a.lng, o.lat, o.lng, o.status
                from orders o join actors a on o.restaurant_id=a.id
                where o.rider_id=? and o.status in ('READY','PICKED_UP') order by o.id
                """, (rs, i) -> new Delivery(rs.getString(1),
                new Location(rs.getDouble(2), rs.getDouble(3)), new Location(rs.getDouble(4), rs.getDouble(5)),
                "READY".equals(rs.getString(6))), riderId);
        List<Stop> stops = new ArrayList<>();
        var pickups = new ArrayList<>(orders.stream().filter(Delivery::ready).toList());
        Location from = ping.location();
        int seconds = 0;
        while (!orders.isEmpty()) {
            boolean collect = !pickups.isEmpty();
            Location current = from;
            var remaining = collect ? pickups : orders;
            Delivery next = Collections.min(remaining, Comparator.comparingDouble(
                    d -> distance(current, collect ? d.pickup() : d.drop())));
            Location to = collect ? next.pickup() : next.drop();
            // Approximate road distance and allow a minute for each handover.
            seconds += (int) Math.ceil(distance(from, to) * 1.25 * 3600 / 22) + 60;
            stops.add(new Stop(next.id(), collect ? "PICKUP" : "DROP", to, seconds));
            remaining.remove(next);
            from = to;
        }
        return stops;
    }
}
