package com.nithingodugu.tomatolive.dto;

import java.math.BigDecimal;

public record OrderResponse(String id, String customerId, String restaurantId, String riderId,
                            String status, BigDecimal total, boolean paid, double lat, double lng,
                            long createdAt, long updatedAt) {
    public boolean visibleTo(Actor user) {
        return user.admin() || switch (user.role()) {
            case "customer" -> customerId.equals(user.id());
            case "restaurant" -> restaurantId.equals(user.id());
            case "rider" -> user.id().equals(riderId);
            default -> false;
        };
    }
}
