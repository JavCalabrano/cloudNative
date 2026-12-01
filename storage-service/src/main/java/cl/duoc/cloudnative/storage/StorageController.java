package cl.duoc.cloudnative.storage;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** API interna (solo la consume ticket-service). También exige JWT válido. */
@RestController
@RequestMapping("/internal/storage")
public class StorageController {

    private final StorageService service;

    public StorageController(StorageService service) {
        this.service = service;
    }

    /** target=local guarda solo en EFS; target=s3 guarda en EFS y S3. */
    @PutMapping("/objects")
    public Map<String, Object> put(@RequestParam String key,
                                   @RequestParam(defaultValue = "local") String target,
                                   @RequestBody byte[] data) throws IOException {
        return service.put(key, data, "s3".equalsIgnoreCase(target));
    }

    @PostMapping("/objects/upload")
    public Map<String, Object> upload(@RequestParam String key) throws IOException {
        return service.upload(key);
    }

    @GetMapping("/objects")
    public ResponseEntity<byte[]> get(@RequestParam String key) {
        byte[] data = service.get(key);
        MediaType type = key.endsWith(".pdf") ? MediaType.APPLICATION_PDF : MediaType.APPLICATION_JSON;
        return ResponseEntity.ok().contentType(type).contentLength(data.length).body(data);
    }

    @DeleteMapping("/objects")
    public ResponseEntity<Void> delete(@RequestParam String key) throws IOException {
        service.delete(key);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/keys")
    public List<Map<String, Object>> keys(@RequestParam String prefix) {
        return service.list(prefix);
    }
}
