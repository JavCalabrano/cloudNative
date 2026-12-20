package cl.duoc.cloudnative.tickets.config;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;

/** Traduce los errores de storage-service a respuestas claras para el cliente. */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(RestClientResponseException.class)
    ProblemDetail storageError(RestClientResponseException e) {
        HttpStatusCode status = e.getStatusCode();
        if (status.value() == 404) {
            return ProblemDetail.forStatusAndDetail(status, "Recurso no encontrado en el almacenamiento");
        }
        return ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(502),
                "storage-service respondió " + status.value());
    }

    @ExceptionHandler(ResourceAccessException.class)
    ProblemDetail storageDown(ResourceAccessException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(503), "storage-service no disponible");
    }
}
