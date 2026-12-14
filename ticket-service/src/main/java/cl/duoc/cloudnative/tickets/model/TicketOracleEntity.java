package cl.duoc.cloudnative.tickets.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import jakarta.persistence.*;

@Entity
@Table(name = "TICKETS_PROCESADOS_S8")
public class TicketOracleEntity {

    @Id
    @Column(name = "TICKET_ID", length = 64)
    private String id;

    @Column(name = "EVENT_ID", length = 64)
    private String eventId;

    @Column(name = "EVENT_NAME", length = 150)
    private String eventName;

    @Column(name = "EVENT_DATE")
    private LocalDate eventDate;

    @Column(name = "USER_ID", length = 64)
    private String userId;

    @Column(name = "BUYER_NAME", length = 120)
    private String buyerName;

    @Column(name = "BUYER_EMAIL", length = 120)
    private String buyerEmail;

    @Column(name = "SEAT", length = 30)
    private String seat;

    @Column(name = "PRICE", precision = 10, scale = 2)
    private BigDecimal price;

    @Column(name = "STATUS", length = 30)
    private String status;

    @Column(name = "PDF_KEY", length = 255)
    private String pdfKey;

    @Column(name = "CONSUMED_AT")
    private Instant consumedAt;

    public TicketOracleEntity() {}

    public static TicketOracleEntity fromTicket(Ticket t) {
        TicketOracleEntity e = new TicketOracleEntity();
        e.id = t.id();
        e.eventId = t.eventId();
        e.eventName = t.eventName();
        e.eventDate = t.eventDate();
        e.userId = t.userId();
        e.buyerName = t.buyerName();
        e.buyerEmail = t.buyerEmail();
        e.seat = t.seat();
        e.price = t.price();
        e.status = t.status() != null ? t.status().name() : "RESERVADO";
        e.pdfKey = t.pdfKey();
        e.consumedAt = Instant.now();
        return e;
    }

    // Getters
    public String getId() { return id; }
    public String getEventId() { return eventId; }
    public String getEventName() { return eventName; }
    public LocalDate getEventDate() { return eventDate; }
    public String getUserId() { return userId; }
    public String getBuyerName() { return buyerName; }
    public String getBuyerEmail() { return buyerEmail; }
    public String getSeat() { return seat; }
    public BigDecimal getPrice() { return price; }
    public String getStatus() { return status; }
    public String getPdfKey() { return pdfKey; }
    public Instant getConsumedAt() { return consumedAt; }
}