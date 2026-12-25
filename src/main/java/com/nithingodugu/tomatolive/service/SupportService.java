package com.nithingodugu.tomatolive.service;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@RequiredArgsConstructor
public class SupportService {
    private final OrderService orders;
    private final TrackingService tracking;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Answer(String orderId, String status, String answer, String delayReason,
                         Integer etaSeconds, List<String> toolsCalled) {}

    public Answer ask(Actor actor, String id, String question) {
        if (!actor.admin()) actor.require("customer");
        var intent = Intent.classify(question);
        if (intent == null) throw new ResponseStatusException(BAD_REQUEST, "Ask about order tracking or delays");

        var order = orders.getOrder(actor, id);
        var update = tracking.snapshot(order);
        String reason = classifyDelay(order, update);
        String text = switch (order.status()) {
            case "PLACED" -> order.paid() ? "Payment received. Waiting for the restaurant to accept."
                    : "Waiting for payment confirmation.";
            case "ACCEPTED" -> "The restaurant accepted your order. It hasn't marked it ready yet.";
            case "READY" -> order.riderId() == null ? "Your food is ready. Waiting for a rider to accept."
                    : "A rider is assigned. Pickup hasn't been confirmed yet.";
            case "PICKED_UP" -> "The rider picked up your order.";
            case "DELIVERED" -> "Your order was delivered.";
            case "CANCELLED" -> "Your order was cancelled.";
            default -> throw new IllegalStateException("Unknown order status");
        };
        if ("RIDER_OFFLINE".equals(reason)) text += " No recent rider location is available.";
        if (update.etaSeconds() != null && update.etaSeconds() > 0)
            text += " Estimated arrival in " + (update.etaSeconds() + 59) / 60 + " min.";
        if (intent == Intent.DELAY) {
            if (reason.equals("NO_DELAY_RECORDED")) text += " No specific delay is recorded.";
            if (reason.equals("IN_TRANSIT")) text += " Delivery is taking longer than expected. The cause is unknown.";
            if (reason.equals("PREPARATION")) text += " Preparation has exceeded 20 minutes.";
        }
        return new Answer(id, order.status(), text, reason, update.etaSeconds(),
                List.of("getOrder", "snapshot", "classifyDelay"));
    }

    public String classifyDelay(OrderResponse order, TrackingService.Update update) {
        long elapsed = System.currentTimeMillis() - order.updatedAt();
        if (order.riderId() != null && update.location() == null
                && (order.status().equals("READY") || order.status().equals("PICKED_UP"))) return "RIDER_OFFLINE";
        return switch (order.status()) {
            case "PLACED" -> order.paid() ? "RESTAURANT_CONFIRMATION" : "PAYMENT_PENDING";
            case "ACCEPTED" -> elapsed > 1200000 ? "PREPARATION" : "NO_DELAY_RECORDED";
            case "READY" -> order.riderId() == null ? "WAITING_FOR_RIDER"
                    : elapsed > 600000 ? "PICKUP_DELAY" : "NO_DELAY_RECORDED";
            case "PICKED_UP" -> elapsed > 1800000 ? "IN_TRANSIT" : "NO_DELAY_RECORDED";
            default -> "NO_DELAY_RECORDED";
        };
    }
}
