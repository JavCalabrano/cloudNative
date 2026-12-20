package cl.duoc.cloudnative.tickets.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import cl.duoc.cloudnative.tickets.config.RabbitMQConfig;
import cl.duoc.cloudnative.tickets.model.*;

/**
 * Gestión del catálogo de eventos y cálculo de resumen de compra.
 * Actúa junto a TicketService como parte de la capa BFF orquestando el envío
 * de órdenes de compra hacia RabbitMQ.
 */
@Service
public class EventService {

    private final Map<String, EventRequest> events = new ConcurrentHashMap<>();
    private final RabbitTemplate rabbitTemplate;

    public EventService(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
        // Eventos precargados para pruebas inmediatas
        events.put("EVT-2026-01", new EventRequest(
                "EVT-2026-01", "Festival Cloud Native", LocalDate.of(2026, 12, 28), new BigDecimal("25000")));
        events.put("EVT-2026-02", new EventRequest(
                "EVT-2026-02", "Conferencia DevOps Chile", LocalDate.of(2027, 1, 15), new BigDecimal("18000")));
    }

    /** Agrega o actualiza un evento en el catálogo disponible. */
    public EventRequest createEvent(EventRequest request) {
        events.put(request.eventId(), request);
        return request;
    }

    /** Lista todos los eventos disponibles ordenados por fecha. */
    public List<EventRequest> listEvents() {
        return events.values().stream()
                .sorted(Comparator.comparing(EventRequest::eventDate))
                .toList();
    }

    /**
     * Calcula el resumen de compra (cantidad, precio unitario y total)
     * y publica la orden en la Cola 1 de RabbitMQ.
     */
    public PurchaseSummaryResponse purchase(PurchaseRequest request) {
        EventRequest event = events.get(request.eventId());
        if (event == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento no encontrado: " + request.eventId());
        }

        BigDecimal total = event.unitPrice().multiply(BigDecimal.valueOf(request.quantity()));
        String orderId = UUID.randomUUID().toString();
        PurchaseSummaryResponse summary = new PurchaseSummaryResponse(
                orderId,
                event.eventId(),
                event.eventName(),
                event.eventDate(),
                request.buyerName(),
                request.buyerEmail(),
                request.quantity(),
                event.unitPrice(),
                total,
                "EN_PROCESO",
                RabbitMQConfig.QUEUE_TICKETS,
                Instant.now());

        try {
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_TICKETS, summary);
        } catch (Exception ex) {
            Map<String, Object> errorPayload = new LinkedHashMap<>();
            errorPayload.put("timestamp", Instant.now().toString());
            errorPayload.put("error", "Error al encolar compra: " + ex.getMessage());
            errorPayload.put("order", summary);
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_ERRORS, errorPayload);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Error al enviar compra a RabbitMQ; derivada a cola de errores", ex);
        }
        return summary;
    }
}