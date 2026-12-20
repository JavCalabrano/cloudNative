package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.*;

public record EventRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String eventId,
        @NotBlank @Size(max = 100) String eventName,
        @NotNull LocalDate eventDate,
        @NotNull @DecimalMin(value = "0.01", message = "El precio unitario debe ser mayor a 0") BigDecimal unitPrice) {}