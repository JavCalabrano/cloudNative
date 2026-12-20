package cl.duoc.cloudnative.tickets.model;

import jakarta.validation.constraints.*;

public record PurchaseRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String eventId,
        @NotBlank @Size(max = 80) String buyerName,
        @NotBlank @Email String buyerEmail,
        @Min(value = 1, message = "La cantidad debe ser al menos 1") int quantity) {}