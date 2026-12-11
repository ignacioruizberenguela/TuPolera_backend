package cl.tupolera.sales.service;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cl.tupolera.sales.client.AuthClient;
import cl.tupolera.sales.client.CatalogoClient;
import cl.tupolera.sales.client.InventarioClienteException;
import cl.tupolera.sales.client.dto.ConsultaCatalogo;
import cl.tupolera.sales.client.dto.ProductoCatalogo;
import cl.tupolera.sales.client.dto.UsuarioAuth;
import cl.tupolera.sales.dto.BoletaResponse;
import cl.tupolera.sales.dto.CompraRequest;
import cl.tupolera.sales.dto.CompradorBoletaResponse;
import cl.tupolera.sales.dto.DespachoBoletaResponse;
import cl.tupolera.sales.dto.ItemBoletaResponse;
import cl.tupolera.sales.dto.PaginaResponse;
import cl.tupolera.sales.exception.ApiException;
import cl.tupolera.sales.model.Boleta;
import cl.tupolera.sales.model.BoletaDetalle;
import cl.tupolera.sales.model.BoletaEvento;
import cl.tupolera.sales.model.ConfiguracionDespacho;
import cl.tupolera.sales.model.EstadoBoleta;
import cl.tupolera.sales.model.EstadoInventario;
import cl.tupolera.sales.repository.BoletaEventoRepository;
import cl.tupolera.sales.repository.BoletaRepository;
import cl.tupolera.sales.security.SecurityUtils;
import cl.tupolera.sales.util.Dinero;
import cl.tupolera.sales.util.FusionItems;
import cl.tupolera.sales.util.Geo;
import cl.tupolera.sales.util.HuellaSolicitud;
import cl.tupolera.sales.util.ResolutorTallas;
import cl.tupolera.sales.client.dto.ItemInventario;
import cl.tupolera.sales.dto.CotizacionResponse;

@Service
public class BoletaService {

    private static final int MAX_TAMANO_PAGINA = 100;

    private final BoletaRepository boletaRepository;
    private final BoletaEventoRepository eventoRepository;
    private final CatalogoClient catalogoClient;
    private final AuthClient authClient;
    private final DespachoService despachoService;

    public BoletaService(BoletaRepository boletaRepository, BoletaEventoRepository eventoRepository,
            CatalogoClient catalogoClient, AuthClient authClient, DespachoService despachoService) {
        this.boletaRepository = boletaRepository;
        this.eventoRepository = eventoRepository;
        this.catalogoClient = catalogoClient;
        this.authClient = authClient;
        this.despachoService = despachoService;
    }

    public record Creacion(BoletaResponse boleta, boolean repetida) {
    }

