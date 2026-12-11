package cl.tupolera.sales.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import cl.tupolera.sales.config.SecurityConfig;
import cl.tupolera.sales.dto.BoletaResponse;
import cl.tupolera.sales.dto.CompradorBoletaResponse;
import cl.tupolera.sales.dto.DespachoBoletaResponse;
import cl.tupolera.sales.dto.ItemBoletaResponse;
import cl.tupolera.sales.security.ApiSecurityHandlers;
import cl.tupolera.sales.service.BoletaService;

@WebMvcTest(controllers = BoletaController.class)
@Import({ SecurityConfig.class, ApiSecurityHandlers.class })
class BoletaWebTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private BoletaService boletaService;
    @MockitoBean private JwtDecoder jwtDecoder;

    private static BoletaService.Creacion creacion() {
        BoletaResponse response = new BoletaResponse(812L, "BOL-0812", "PENDIENTE_PAGO",
                Instant.parse("2026-12-06T20:00:00Z"), 23980, 3620, 27600, "CLP",
                new CompradorBoletaResponse(7L, "Ana Pérez", "12345678", "ana@example.com"),
                List.of(new ItemBoletaResponse(123L, "POL-010", "Polera básica", "M", 2, 11990, 0, 23980)),
                new DespachoBoletaResponse("Av. Providencia 1234", 3620, 5.2));
        return new BoletaService.Creacion(response, false);
    }

    @Test
    void compraSoloAdmiteClienteYRespondePendienteDePago() throws Exception {
        when(boletaService.crear(any(), any())).thenReturn(creacion());

        mockMvc.perform(post("/api/v1/boletas")
                .with(jwt().jwt(token -> token.subject("7"))
                        .authorities(new SimpleGrantedAuthority("ROLE_CLIENTE")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"claveIdempotencia":"uuid-generado-01",
                         "items":[{"productoId":123,"talla":"M","cantidad":2}],
                         "destino":{"direccion":"Av. Providencia 1234","latitud":-33.4251,"longitud":-70.6167},
                         "resultadoPago":"APROBADO","total":1,"usuarioId":99}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("PENDIENTE_PAGO"))
                .andExpect(jsonPath("$.total").value(27600));
    }

    @Test
    void sinTokenNoPuedeCrearOrden() throws Exception {
        mockMvc.perform(post("/api/v1/boletas")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(boletaService);
    }

    @Test
    void vendedorNoPuedeComprarComoCliente() throws Exception {
        mockMvc.perform(post("/api/v1/boletas")
                .with(jwt().jwt(token -> token.subject("7"))
                        .authorities(new SimpleGrantedAuthority("ROLE_VENDEDOR")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"claveIdempotencia":"uuid-generado-02",
                         "items":[{"productoId":123,"talla":"M","cantidad":1}],
                         "destino":{"direccion":"Av. Providencia 1234","latitud":-33.4251,"longitud":-70.6167}}
                        """))
                .andExpect(status().isForbidden());
        verifyNoInteractions(boletaService);
    }
}