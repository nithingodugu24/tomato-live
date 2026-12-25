package com.nithingodugu.tomatolive.controller;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.nithingodugu.tomatolive.dto.Actor;
import com.nithingodugu.tomatolive.service.SupportService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/support")
@RequiredArgsConstructor
@SecurityRequirement(name = "jwt")
public class SupportController {
    private final SupportService support;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Question(@NotBlank @Size(max = 36) String orderId,
                           @NotBlank @Size(max = 500) @JsonAlias("message") String question) {}

    @PostMapping("/ask")
    public SupportService.Answer ask(@RequestAttribute Actor actor, @Valid @RequestBody Question request) {
        return support.ask(actor, request.orderId(), request.question());
    }

    @GetMapping("/delays/{id}")
    public SupportService.Answer delay(@RequestAttribute Actor actor, @PathVariable String id) {
        actor.require("admin");
        return support.ask(actor, id, "Why is it late?");
    }
}
