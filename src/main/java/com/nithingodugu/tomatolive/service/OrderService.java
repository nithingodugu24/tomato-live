package com.nithingodugu.tomatolive.service;

import org.springframework.context.ApplicationEventPublisher;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nithingodugu.tomatolive.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.UUID;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class OrderService {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    private final RowMapper<OrderResponse> rowMapper = (rs, i) -> new OrderResponse(
            rs.getString("id"), rs.getString("customer_id"), rs.getString("restaurant_id"),
            rs.getString("rider_id"), rs.getString("status"), rs.getBigDecimal("total"),
            rs.getBoolean("paid"), rs.getDouble("lat"), rs.getDouble("lng"),
            rs.getLong("created_at"), rs.getLong("updated_at"));

    @Transactional
    public OrderResponse createOrder(Actor user, String key, CreateOrderRequest request) {
        user.require("customer");
        if (key.isBlank() || key.length() > 128)
            throw new ResponseStatusException(BAD_REQUEST, "Invalid Idempotency-Key");

        // Concurrent retries for one customer wait here before checking the key.
        Location home = db.query("select lat,lng from actors where id=? and role_name='customer' for update",
                (rs, i) -> new Location(rs.getDouble(1), rs.getDouble(2)), user.id()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Unknown account"));
        String body = mapper.valueToTree(request).toString();
        var previous = db.queryForList("select request_body from orders where customer_id=? and request_key=?",
                String.class, user.id(), key);
        if (!previous.isEmpty()) {
            if (!previous.get(0).equals(body))
                throw new ResponseStatusException(CONFLICT, "Key already used for a different order");
            return db.queryForObject("select * from orders where customer_id=? and request_key=?",
                    rowMapper, user.id(), key);
        }
        if (db.queryForList("select id from actors where id=? and role_name='restaurant'",
                String.class, request.restaurantId()).isEmpty())
            throw new ResponseStatusException(NOT_FOUND, "Restaurant not found");

        String id = UUID.randomUUID().toString();
        Location drop = request.deliveryLocation() == null ? home : request.deliveryLocation();
        long now = System.currentTimeMillis();
        db.update("""
                insert into orders(id, customer_id, restaurant_id, request_key, request_body, total,
                                   status, lat, lng, created_at, updated_at)
                values (?,?,?,?,?,?,'PLACED',?,?,?,?)
                """, id, user.id(), request.restaurantId(), key, body, getTotal(request),
                drop.lat(), drop.lng(), now, now);
        return find(id, false);
    }

    private BigDecimal getTotal(CreateOrderRequest request) {
        BigDecimal total = request.total();
        if (request.items() != null && !request.items().isEmpty()
                && request.items().stream().allMatch(item -> item.price() != null)) {
            BigDecimal sum = request.items().stream().map(item -> item.price().multiply(BigDecimal.valueOf(item.quantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (total != null && total.compareTo(sum) != 0)
                throw new ResponseStatusException(BAD_REQUEST, "Total does not match items");
            total = sum;
        }
        if (total == null || total.compareTo(new BigDecimal("10000000000")) >= 0)
            throw new ResponseStatusException(BAD_REQUEST, "Provide a valid total or priced items");
        return total;
    }

    public OrderResponse find(String id, boolean lock) {
        return db.query("select * from orders where id=?" + (lock ? " for update" : ""), rowMapper, id)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Order not found"));
    }

    public OrderResponse getOrder(Actor user, String id) {
        OrderResponse order = find(id, false);
        if (!order.visibleTo(user)) throw new ResponseStatusException(FORBIDDEN, "Not your order");
        return order;
    }

    @Transactional
    public OrderResponse updateStatus(Actor user, String id, String next) {
        OrderResponse order = find(id, true);
        if (!order.visibleTo(user)) throw new ResponseStatusException(FORBIDDEN, "Not your order");
        boolean restaurant = user.admin() || "restaurant".equals(user.role());
        boolean rider = user.admin() || "rider".equals(user.role());
        boolean allowed = switch (next) {
            case "ACCEPTED", "READY" -> restaurant;
            case "PICKED_UP", "DELIVERED" -> rider;
            case "CANCELLED" -> restaurant || "customer".equals(user.role());
            default -> throw new ResponseStatusException(BAD_REQUEST, "Invalid status");
        };
        if (!allowed) throw new ResponseStatusException(FORBIDDEN, "Cannot set this status");

        boolean valid = switch (order.status()) {
            case "PLACED" -> next.equals("CANCELLED") || (order.paid() && next.equals("ACCEPTED"));
            case "ACCEPTED" -> next.equals("READY") || (restaurant && next.equals("CANCELLED"));
            case "READY" -> (order.riderId() != null && next.equals("PICKED_UP"))
                    || (restaurant && next.equals("CANCELLED"));
            case "PICKED_UP" -> next.equals("DELIVERED");
            default -> false;
        };
        if (!valid) throw new ResponseStatusException(CONFLICT,
                !order.paid() ? "Payment required" : "Cannot go from " + order.status() + " to " + next);

        long now = System.currentTimeMillis();
        db.update("update orders set status=?, updated_at=? where id=?", next, now, id);
        if (next.equals("READY")) {
            db.update("insert into dispatch_queue(order_id,due_at) values (?,?)", id, now);
        } else if (next.equals("CANCELLED")) {
            db.update("delete from dispatch_queue where order_id=?", id);
            db.update("delete from offers where order_id=?", id);
        }
        OrderResponse result = find(id, false);
        events.publishEvent(result);
        return result;
    }
}
