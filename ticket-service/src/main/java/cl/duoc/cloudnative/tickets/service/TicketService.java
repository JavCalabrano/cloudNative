package cl.duoc.cloudnative.tickets.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import cl.duoc.cloudnative.tickets.config.RabbitMQConfig;
import cl.duoc.cloudnative.tickets.repository.TicketOracleRepository;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import cl.duoc.cloudnative.tickets.model.*;
import cl.duoc.cloudnative.tickets.security.CurrentUser;

/**
 * Servicio orquestador (rol BFF) para la gestión de tickets.
 * Coordina la validación de negocio, la generación y almacenamiento de PDFs/metadatos
 * en {@link StorageClient}, la publicación/consumo de mensajes en RabbitMQ
 * y la persistencia final en Oracle Autonomous Database.
 */
@Service
public class TicketService {

    private static final String META_PREFIX = "tickets/meta/";

    private final StorageClient storage;
    private final PdfGenerator pdf;
    private final ObjectMapper json;
    private final RabbitTemplate rabbitTemplate;
    private final TicketOracleRepository oracleRepository;

    public TicketService(StorageClient storage, PdfGenerator pdf, ObjectMapper json,
                         RabbitTemplate rabbitTemplate, TicketOracleRepository oracleRepository) {
        this.storage = storage;
        this.pdf = pdf;
        this.json = json;
        this.rabbitTemplate = rabbitTemplate;
        this.oracleRepository = oracleRepository;
    }

    // ---------- Generar ----------

