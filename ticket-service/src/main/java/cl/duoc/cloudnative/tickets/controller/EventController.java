package cl.duoc.cloudnative.tickets.controller;

import java.util.List;

import cl.duoc.cloudnative.tickets.service.EventService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import cl.duoc.cloudnative.tickets.model.*;
import jakarta.validation.Valid;

/**
 * Endpoints para catálogo de eventos y compra con resumen de entradas.
 */
@RestController
@RequestMapping("/api")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    /** Agrega un nuevo evento disponible (solo ADMIN). */
    @PostMapping("/events")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<EventRequest> createEvent(@Valid @RequestBody EventRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(eventService.createEvent(request));
    }

    /** Lista los eventos disponibles con nombre, fecha y precio unitario. */
    @GetMapping("/events")
    @PreAuthorize("hasAnyRole('ADMIN','CLIENTE')")
    public List<EventRequest> listEvents() {
        return eventService.listEvents();
    }

    /** Selecciona un evento y cantidad de entradas, devuelve resumen y encola en RabbitMQ. */
    @PostMapping("/tickets/purchase")
    @PreAuthorize("hasAnyRole('ADMIN','CLIENTE')")
    public ResponseEntity<PurchaseSummaryResponse> purchase(@Valid @RequestBody PurchaseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(eventService.purchase(request));
    }
}