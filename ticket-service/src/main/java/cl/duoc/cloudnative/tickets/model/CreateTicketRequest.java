package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.*;

/**
 * userId solo lo usa un ADMIN para generar tickets a nombre de otro usuario.
 * Para un CLIENTE se toma siempre del token (claim oid/sub).
 */
public record CreateTicketRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String eventId,
        @NotBlank @Size(max = 100) String eventName,
        @NotNull LocalDate eventDate,
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String userId,
        @NotBlank @Size(max = 80) String buyerName,
        @NotBlank @Email String buyerEmail,
        @NotBlank @Size(max = 20) String seat,
        @NotNull @DecimalMin("0") BigDecimal price,
        TicketStatus status) {}
