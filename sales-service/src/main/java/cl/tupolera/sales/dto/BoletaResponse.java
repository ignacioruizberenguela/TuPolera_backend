package cl.tupolera.sales.dto;

import java.time.Instant;
import java.util.List;

public record BoletaResponse(Long id, String numero, String estado, Instant fechaCreacion, long subtotal, long envio,
        long total, String moneda, CompradorBoletaResponse comprador, List<ItemBoletaResponse> items,
        DespachoBoletaResponse despacho) {
    public BoletaResponse {
        items = List.copyOf(items);
    }
}