    public Creacion crear(CompraRequest request, String jwt) {
        Long usuarioId = SecurityUtils.idUsuarioActual();
        UsuarioAuth comprador = authClient.obtenerUsuarioActual(jwt);
        if (!comprador.activo() || !usuarioId.equals(comprador.id())) {
            throw ApiException.unauthorized("Tu sesión no es válida o tu usuario está inactivo.");
        }
        String huella = HuellaSolicitud.calcular(request);
        Optional<Boleta> previa = boletaRepository.findByUsuarioIdAndClaveIdempotencia(
                usuarioId, request.claveIdempotencia());

        if (previa.isPresent()) {
            Boleta boleta = previa.get();
            verificarHuella(boleta, huella);
            if (boleta.getEstado() == EstadoBoleta.RECHAZADA) {
                throw ApiException.conflict("La orden asociada a esta clave fue rechazada.");
            }
            if (boleta.getEstadoInventario() == EstadoInventario.DESCONTADO) {
                return new Creacion(aRespuesta(boleta), true);
            }
            return new Creacion(reintentarDescuento(boleta), true);
        }

        List<FusionItems.Item> items = request.items().stream()
                .map(item -> new FusionItems.Item(item.productoId(), item.talla().strip(), item.cantidad()))
            .toList();
        List<Long> ids = items.stream().map(FusionItems.Item::productoId).distinct().toList();
        ConsultaCatalogo consulta = catalogoClient.consultar(ids);
        if (!consulta.noEncontrados().isEmpty()) {
            throw ApiException.notFound("Uno o más productos ya no existen.");
        }

        Map<Long, ProductoCatalogo> productos = new LinkedHashMap<>();
        consulta.productos().forEach(producto -> productos.put(producto.id(), producto));
        for (Long id : ids) {
            ProductoCatalogo producto = productos.get(id);
            if (producto == null || !producto.activo()) {
                throw ApiException.notFound("El producto " + id + " no existe o está inactivo.");
            }
        }

        List<FusionItems.Item> normalizados = new ArrayList<>();
        for (FusionItems.Item item : items) {
            ProductoCatalogo producto = productos.get(item.productoId());
            String talla;
            try {
                talla = ResolutorTallas.resolver(item.talla(), producto.variantes().stream()
                        .map(variante -> variante.talla()).toList());
            } catch (ApiException ex) {
                throw ApiException.notFound("La talla " + item.talla() + " no existe para el producto "
                        + item.productoId() + ".");
            }
            normalizados.add(new FusionItems.Item(item.productoId(), talla, item.cantidad()));
        }
        List<FusionItems.Item> resueltos = FusionItems.fusionar(normalizados);
        for (FusionItems.Item item : resueltos) {
            ProductoCatalogo producto = productos.get(item.productoId());
            int stock = producto.variantes().stream().filter(variante -> item.talla().equals(variante.talla()))
                    .mapToInt(variante -> variante.stock()).findFirst().orElse(0);
            if (stock < item.cantidad()) {
                throw ApiException.conflict("Stock insuficiente para el producto " + item.productoId()
                        + " en talla " + item.talla() + ".");
            }
        }

        DestinoValidado destino = cotizar(request);
        String referencia = referencia(usuarioId, request.claveIdempotencia());
        Boleta boleta = new Boleta(usuarioId, referencia, request.claveIdempotencia(), huella);
        completarSnapshot(boleta, comprador, request, destino, resueltos, productos);
        boleta = boletaRepository.saveAndFlush(boleta);
        boleta.asignarNumero();
        boleta = boletaRepository.saveAndFlush(boleta);
        eventoRepository.save(new BoletaEvento(boleta.getId(), BoletaEvento.COMPRA_RECIBIDA,
                "Orden pendiente de pago; inventario por reservar."));
        return new Creacion(reintentarDescuento(boleta), false);
    }

    @Transactional(readOnly = true)
    public PaginaResponse<BoletaResponse> mias(int page, int size) {
        validarPagina(page, size);
        Page<Boleta> resultado = boletaRepository.findByUsuarioId(SecurityUtils.idUsuarioActual(),
                PageRequest.of(page, size));
        return pagina(resultado);
    }

