package cl.tupolera.sales.dto;

import java.time.Instant;

public record MensajeContactoResponse(Long id, String estado, Instant fechaRecepcion) {
}