package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.*;

/** Todos los campos son opcionales: solo se cambia lo que venga en el body. */
public record UpdateTicketRequest(
        @Size(min = 1, max = 100) String eventName,
        LocalDate eventDate,
        @Size(min = 1, max = 80) String buyerName,
        @Email String buyerEmail,
        @Size(min = 1, max = 20) String seat,
        @DecimalMin("0") BigDecimal price,
        TicketStatus status) {}
