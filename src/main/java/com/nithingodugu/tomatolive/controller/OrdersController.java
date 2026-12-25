package com.nithingodugu.tomatolive.controller;

import com.nithingodugu.tomatolive.service.TrackingService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import jakarta.validation.constraints.NotBlank;
import com.nithingodugu.tomatolive.dto.*;
import com.nithingodugu.tomatolive.service.OrderService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
@SecurityRequirement(name = "jwt")
@RequiredArgsConstructor
public class OrdersController {
    private final OrderService orderService;
    private final TrackingService tracking;

    @PostMapping
    public OrderResponse createOrder(@RequestAttribute Actor actor, @RequestHeader("Idempotency-Key") String key,
                                     @Valid @RequestBody CreateOrderRequest request) {
        return orderService.createOrder(actor, key, request);
    }

    @GetMapping("/{id}")
    public OrderResponse getOrder(@RequestAttribute Actor actor, @PathVariable String id) {
        return orderService.getOrder(actor, id);
    }

    public record UpdateStatus(@NotBlank String status) {}

    @PostMapping("/{id}/status")
    public OrderResponse updateStatus(@RequestAttribute Actor actor, @PathVariable String id,
                                      @Valid @RequestBody UpdateStatus request) {
        return orderService.updateStatus(actor, id, request.status());
    }

    @ApiResponse(responseCode = "200", description = "Each SSE event contains the current tracking snapshot",
            content = @Content(mediaType = "text/event-stream", schema = @Schema(implementation = TrackingService.Update.class)))
    @GetMapping(value = "/{id}/track", produces = "text/event-stream")
    public SseEmitter track(
            @RequestAttribute Actor actor, @PathVariable String id, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        return tracking.subscribe(actor, id);
    }
}
