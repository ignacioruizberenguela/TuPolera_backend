package cl.tupolera.sales.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import cl.tupolera.sales.dto.MensajeContactoRequest;
import cl.tupolera.sales.dto.MensajeContactoResponse;
import cl.tupolera.sales.service.ContactoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/contacto")
public class ContactoController {

    private final ContactoService contactoService;

    public ContactoController(ContactoService contactoService) {
        this.contactoService = contactoService;
    }

    @PostMapping("/mensajes")
    public ResponseEntity<MensajeContactoResponse> recibir(@Valid @RequestBody MensajeContactoRequest request,
            HttpServletRequest servletRequest) {
        String ip = ipCliente(servletRequest.getHeader("X-Forwarded-For"), servletRequest.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(contactoService.recibir(request, ip));
    }

    private static String ipCliente(String forwarded, String remote) {
        if (forwarded == null || forwarded.isBlank()) {
            return remote;
        }
        String[] cadena = forwarded.split(",");
        return cadena[cadena.length - 1].strip();
    }
}