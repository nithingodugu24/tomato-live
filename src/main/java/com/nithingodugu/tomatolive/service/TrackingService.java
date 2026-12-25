package com.nithingodugu.tomatolive.service;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class TrackingService {
    private final OrderService orders;
    private final RouteService routes;
    private final LocationService locations;
    private final Set<Subscription> clients = ConcurrentHashMap.newKeySet();

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Update(String orderId, String status, String riderId, Location location,
                         Long seenAt, Integer etaSeconds, boolean paid) {}

    public Update snapshot(OrderResponse order) {
        String rider = order.riderId();
        Integer eta = null;
        LocationService.Ping ping = null;
        if ("DELIVERED".equals(order.status())) {
            eta = 0;
        } else if (rider != null && !"CANCELLED".equals(order.status())) {
            ping = locations.online(rider);
            eta = routes.route(rider).stream()
                    .filter(s -> s.orderId().equals(order.id()) && s.action().equals("DROP"))
                    .map(RouteService.Stop::etaSeconds).findFirst().orElse(null);
        }
        return new Update(order.id(), order.status(), rider, ping == null ? null : ping.location(),
                ping == null ? null : ping.seenAt(), eta, order.paid());
    }

    public SseEmitter subscribe(Actor user, String id) {
        if (!user.admin()) user.require("customer");
        orders.getOrder(user, id);
        Subscription client = new Subscription(id);
        SseEmitter emitter = client.emitter;
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onTimeout(() -> clients.remove(client));
        emitter.onError(error -> clients.remove(client));
        clients.add(client);
        client.refresh("snapshot");
        return emitter;
    }

    @TransactionalEventListener
    public void orderChanged(OrderResponse order) {
        for (var client : clients) {
            if (client.id.equals(order.id())) client.refresh("status");
            else if (order.riderId() != null && order.riderId().equals(client.rider)) client.refresh("route");
        }
    }

    public void moved(String rider) {
        for (var client : clients) {
            if (rider.equals(client.rider)) client.refresh("location");
        }
    }

    @Scheduled(fixedDelay = 15000)
    public void heartbeat() {
        for (var client : clients) client.refresh("snapshot");
    }

    private class Subscription {
        final String id;
        final SseEmitter emitter = new SseEmitter(1800000L);
        volatile String rider;

        Subscription(String id) {
            this.id = id;
        }

        synchronized void refresh(String event) {
            if (!clients.contains(this)) return;
            try {
                var update = snapshot(orders.find(id, false));
                rider = update.riderId();
                emitter.send(SseEmitter.event().name(event).data(update));
                if ("DELIVERED".equals(update.status()) || "CANCELLED".equals(update.status())) {
                    clients.remove(this);
                    emitter.complete();
                }
            } catch (IOException | IllegalStateException disconnected) {
                clients.remove(this);
            }
        }
    }
}
