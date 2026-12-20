package cl.duoc.cloudnative.tickets.service;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import cl.duoc.cloudnative.tickets.security.CurrentUser;

/**
 * Cliente HTTP hacia storage-service. Reenvía el mismo JWT que trajo la petición,
 * así storage-service también valida el token (ninguna llamada queda sin autenticar).
 */
@Component
public class StorageClient {

    private final RestClient http;

    public StorageClient(@Value("${storage.service.url}") String baseUrl) {
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .requestInterceptor((req, body, exec) -> {
                    req.getHeaders().setBearerAuth(CurrentUser.get().token());
                    return exec.execute(req, body);
                })
                .build();
    }

    /** target = "local" (solo EFS) o "s3" (EFS + S3). */
    public void put(String key, byte[] data, MediaType type, String target) {
        http.put().uri(u -> u.path("/internal/storage/objects").queryParam("key", key).queryParam("target", target).build())
            .contentType(type).body(data).retrieve().toBodilessEntity();
    }

    /** Sube a S3 un archivo que ya está en EFS. */
    public Map<String, Object> uploadToS3(String key) {
        return http.post().uri(u -> u.path("/internal/storage/objects/upload").queryParam("key", key).build())
                   .retrieve().body(new ParameterizedTypeReference<>() {});
    }

    public byte[] get(String key) {
        return http.get().uri(u -> u.path("/internal/storage/objects").queryParam("key", key).build())
                   .retrieve().body(byte[].class);
    }

    public void delete(String key) {
        http.delete().uri(u -> u.path("/internal/storage/objects").queryParam("key", key).build())
            .retrieve().toBodilessEntity();
    }

    public List<String> listKeys(String prefix) {
        List<Map<String, Object>> items = http.get()
                .uri(u -> u.path("/internal/storage/keys").queryParam("prefix", prefix).build())
                .retrieve().body(new ParameterizedTypeReference<>() {});
        return items == null ? List.of() : items.stream().map(i -> String.valueOf(i.get("key"))).toList();
    }
}
