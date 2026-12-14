package cl.duoc.cloudnative.tickets;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "azure.issuer=https://test.b2clogin.com/tenant/v2.0/",
        "azure.jwk-set-uri=https://test.b2clogin.com/tenant/discovery/v2.0/keys",
        "storage.service.url=http://localhost:1",
        // <--- AGREGADO: H2 en memoria y desactivar healthcheck de RabbitMQ en tests --->
        "spring.datasource.url=jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "management.health.rabbit.enabled=false"
})
@AutoConfigureMockMvc
class TicketControllerTests {

    @MockitoBean RabbitTemplate rabbitTemplate;

    /** storage-service falso en memoria. */
    static class FakeStorage extends StorageClient {
        final Map<String, byte[]> efs = new ConcurrentHashMap<>();
        final Set<String> s3 = ConcurrentHashMap.newKeySet();

        FakeStorage() { super("http://localhost:1"); }

        @Override public void put(String key, byte[] data, MediaType type, String target) {
            efs.put(key, data);
            if ("s3".equals(target)) s3.add(key);
        }
        @Override public Map<String, Object> uploadToS3(String key) {
            s3.add(key);
            return Map.of("key", key, "storage", "EFS+S3");
        }
        @Override public byte[] get(String key) {
            byte[] d = efs.get(key);
            if (d == null) throw HttpClientErrorException.create(HttpStatus.NOT_FOUND, "nf", null, null, null);
            return d;
        }
        @Override public void delete(String key) { efs.remove(key); s3.remove(key); }
        @Override public List<String> listKeys(String prefix) {
            return s3.stream().filter(k -> k.startsWith(prefix)).toList();
        }
    }

    @TestConfiguration
    static class Config {
        @Bean @Primary FakeStorage fakeStorage() { return new FakeStorage(); }
    }

    @Autowired MockMvc mvc;
    @Autowired FakeStorage storage;
    @Autowired ObjectMapper json;

    @BeforeEach
    void clean() { storage.efs.clear(); storage.s3.clear(); }

    static RequestPostProcessor admin() {
        return jwt().jwt(j -> j.claim("oid", "admin-1")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    static RequestPostProcessor cliente(String id) {
        return jwt().jwt(j -> j.claim("oid", id)).authorities(new SimpleGrantedAuthority("ROLE_CLIENTE"));
    }

    static String body(String eventId, String status, int price) {
        return """
            {"eventId":"%s","eventName":"Concierto Rock","eventDate":"2026-12-20","buyerName":"Ana Pérez",
             "buyerEmail":"ana@test.cl","seat":"A-12","price":%d,"status":"%s"}
            """.formatted(eventId, price, status);
    }

    String create(RequestPostProcessor who, String eventId, String status, int price) throws Exception {
        String res = mvc.perform(post("/api/tickets").with(who).contentType(MediaType.APPLICATION_JSON)
                        .content(body(eventId, status, price)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asText();
    }

    @Test
    void sinTokenResponde401() throws Exception {
        mvc.perform(get("/api/tickets")).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSinRolResponde403() throws Exception {
        mvc.perform(get("/api/tickets").with(jwt())).andExpect(status().isForbidden());
    }

    @Test
    void healthEsPublico() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void flujoCompletoDelAdmin() throws Exception {
        String id = create(admin(), "EVT-1", "VENDIDO", 15000);
        create(admin(), "EVT-1", "RESERVADO", 10000);

        // Generado: PDF en EFS, aún no en S3
        mvc.perform(get("/api/tickets/" + id).with(admin()))
                .andExpect(jsonPath("$.uploadedToS3").value(false))
                .andExpect(jsonPath("$.userId").value("admin-1"));

        // Subir a S3
        mvc.perform(post("/api/tickets/" + id + "/upload").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticket.uploadedToS3").value(true));

        // Descargar PDF
        mvc.perform(get("/api/tickets/" + id + "/download").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", containsString("ticket-" + id + ".pdf")));

        // Descargar ZIP por evento
        mvc.perform(get("/api/tickets/download").param("eventId", "EVT-1").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"));

        // Modificar
        mvc.perform(put("/api/tickets/" + id).with(admin()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"seat\":\"B-7\",\"status\":\"CANCELADO\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seat").value("B-7"))
                .andExpect(jsonPath("$.status").value("CANCELADO"))
                .andExpect(jsonPath("$.eventName").value("Concierto Rock"));

        // Estadísticas
        mvc.perform(get("/api/tickets/stats/EVT-1").with(admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTickets").value(2))
                .andExpect(jsonPath("$.reservados").value(1))
                .andExpect(jsonPath("$.cancelados").value(1))
                .andExpect(jsonPath("$.montoReservado").value(10000));

        // Eliminar
        mvc.perform(delete("/api/tickets/" + id).with(admin())).andExpect(status().isNoContent());
        mvc.perform(get("/api/tickets/" + id).with(admin())).andExpect(status().isNotFound());
        mvc.perform(get("/api/tickets").param("eventId", "EVT-1").with(admin()))
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void clienteSoloVeSusTickets() throws Exception {
        String propio = create(cliente("user-a"), "EVT-2", "VENDIDO", 5000);
        String ajeno = create(cliente("user-b"), "EVT-2", "VENDIDO", 5000);

        String res = mvc.perform(get("/api/tickets").param("userId", "user-b").with(cliente("user-a")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode list = json.readTree(res);
        org.assertj.core.api.Assertions.assertThat(list).hasSize(1);
        org.assertj.core.api.Assertions.assertThat(list.get(0).get("id").asText()).isEqualTo(propio);

        mvc.perform(get("/api/tickets/" + ajeno + "/download").with(cliente("user-a")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/tickets/" + propio + "/download").with(cliente("user-a")))
                .andExpect(status().isOk());
    }

    @Test
    void clienteNoPuedeModificarEliminarNiVerEstadisticas() throws Exception {
        String id = create(cliente("user-a"), "EVT-3", "RESERVADO", 1000);
        mvc.perform(put("/api/tickets/" + id).with(cliente("user-a")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"seat\":\"Z-1\"}")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/tickets/" + id).with(cliente("user-a"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/tickets/stats").with(cliente("user-a"))).andExpect(status().isForbidden());
    }

    @Test
    void validaElBody() throws Exception {
        mvc.perform(post("/api/tickets").with(admin()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventId\":\"../x\"}")).andExpect(status().isBadRequest());
    }
}
