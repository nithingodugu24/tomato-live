package com.nithingodugu.tomatolive.controller;

import com.nithingodugu.tomatolive.dto.*;
import com.nithingodugu.tomatolive.service.OrderService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
@SecurityRequirement(name = "jwt")
@RequiredArgsConstructor
public class OrdersController {
    private final OrderService orderService;

    @PostMapping
    public OrderResponse createOrder(@RequestAttribute Actor actor, @RequestHeader("Idempotency-Key") String key,
                                     @Valid @RequestBody CreateOrderRequest request) {
        return orderService.createOrder(actor, key, request);
    }

    @GetMapping("/{id}")
    public OrderResponse getOrder(@RequestAttribute Actor actor, @PathVariable String id) {
        return orderService.getOrder(actor, id);
    }
}
