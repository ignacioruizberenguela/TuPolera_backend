package cl.tupolera.sales.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import cl.tupolera.sales.config.SecurityConfig;
import cl.tupolera.sales.dto.MensajeContactoResponse;
import cl.tupolera.sales.security.ApiSecurityHandlers;
import cl.tupolera.sales.service.ContactoService;

@WebMvcTest(controllers = ContactoController.class)
@Import({ SecurityConfig.class, ApiSecurityHandlers.class })
class ContactoWebTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ContactoService contactoService;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void aceptaMensajePublicoYDevuelve202() throws Exception {
        when(contactoService.recibir(any(), any())).thenReturn(
                new MensajeContactoResponse(42L, "RECIBIDO", Instant.parse("2026-12-06T20:00:00Z")));

        mockMvc.perform(post("/api/v1/contacto/mensajes")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nombre":"Ana","apellido":"Pérez","correo":"ana@example.com",
                         "telefono":"+56912345678","mensaje":"Consulta sobre tallas"}
                        """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(42))
                .andExpect(jsonPath("$.estado").value("RECIBIDO"));

        verify(contactoService).recibir(any(), any());
    }

    @Test
    void validaDatosAntesDeGuardar() throws Exception {
        mockMvc.perform(post("/api/v1/contacto/mensajes")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nombre":"","apellido":"Pérez","correo":"no-es-correo",
                         "telefono":"123","mensaje":"x"}
                        """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(contactoService);
    }
}