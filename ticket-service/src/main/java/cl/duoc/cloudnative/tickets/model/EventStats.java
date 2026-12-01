package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;

public record EventStats(
        String eventId,
        String eventName,
        long totalTickets,
        long vendidos,
        long reservados,
        long cancelados,
        BigDecimal ingresosVentas,
        BigDecimal montoReservado) {}
