package cl.duoc.cloudnative.tickets.controller;

import java.util.List;
import java.util.Map;

import cl.duoc.cloudnative.tickets.service.TicketService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import cl.duoc.cloudnative.tickets.model.*;
import jakarta.validation.Valid;

/**
 * Roles (vienen del JWT de Azure):
 *  - ADMIN: todo.
 *  - CLIENTE: genera, sube, lista y descarga solo sus propios tickets.
 */
@RestController
@RequestMapping("/api/tickets")
@PreAuthorize("hasAnyRole('ADMIN','CLIENTE')")
public class TicketController {

    private final TicketService service;

    public TicketController(TicketService service) {
        this.service = service;
    }

    /** Generar ticket (PDF + metadatos). */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Ticket> create(@Valid @RequestBody CreateTicketRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    // <--- Endpoint adicional consumidor de Cola 1 hacia Oracle Cloud ---
    @PostMapping("/consume")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<?> consumeQueue() {
        return ResponseEntity.ok(service.consumeQueueAndSaveToOracle());
    }

    /** Subir el PDF del ticket a S3. */
    @PostMapping("/{id}/upload")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> upload(@PathVariable String id) {
        return service.upload(id);
    }

    /** Listar tickets, filtrando por usuario y/o evento. */
    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<Ticket> list(@RequestParam(required = false) String userId,
                             @RequestParam(required = false) String eventId) {
        return service.list(userId, eventId);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Ticket get(@PathVariable String id) {
        return service.get(id);
    }

    /** Descargar el PDF de un ticket. */
    @GetMapping("/{id}/download")
    @PreAuthorize("hasAnyRole('CLIENTE','ADMIN')")
    public ResponseEntity<byte[]> download(@PathVariable String id) {
        return file(service.downloadPdf(id), "ticket-" + id + ".pdf", MediaType.APPLICATION_PDF);
    }

    /** Descargar en ZIP todos los tickets de un usuario o de un evento. */
    @GetMapping("/download")
    @PreAuthorize("hasAnyRole('CLIENTE','ADMIN')")
    public ResponseEntity<byte[]> downloadZip(@RequestParam(required = false) String userId,
                                              @RequestParam(required = false) String eventId) {
        String name = "tickets-" + (eventId != null ? eventId : userId) + ".zip";
        return file(service.downloadZip(userId, eventId), name, MediaType.parseMediaType("application/zip"));
    }

    /** Modificar detalles del ticket. */
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public Ticket update(@PathVariable String id, @Valid @RequestBody UpdateTicketRequest request) {
        return service.update(id, request);
    }

    /** Eliminar un ticket (PDF en EFS/S3 + metadatos). */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@PathVariable String id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    /** Estadísticas de ventas y reservas de todos los eventos. */
    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public List<EventStats> stats() {
        return service.stats();
    }

    /** Estadísticas de ventas y reservas de un evento. */
    @GetMapping("/stats/{eventId}")
    @PreAuthorize("hasRole('ADMIN')")
    public EventStats stats(@PathVariable String eventId) {
        return service.stats(eventId);
    }

    private static ResponseEntity<byte[]> file(byte[] data, String name, MediaType type) {
        return ResponseEntity.ok()
                .contentType(type)
                .contentLength(data.length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(data);
    }
}
