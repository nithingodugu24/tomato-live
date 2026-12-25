package com.nithingodugu.tomatolive.controller;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import com.nithingodugu.tomatolive.config.JwtConfig;
import com.nithingodugu.tomatolive.dto.Location;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tomato.eval", havingValue = "true")
public class EvalController {
    private final JdbcTemplate db;
    private final JwtConfig jwt;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Setup(@Min(0) @Max(500) int riders, @Min(0) @Max(500) int restaurants,
                        @Min(0) @Max(500) int customers, @Valid @NotNull Location near,
                        @Min(1) @Max(10) Integer riderCapacity) {}

    @PostMapping("/api/eval/actors")
    @Transactional
    public Map<String, List<Map<String, Object>>> createActors(@Valid @RequestBody Setup setup) {
        int capacity = setup.riderCapacity() == null ? 2 : setup.riderCapacity();
        return Map.of("riders", create("rider", setup.riders(), setup.near(), capacity),
                "restaurants", create("restaurant", setup.restaurants(), setup.near(), 0),
                "customers", create("customer", setup.customers(), setup.near(), 0));
    }

    private List<Map<String, Object>> create(String role, int count, Location near, int capacity) {
        List<Map<String, Object>> actors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = UUID.randomUUID().toString();
            db.update("insert into actors(id, role_name, lat, lng, capacity) values (?,?,?,?,?)",
                    id, role, near.lat(), near.lng(), capacity);
            var actor = new HashMap<String, Object>();
            actor.put("id", id);
            actor.put("token", jwt.token(id, role));
            if (capacity > 0) actor.put("capacity", capacity);
            actors.add(actor);
        }
        return actors;
    }
}
