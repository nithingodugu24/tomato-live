package com.nithingodugu.tomatolive.service;

import org.springframework.context.ApplicationEventPublisher;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.*;
import com.nithingodugu.tomatolive.service.LocationService.Nearby;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@RequiredArgsConstructor
public class DispatchService {
    private final JdbcTemplate db;
    private final OrderService orders;
    private final LocationService locations;
    private final ApplicationEventPublisher events;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Offer(String offerId, String orderId, long expiresAt) {}

    public List<Offer> offers(String riderId) {
        if (locations.online(riderId) == null) return List.of();
        return db.query("select offer_id, order_id, expires_at from offers where rider_id=? and expires_at>?",
                (rs, i) -> new Offer(rs.getString(1), rs.getString(2), rs.getLong(3)),
                riderId, System.currentTimeMillis());
    }

    public Location pickup(String restaurantId) {
        return db.queryForObject("select lat,lng from actors where id=?",
                (rs, i) -> new Location(rs.getDouble(1), rs.getDouble(2)), restaurantId);
    }

    private int lockRider(String id) {
        return db.queryForObject("select capacity from actors where id=? and role_name='rider' for update",
                Integer.class, id);
    }

    private int carrying(String id) {
        return db.queryForObject("select count(*) from orders where rider_id=? and status in ('READY','PICKED_UP')",
                Integer.class, id);
    }

    @Transactional
    public void dispatch(String id, boolean surge) {
        var order = orders.find(id, true);
        if (!order.status().equals("READY") || order.riderId() != null) return;
        long now = System.currentTimeMillis();
        if (db.queryForList("select order_id from dispatch_queue where order_id=? and due_at<=?",
                String.class, id, now).isEmpty()) return;

        db.update("delete from offers where order_id=? and expires_at<=?", id, now);
        Location pickup = pickup(order.restaurantId());
        double radius = surge ? 8 : 5;
        var nearby = locations.nearby(pickup, radius);
        if (!nearby.isEmpty()) {
            var rider = choose(id, nearby, now);
            if (rider != null && reserve(id, rider, pickup, radius)) return;
        }
        db.update("update dispatch_queue set due_at=? where order_id=?", now + 1500, id);
    }

    private String choose(String id, List<Nearby> nearby, long now) {
        // Count outstanding offers as well, so the closest rider doesn't get the entire queue.
        Set<String> full = new HashSet<>();
        db.query("""
                select busy.rider_id from (
                    select rider_id from orders where status in ('READY','PICKED_UP') and rider_id is not null
                    union all
                    select rider_id from offers where expires_at>?
                ) busy join actors a on a.id=busy.rider_id
                group by busy.rider_id, a.capacity having count(*)>=a.capacity
                """, rs -> { full.add(rs.getString(1)); }, now);
        Map<String, Long> tried = new HashMap<>();
        db.query("select rider_id,sent_at from attempts where order_id=?",
                rs -> { tried.put(rs.getString(1), rs.getLong(2)); }, id);
        return nearby.stream().filter(r -> !full.contains(r.id()))
                .filter(r -> tried.getOrDefault(r.id(), 0L) <= now - 35000)
                .min(Comparator.comparingLong((Nearby r) -> tried.getOrDefault(r.id(), 0L))
                        .thenComparingDouble(Nearby::km).thenComparing(Nearby::id))
                .map(Nearby::id).orElse(null);
    }

    private boolean reserve(String id, String rider, Location pickup, double radius) {
        int capacity = lockRider(rider);
        var ping = locations.online(rider);
        if (ping == null || LocationService.distance(pickup, ping.location()) > radius) return false;
        if (carrying(rider) + offers(rider).size() >= capacity) return false;

        long sent = System.currentTimeMillis();
        long expires = sent + 30000;
        db.update("insert into offers(order_id,offer_id,rider_id,expires_at) values (?,?,?,?)",
                id, UUID.randomUUID().toString(), rider, expires);
        if (db.update("update attempts set sent_at=? where order_id=? and rider_id=?", sent, id, rider) == 0)
            db.update("insert into attempts(order_id,rider_id,sent_at) values (?,?,?)", id, rider, sent);
        db.update("update dispatch_queue set due_at=? where order_id=?", expires, id);
        return true;
    }

    @Transactional
    public OrderResponse accept(String rider, String offerId) {
        String id = db.queryForList("select order_id from offers where offer_id=? and rider_id=?",
                String.class, offerId, rider).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "Offer unavailable"));

        // Always lock order first and rider second. Check the deadline after waiting for both.
        var order = orders.find(id, true);
        int capacity = lockRider(rider);
        if (!order.status().equals("READY") || order.riderId() != null || carrying(rider) >= capacity
                || locations.online(rider) == null)
            throw new ResponseStatusException(CONFLICT, "Order or rider unavailable");
        long now = System.currentTimeMillis();
        if (db.update("delete from offers where offer_id=? and rider_id=? and expires_at>?", offerId, rider, now) != 1)
            throw new ResponseStatusException(CONFLICT, "Offer expired");
        db.update("update orders set rider_id=?, updated_at=? where id=?", rider, now, id);
        db.update("delete from dispatch_queue where order_id=?", id);
        OrderResponse result = orders.find(id, false);
        events.publishEvent(result);
        return result;
    }
}
