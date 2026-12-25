package com.nithingodugu.tomatolive.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record CreateOrderRequest(
        @NotBlank @Size(max = 36) String restaurantId,
        @Positive @Digits(integer = 10, fraction = 2) @JsonAlias("amount") BigDecimal total,
        @Valid @JsonAlias({"delivery", "dropoff", "delivery_address"}) Location deliveryLocation,
        @Size(max = 100) List<@NotNull @Valid Item> items) {

    public record Item(@Size(max = 120) String name, @Min(1) @Max(1000) @JsonAlias("qty") int quantity,
                       @Positive @Digits(integer = 8, fraction = 2) @JsonAlias("unit_price") BigDecimal price) {}
}
