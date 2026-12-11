package cl.tupolera.sales.model;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import cl.tupolera.sales.dto.MensajeContactoRequest;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "contacto_mensaje")
public class MensajeContacto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String nombre;

    @Column(nullable = false, length = 80)
    private String apellido;

    @Column(nullable = false, length = 254)
    private String correo;

    @Column(nullable = false, length = 20)
    private String telefono;

    @Column(nullable = false, length = 2000)
    private String mensaje;

    @Column(nullable = false, length = 20)
    private String estado = "RECIBIDO";

    @Column(name = "fecha_recepcion", nullable = false)
    private LocalDateTime fechaRecepcion = LocalDateTime.now(ZoneOffset.UTC);

    protected MensajeContacto() {
    }

    public MensajeContacto(MensajeContactoRequest request) {
        nombre = request.nombre().strip();
        apellido = request.apellido().strip();
        correo = request.correo().strip().toLowerCase(java.util.Locale.ROOT);
        telefono = request.telefono().strip();
        mensaje = request.mensaje().strip();
    }

    public Long getId() { return id; }
    public String getEstado() { return estado; }
    public LocalDateTime getFechaRecepcion() { return fechaRecepcion; }
}