    /**
     * Productor principal de tickets.
     * Valida el precio, genera el PDF en EFS, guarda la metadata en S3 y publica el ticket
     * en la Cola 1 ({@code cola.tickets.procesar}). Si ocurre cualquier error de validación
     * o infraestructura, deriva el detalle y el ticket a la Cola 2 ({@code cola.tickets.errores})
     * y responde 422 Unprocessable Entity.
     */
    public Ticket create(CreateTicketRequest r) {
        CurrentUser user = CurrentUser.get();
        String userId = user.admin() && r.userId() != null ? r.userId() : user.id();
        if (userId == null || !userId.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "userId inválido");
        }
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        Ticket t = new Ticket(id, r.eventId(), r.eventName(), r.eventDate(), userId, r.buyerName(),
                r.buyerEmail(), r.seat(), r.price(), r.status() != null ? r.status() : TicketStatus.RESERVADO,
                "tickets/pdf/" + r.eventId() + "/" + userId + "/" + id + ".pdf", false, now, now);
        try {
            // Simulamos validación de negocio para poder probar Cola 2 fácilmente (ej: precio <= 0)
            if (r.price() == null || r.price().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("El precio del ticket debe ser mayor a 0");
            }
            storage.put(t.pdfKey(), pdf.generate(t), MediaType.APPLICATION_PDF, "local");
            saveMeta(t);
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_TICKETS, t);
        } catch (Exception ex) {
            Map<String, Object> errorPayload = new LinkedHashMap<>();
            errorPayload.put("timestamp", Instant.now().toString());
            errorPayload.put("error", ex.getMessage());
            errorPayload.put("ticket", t);
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_ERRORS, errorPayload);
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Error procesando ticket; enviado a cola de errores: " + ex.getMessage(), ex);
        }
        return t;
    }

    /**
     * Consumidor bajo demanda de la Cola 1 ({@code cola.tickets.procesar}).
     * Extrae todos los mensajes pendientes hasta vaciar la cola, los transforma a entidad JPA
     * y los persiste en Oracle Cloud (tabla TICKETS_PROCESADOS_S8). Si un registro falla al
     * guardarse en la base de datos, se reenvía a la Cola 2 ({@code cola.tickets.errores}).
     *
     * @return resumen con la cantidad y el listado de tickets guardados en Oracle.
     */
    public Map<String, Object> consumeQueueAndSaveToOracle() {
        List<TicketOracleEntity> savedTickets = new ArrayList<>();
        Object message;

        while ((message = rabbitTemplate.receiveAndConvert(RabbitMQConfig.QUEUE_TICKETS)) != null) {
            Ticket ticket = json.convertValue(message, Ticket.class);
            try {
                TicketOracleEntity entity = TicketOracleEntity.fromTicket(ticket);
                savedTickets.add(oracleRepository.save(entity));
            } catch (Exception ex) {
                // Si falla al guardar en Oracle, también lo mandamos a la Cola 2 (errores)
                Map<String, Object> errorPayload = Map.of(
                        "timestamp", Instant.now().toString(),
                        "error", "Fallo al persistir en Oracle: " + ex.getMessage(),
                        "ticket", ticket
                );
                rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_ERRORS, errorPayload);
            }
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("mensaje", "Consumo de Cola 1 finalizado");
        response.put("cantidadGuardadaEnOracle", savedTickets.size());
        response.put("tickets", savedTickets);
        return response;
    }

    // ---------- Subir a S3 ----------

    public Map<String, Object> upload(String id) {
        Ticket t = findAllowed(id);
        Map<String, Object> result = new LinkedHashMap<>(storage.uploadToS3(t.pdfKey()));
        Ticket updated = t.withUploaded(true);
        saveMeta(updated);
        rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_TICKETS, updated);
        result.put("ticket", updated);
        return result;
    }


    // ---------- Consultar / descargar ----------

    public Ticket get(String id) {
        return findAllowed(id);
    }

    public List<Ticket> list(String userId, String eventId) {
        CurrentUser user = CurrentUser.get();
        String effectiveUser = user.admin() ? userId : user.id();
        Predicate<Ticket> filter = t -> (effectiveUser == null || t.userId().equals(effectiveUser))
                && (eventId == null || t.eventId().equals(eventId));
        return all().stream().filter(filter)
                .sorted(Comparator.comparing(Ticket::createdAt))
                .toList();
    }

    public byte[] downloadPdf(String id) {
        return storage.get(findAllowed(id).pdfKey());
    }

    /** ZIP con todos los PDF de un usuario o de un evento. */
    public byte[] downloadZip(String userId, String eventId) {
        if (userId == null && eventId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica userId o eventId");
        }
        List<Ticket> tickets = list(userId, eventId);
        if (tickets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No hay tickets para ese filtro");
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Ticket t : tickets) {
                zip.putNextEntry(new ZipEntry(t.eventId() + "/ticket-" + t.id() + ".pdf"));
                zip.write(storage.get(t.pdfKey()));
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---------- Modificar / eliminar ----------

    public Ticket update(String id, UpdateTicketRequest r) {
        Ticket updated = find(id).apply(r);
        try {
        // Regeneramos el PDF con los datos nuevos (y lo re-subimos a S3 si ya estaba allá)
            storage.put(updated.pdfKey(), pdf.generate(updated), MediaType.APPLICATION_PDF,
                updated.uploadedToS3() ? "s3" : "local");
            saveMeta(updated);
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_TICKETS, updated);
        } catch (Exception ex) {
            rabbitTemplate.convertAndSend(RabbitMQConfig.QUEUE_ERRORS, Map.of(
                    "timestamp", Instant.now().toString(),
                    "error", ex.getMessage(),
                    "ticket", updated
            ));
            throw ex;
        }
        return updated;
    }

    public void delete(String id) {
        Ticket t = find(id);
        storage.delete(t.pdfKey());
        storage.delete(metaKey(id));
    }

    // ---------- Estadísticas ----------

    public List<EventStats> stats() {
        return all().stream()
                .collect(Collectors.groupingBy(Ticket::eventId, TreeMap::new, Collectors.toList()))
                .values().stream().map(TicketService::toStats).toList();
    }

    public EventStats stats(String eventId) {
        List<Ticket> tickets = all().stream().filter(t -> t.eventId().equals(eventId)).toList();
        if (tickets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Evento sin tickets: " + eventId);
        }
        return toStats(tickets);
    }

    private static EventStats toStats(List<Ticket> tickets) {
        Ticket last = tickets.stream().max(Comparator.comparing(Ticket::updatedAt)).orElseThrow();
        long vendidos = count(tickets, TicketStatus.VENDIDO);
        long reservados = count(tickets, TicketStatus.RESERVADO);
        long cancelados = count(tickets, TicketStatus.CANCELADO);
        return new EventStats(last.eventId(), last.eventName(), tickets.size(), vendidos, reservados, cancelados,
                sum(tickets, TicketStatus.VENDIDO), sum(tickets, TicketStatus.RESERVADO));
    }

    private static long count(List<Ticket> tickets, TicketStatus s) {
        return tickets.stream().filter(t -> t.status() == s).count();
    }

    private static BigDecimal sum(List<Ticket> tickets, TicketStatus s) {
        return tickets.stream().filter(t -> t.status() == s).map(Ticket::price).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ---------- Persistencia (JSON en S3 vía storage-service) ----------

    private List<Ticket> all() {
        return storage.listKeys(META_PREFIX).stream()
                .filter(k -> k.endsWith(".json"))
                .map(k -> read(storage.get(k)))
                .toList();
    }

    private Ticket find(String id) {
        if (!id.matches("[a-f0-9-]{36}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Id de ticket inválido");
        }
        try {
            return read(storage.get(metaKey(id)));
        } catch (HttpClientErrorException.NotFound e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket no encontrado: " + id);
        }
    }

    /** Un CLIENTE solo puede ver/subir sus propios tickets; un ADMIN, todos. */
    private Ticket findAllowed(String id) {
        Ticket t = find(id);
        CurrentUser user = CurrentUser.get();
        if (!user.admin() && !t.userId().equals(user.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "El ticket no te pertenece");
        }
        return t;
    }

    private void saveMeta(Ticket t) {
        try {
            storage.put(metaKey(t.id()), json.writeValueAsBytes(t), MediaType.APPLICATION_JSON, "s3");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Ticket read(byte[] data) {
        try {
            return json.readValue(data, Ticket.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String metaKey(String id) {
        return META_PREFIX + id + ".json";
    }
}
