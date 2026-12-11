package cl.tupolera.sales.dto;

public record ItemBoletaResponse(Long productoId, String codigo, String nombre, String talla, int cantidad,
        long precioUnitario, int descuento, long subtotal) {
}