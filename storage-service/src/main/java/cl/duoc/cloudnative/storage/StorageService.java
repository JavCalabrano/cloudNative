package cl.duoc.cloudnative.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

/**
 * Almacenamiento en dos capas:
 *  - EFS (/mnt/efs): copia local persistente, donde queda el ticket recién generado.
 *  - S3: almacenamiento definitivo en la nube.
 * Las keys tienen la forma tickets/meta/{id}.json o tickets/pdf/{evento}/{usuario}/{id}.pdf
 */
@Service
public class StorageService {

    private static final Logger log = LoggerFactory.getLogger(StorageService.class);
    private static final String KEY_REGEX = "tickets/(meta|pdf)/[A-Za-z0-9_/-]+\\.(json|pdf)";
    private static final String PREFIX_REGEX = "tickets/[A-Za-z0-9_/-]*";

    private final S3Client s3;
    private final String bucket;
    private final Path efsRoot;

    public StorageService(S3Client s3,
                          @Value("${storage.s3.bucket}") String bucket,
                          @Value("${storage.efs.path}") String efsPath) {
        this.s3 = s3;
        this.bucket = bucket;
        this.efsRoot = Path.of(efsPath).toAbsolutePath().normalize();
    }

    /** Guarda en EFS y, si toS3 es true, también en S3. */
    public Map<String, Object> put(String key, byte[] data, boolean toS3) throws IOException {
        checkKey(key);
        if (data.length == 0 || data.length > 10 * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Archivo vacío o mayor a 10 MB");
        }
        if (key.endsWith(".pdf") && !isPdf(data)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El archivo no es un PDF");
        }
        Path file = efsPath(key);
        Files.createDirectories(file.getParent());
        Files.write(file, data);
        log.info("[EFS] Guardado {}", file);
        if (toS3) {
            putS3(key, data);
        }
        return result(key, toS3);
    }

    /** Sube a S3 un archivo que ya existe en EFS. */
    public Map<String, Object> upload(String key) throws IOException {
        checkKey(key);
        Path file = efsPath(key);
        if (!Files.exists(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe en EFS: " + key);
        }
        putS3(key, Files.readAllBytes(file));
        return result(key, true);
    }

    /** Lee desde EFS; si no está, desde S3 (y rehidrata EFS). */
    public byte[] get(String key) {
        checkKey(key);
        Path file = efsPath(key);
        try {
            if (Files.exists(file)) {
                return Files.readAllBytes(file);
            }
        } catch (IOException e) {
            log.warn("No se pudo leer {} desde EFS, se intenta S3", file, e);
        }
        try {
            byte[] data = s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
            try {
                Files.createDirectories(file.getParent());
                Files.write(file, data);
            } catch (IOException ignored) {
                // la rehidratación de EFS no debe bloquear la descarga
            }
            return data;
        } catch (NoSuchKeyException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No encontrado: " + key);
        }
    }

    public void delete(String key) throws IOException {
        checkKey(key);
        Files.deleteIfExists(efsPath(key));
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        log.info("[EFS+S3] Eliminado {}", key);
    }

    public List<Map<String, Object>> list(String prefix) {
        if (!prefix.matches(PREFIX_REGEX)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prefijo inválido");
        }
        ListObjectsV2Request request = ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).build();
        List<Map<String, Object>> out = new ArrayList<>();
        for (ListObjectsV2Response page : s3.listObjectsV2Paginator(request)) {
            for (S3Object o : page.contents()) {
                out.add(Map.of("key", o.key(), "sizeBytes", o.size(), "lastModified", o.lastModified().toString()));
            }
        }
        return out;
    }

    private void putS3(String key, byte[] data) {
        String type = key.endsWith(".pdf") ? "application/pdf" : "application/json";
        s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(type).build(),
                RequestBody.fromBytes(data));
        log.info("[S3] Subido s3://{}/{}", bucket, key);
    }

    private Map<String, Object> result(String key, boolean inS3) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("key", key);
        r.put("efsPath", efsPath(key).toString());
        r.put("s3", inS3 ? "s3://" + bucket + "/" + key : null);
        r.put("storage", inS3 ? "EFS+S3" : "EFS");
        return r;
    }

    private Path efsPath(String key) {
        Path p = efsRoot.resolve(key).normalize();
        if (!p.startsWith(efsRoot)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Key inválida");
        }
        return p;
    }

    private static void checkKey(String key) {
        if (key == null || !key.matches(KEY_REGEX)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Key inválida");
        }
    }

    private static boolean isPdf(byte[] data) {
        return data.length > 5 && Arrays.equals(Arrays.copyOf(data, 5), new byte[]{'%', 'P', 'D', 'F', '-'});
    }
}
