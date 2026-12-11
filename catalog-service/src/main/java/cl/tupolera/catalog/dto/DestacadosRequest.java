package cl.tupolera.catalog.dto;

import java.util.List;

import jakarta.validation.constraints.NotNull;

public record DestacadosRequest(@NotNull(message = "productoIds es obligatorio") List<@NotNull Long> productoIds) {
}