package cl.tupolera.sales.dto;

import java.util.List;

public record PaginaResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
    public PaginaResponse {
        content = List.copyOf(content);
    }
}