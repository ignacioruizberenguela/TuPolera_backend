package cl.tupolera.sales.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record MensajeContactoRequest(
        @NotBlank @Size(max = 80) String nombre,
        @NotBlank @Size(max = 80) String apellido,
        @NotBlank @Email @Size(max = 254) String correo,
        @NotBlank @Pattern(regexp = "^[+0-9() .-]{7,20}$") String telefono,
        @NotBlank @Size(min = 5, max = 2000) String mensaje) {
}