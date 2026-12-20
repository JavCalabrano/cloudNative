package cl.duoc.cloudnative.storage;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import software.amazon.awssdk.services.s3.S3Client;

@SpringBootTest(properties = {
        "azure.issuer=https://test.b2clogin.com/tenant/v2.0/",
        "azure.jwk-set-uri=https://test.b2clogin.com/tenant/discovery/v2.0/keys",
        "storage.s3.bucket=test-bucket"
})
@AutoConfigureMockMvc
class StorageServiceApplicationTests {

    @TempDir static Path efs;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("storage.efs.path", () -> efs.toString());
    }

    @MockitoBean S3Client s3;
    @Autowired MockMvc mvc;

    @Test
    void sinTokenResponde401() throws Exception {
        mvc.perform(get("/internal/storage/keys").param("prefix", "tickets/")).andExpect(status().isUnauthorized());
    }

    @Test
    void guardaYLeeDesdeEfs() throws Exception {
        String key = "tickets/pdf/EVT-1/user-1/abc.pdf";
        mvc.perform(put("/internal/storage/objects").param("key", key).with(jwt())
                        .contentType(MediaType.APPLICATION_PDF).content("%PDF-1.4 test".getBytes()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storage").value("EFS"));
        mvc.perform(get("/internal/storage/objects").param("key", key).with(jwt()))
                .andExpect(status().isOk())
                .andExpect(content().bytes("%PDF-1.4 test".getBytes()));
    }

    @Test
    void rechazaKeysPeligrosas() throws Exception {
        mvc.perform(get("/internal/storage/objects").param("key", "tickets/pdf/../../etc/passwd.pdf").with(jwt()))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/internal/storage/objects").param("key", "tickets/pdf/x.pdf").with(jwt())
                        .contentType(MediaType.APPLICATION_PDF).content("no es pdf".getBytes()))
                .andExpect(status().isBadRequest());
    }
}

// a