    @Transactional(readOnly = true)
    public BoletaResponse obtener(Long id) {
        Boleta boleta = boletaRepository.findWithDetallesById(id)
                .orElseThrow(() -> ApiException.notFound("La boleta no existe."));
        if (!SecurityUtils.esAdministrador() && !boleta.getUsuarioId().equals(SecurityUtils.idUsuarioActual())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "No tienes permiso para consultar esta boleta.");
        }
        return aRespuesta(boleta);
    }

    @Transactional(readOnly = true)
    public PaginaResponse<BoletaResponse> buscar(String busqueda, String estado, int page, int size) {
        validarPagina(page, size);
        EstadoBoleta estadoBoleta = estado == null || estado.isBlank() ? null : switch (estado.strip().toUpperCase()) {
            case "PENDIENTE", "PENDIENTE_PAGO" -> EstadoBoleta.PENDIENTE;
            case "APROBADA", "PAGADA" -> EstadoBoleta.APROBADA;
            case "RECHAZADA" -> EstadoBoleta.RECHAZADA;
            default -> throw ApiException.badRequest("El estado solicitado no es válido.");
        };
        String texto = busqueda == null || busqueda.isBlank() ? null : busqueda.strip();
        return pagina(boletaRepository.buscarAdministracion(texto, estadoBoleta, PageRequest.of(page, size)));
    }

    private BoletaResponse reintentarDescuento(Boleta boleta) {
        List<ItemInventario> items = boleta.getDetalles().stream()
                .map(detalle -> new ItemInventario(detalle.getProductoId(), detalle.getTalla(), detalle.getCantidad()))
                .toList();
        try {
            catalogoClient.descontar(boleta.getNumeroOperacion(), items);
            boleta.setReferenciaDescuento(boleta.getNumeroOperacion());
            boleta.setEstadoInventario(EstadoInventario.DESCONTADO);
            boleta = boletaRepository.saveAndFlush(boleta);
            eventoRepository.save(new BoletaEvento(boleta.getId(), BoletaEvento.DESCUENTO_CONFIRMADO,
                    "Inventario reservado mediante operación interna."));
            return aRespuesta(boleta);
        } catch (InventarioClienteException ex) {
            if (ex.getTipo() == InventarioClienteException.Tipo.RECHAZADO) {
                boleta.setEstado(EstadoBoleta.RECHAZADA);
                boleta.setEstadoInventario(EstadoInventario.NO_APLICA);
                boleta.setMotivoRechazo("El inventario rechazó la reserva.");
                boletaRepository.saveAndFlush(boleta);
                eventoRepository.save(new BoletaEvento(boleta.getId(), BoletaEvento.DESCUENTO_RECHAZADO,
                        "El inventario rechazó la reserva."));
                if (ex.getStatus() == 404) {
                    throw ApiException.notFound("El producto o la talla ya no existen.");
                }
                throw ApiException.conflict("No se pudo reservar el inventario; verifica el stock disponible.");
            }
            boleta.setEstadoInventario(EstadoInventario.INCIERTO);
            boletaRepository.saveAndFlush(boleta);
            eventoRepository.save(new BoletaEvento(boleta.getId(), BoletaEvento.DESCUENTO_INCIERTO,
                    "La reserva no tuvo confirmación; reintenta con la misma clave de idempotencia."));
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No fue posible confirmar la reserva. Reintenta la misma solicitud con la misma clave.");
        } catch (RuntimeException ex) {
            try {
                catalogoClient.revertir(boleta.getNumeroOperacion());
                boleta.setEstado(EstadoBoleta.RECHAZADA);
                boleta.setEstadoInventario(EstadoInventario.REVERTIDO);
                boleta.setMotivoRechazo("No se pudo persistir la reserva de inventario.");
                boletaRepository.saveAndFlush(boleta);
            } catch (RuntimeException compensacionFallida) {
                boleta.setEstadoInventario(EstadoInventario.INCIERTO);
                boletaRepository.saveAndFlush(boleta);
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No fue posible completar la orden. Reintenta con la misma clave de idempotencia.");
        }
    }

    private void completarSnapshot(Boleta boleta, UsuarioAuth comprador, CompraRequest request,
            DestinoValidado destino, List<FusionItems.Item> items, Map<Long, ProductoCatalogo> productos) {
        boleta.setCompradorNombre(comprador.nombreCompleto());
        boleta.setCompradorCorreo(comprador.correo());
        boleta.setCompradorRun(comprador.run());
        long subtotal = 0;
        for (FusionItems.Item item : items) {
            ProductoCatalogo producto = productos.get(item.productoId());
            long precioFinal = producto.precioFinal();
            subtotal = Math.addExact(subtotal, Math.multiplyExact(precioFinal, (long) item.cantidad()));
            BoletaDetalle detalle = new BoletaDetalle(producto.id(), producto.codigo(), producto.nombre(), item.talla(),
                    producto.precio(), producto.descuento(), precioFinal, item.cantidad());
            detalle.asignarImagen(catalogoClient.obtenerImagen(producto.id()).orElse(null));
            boleta.agregarDetalle(detalle);
        }
        long despacho = destino.cotizacion().precio();
        boleta.setSubtotal(subtotal);
        boleta.setNeto(Dinero.neto(subtotal));
        boleta.setIva(Dinero.iva(subtotal));
        boleta.setPrecioDespacho(despacho);
        boleta.setTotal(Math.addExact(subtotal, despacho));
        boleta.setDespachoDireccion(destino.cotizacion().direccion());
        boleta.setDespachoLatitud(request.destino().latitud());
        boleta.setDespachoLongitud(request.destino().longitud());
        boleta.setDespachoDistanciaKm(java.math.BigDecimal.valueOf(destino.cotizacion().distanciaKm()));
        boleta.setDespachoTipoCalculo(destino.cotizacion().tipoCalculo());
        ConfiguracionDespacho origen = destino.origen();
        boleta.setOrigenNombre(origen.getNombreBodega());
        boleta.setOrigenDireccion(origen.getDireccionBodega());
        boleta.setOrigenLatitud(origen.getLatitudBodega());
        boleta.setOrigenLongitud(origen.getLongitudBodega());
    }

    private DestinoValidado cotizar(CompraRequest request) {
        double latitud = request.destino().latitud();
        double longitud = request.destino().longitud();
        if (!Geo.estaEnChile(latitud, longitud)) {
            throw ApiException.unprocessable("El destino está fuera de la cobertura de despacho.");
        }
        ConfiguracionDespacho configuracion = despachoService.obtenerConfiguracion();
        CotizacionResponse cotizacion = despachoService.cotizar(request.destino(), configuracion);
        return new DestinoValidado(cotizacion, configuracion);
    }

    private static String referencia(Long usuarioId, String clave) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((usuarioId + ":" + clave).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return "TP-" + java.util.HexFormat.of().formatHex(hash).substring(0, 40);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no disponible", ex);
        }
    }

    private static void verificarHuella(Boleta boleta, String huella) {
        if (!boleta.getHuellaSolicitud().equals(huella)) {
            throw ApiException.conflict("La clave de idempotencia ya se usó con otros datos.");
        }
    }

    private static void validarPagina(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_TAMANO_PAGINA) {
            throw ApiException.badRequest("La página debe ser >= 0 y el tamaño debe estar entre 1 y 100.");
        }
    }

    private PaginaResponse<BoletaResponse> pagina(Page<Boleta> pagina) {
        return new PaginaResponse<>(pagina.getContent().stream().map(this::aRespuesta).toList(),
                pagina.getNumber(), pagina.getSize(), pagina.getTotalElements(), pagina.getTotalPages());
    }

    private BoletaResponse aRespuesta(Boleta boleta) {
        String estado = boleta.getEstado() == EstadoBoleta.PENDIENTE ? "PENDIENTE_PAGO"
                : boleta.getEstado().name();
        return new BoletaResponse(boleta.getId(), boleta.getNumeroBoleta(), estado,
                boleta.getFecha().toInstant(ZoneOffset.UTC), boleta.getSubtotal(), boleta.getPrecioDespacho(),
                boleta.getTotal(), "CLP",
                new CompradorBoletaResponse(boleta.getUsuarioId(), boleta.getCompradorNombre(),
                        boleta.getCompradorRun(), boleta.getCompradorCorreo()),
                boleta.getDetalles().stream().map(detalle -> new ItemBoletaResponse(detalle.getProductoId(),
                        detalle.getCodigoProducto(), detalle.getNombreProducto(), detalle.getTalla(),
                        detalle.getCantidad(), detalle.getPrecioFinal(), detalle.getDescuento(), detalle.getSubtotal()))
                        .toList(),
                new DespachoBoletaResponse(boleta.getDespachoDireccion(), boleta.getPrecioDespacho(),
                        boleta.getDespachoDistanciaKm().doubleValue()));
    }

    private record DestinoValidado(CotizacionResponse cotizacion, ConfiguracionDespacho origen) {
    }
}