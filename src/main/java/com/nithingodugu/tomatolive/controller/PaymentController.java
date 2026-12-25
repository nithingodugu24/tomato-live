package com.nithingodugu.tomatolive.controller;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nithingodugu.tomatolive.service.PaymentService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
public class PaymentController {
    private static final Pattern SIGNATURE = Pattern.compile("t=([0-9]{1,12}),v1=([a-fA-F0-9]{64})");
    private final ObjectMapper mapper;
    private final Validator validator;
    private final PaymentService payments;

    @Value("${tomato.webhook}")
    private String secret;

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Data(@NotBlank @Size(max = 36) String orderId, @NotNull @Positive BigDecimal amount) {}
    public record Event(@NotBlank @Size(max = 160) String id, @NotBlank String type, @NotNull @Valid Data data) {}

    @PostMapping(value = "/api/payments/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    @io.swagger.v3.oas.annotations.parameters.RequestBody(content =
            @Content(schema = @Schema(implementation = Event.class)))
    public Map<String, Boolean> webhook(@RequestHeader("X-Signature") String signature, @RequestBody byte[] body)
            throws GeneralSecurityException {
        if (!verify(signature, body)) throw new ResponseStatusException(UNAUTHORIZED, "Invalid or stale signature");
        Event event;
        try {
            event = mapper.readValue(body, Event.class);
        } catch (IOException e) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid event body");
        }
        if (event == null || !validator.validate(event).isEmpty() || !"payment.succeeded".equals(event.type()))
            throw new ResponseStatusException(BAD_REQUEST, "Invalid payment event");
        payments.pay(event.id(), event.data().orderId(), event.data().amount());
        return Map.of("paid", true);
    }

    private boolean verify(String header, byte[] body) throws GeneralSecurityException {
        var match = SIGNATURE.matcher(header);
        if (secret.isBlank() || !match.matches()) return false;
        long sent = Long.parseLong(match.group(1));
        if (Math.abs(Instant.now().getEpochSecond() - sent) > 300) return false;

        // Verify the exact bytes before parsing JSON. Even a space changes the signature.
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(UTF_8), "HmacSHA256"));
        mac.update((match.group(1) + ".").getBytes(UTF_8));
        return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(match.group(2)));
    }
}
