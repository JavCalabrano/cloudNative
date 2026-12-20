package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record PurchaseSummaryResponse(
        String orderId,
        String eventId,
        String eventName,
        LocalDate eventDate,
        String buyerName,
        String buyerEmail,
        int quantity,
        BigDecimal unitPrice,
        BigDecimal total,
        String status,
        String queueDestination,
        Instant createdAt) {}