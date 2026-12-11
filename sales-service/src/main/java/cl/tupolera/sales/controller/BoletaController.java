package cl.tupolera.sales.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import cl.tupolera.sales.dto.BoletaResponse;
import cl.tupolera.sales.dto.CompraRequest;
import cl.tupolera.sales.dto.PaginaResponse;
import cl.tupolera.sales.service.BoletaService;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/boletas")
public class BoletaController {

    private final BoletaService boletaService;

    public BoletaController(BoletaService boletaService) {
        this.boletaService = boletaService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CLIENTE')")
    public ResponseEntity<BoletaResponse> crear(@Valid @RequestBody CompraRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        BoletaService.Creacion creacion = boletaService.crear(request, jwt.getTokenValue());
        return ResponseEntity.status(creacion.repetida() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(creacion.boleta());
    }

    @GetMapping("/mias")
    @PreAuthorize("hasRole('CLIENTE')")
    public PaginaResponse<BoletaResponse> mias(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return boletaService.mias(page, size);
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMINISTRADOR')")
    public PaginaResponse<BoletaResponse> buscar(@RequestParam(required = false) String busqueda,
            @RequestParam(required = false) String estado, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return boletaService.buscar(busqueda, estado, page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('CLIENTE', 'ADMINISTRADOR')")
    public BoletaResponse obtener(@PathVariable Long id) {
        return boletaService.obtener(id);
    }
}