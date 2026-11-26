package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Metadatos de un ticket. Se guardan como JSON en S3 (tickets/meta/{id}.json). */
public record Ticket(
        String id,
        String eventId,
        String eventName,
        LocalDate eventDate,
        String userId,
        String buyerName,
        String buyerEmail,
        String seat,
        BigDecimal price,
        TicketStatus status,
        String pdfKey,
        boolean uploadedToS3,
        Instant createdAt,
        Instant updatedAt) {

    public Ticket withUploaded(boolean uploaded) {
        return new Ticket(id, eventId, eventName, eventDate, userId, buyerName, buyerEmail, seat, price,
                status, pdfKey, uploaded, createdAt, Instant.now());
    }

    public Ticket apply(UpdateTicketRequest r) {
        return new Ticket(id, eventId,
                r.eventName() != null ? r.eventName() : eventName,
                r.eventDate() != null ? r.eventDate() : eventDate,
                userId,
                r.buyerName() != null ? r.buyerName() : buyerName,
                r.buyerEmail() != null ? r.buyerEmail() : buyerEmail,
                r.seat() != null ? r.seat() : seat,
                r.price() != null ? r.price() : price,
                r.status() != null ? r.status() : status,
                pdfKey, uploadedToS3, createdAt, Instant.now());
    }
}
