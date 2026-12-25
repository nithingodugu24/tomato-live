package com.nithingodugu.tomatolive.controller;

import com.nithingodugu.tomatolive.dto.*;
import com.nithingodugu.tomatolive.service.DispatchService;
import com.nithingodugu.tomatolive.service.LocationService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/riders/{id}")
@SecurityRequirement(name = "jwt")
@RequiredArgsConstructor
public class RiderController {
    private final LocationService locations;
    private final DispatchService dispatch;

    @PostMapping("/location")
    public LocationService.Ping updateLocation(@RequestAttribute Actor actor, @PathVariable String id,
                                               @Valid @RequestBody Location location) {
        actor.checkRider(id);
        return locations.update(id, location);
    }

    @GetMapping("/offers")
    public Map<String, List<DispatchService.Offer>> getOffers(@RequestAttribute Actor actor, @PathVariable String id) {
        actor.checkRider(id);
        return Map.of("offers", dispatch.offers(id));
    }

    @PostMapping("/offers/{offerId}/accept")
    public OrderResponse accept(@RequestAttribute Actor actor, @PathVariable String id, @PathVariable String offerId) {
        actor.checkRider(id);
        return dispatch.accept(id, offerId);
    }
}
