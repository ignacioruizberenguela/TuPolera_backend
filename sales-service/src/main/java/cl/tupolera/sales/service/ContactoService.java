package cl.tupolera.sales.service;

import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cl.tupolera.sales.dto.MensajeContactoRequest;
import cl.tupolera.sales.dto.MensajeContactoResponse;
import cl.tupolera.sales.exception.ApiException;
import cl.tupolera.sales.model.MensajeContacto;
import cl.tupolera.sales.repository.MensajeContactoRepository;

@Service
public class ContactoService {

    private static final long VENTANA_MS = 10 * 60 * 1000L;
    private static final int MAXIMO_POR_VENTANA = 5;
    private static final int MAXIMO_IPS = 10_000;

    private final MensajeContactoRepository repository;
    private final ConcurrentHashMap<String, Ventana> ventanas = new ConcurrentHashMap<>();

    public ContactoService(MensajeContactoRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public MensajeContactoResponse recibir(MensajeContactoRequest request, String ip) {
        limitar(ip);
        MensajeContacto guardado = repository.save(new MensajeContacto(request));
        return new MensajeContactoResponse(guardado.getId(), guardado.getEstado(),
                guardado.getFechaRecepcion().toInstant(java.time.ZoneOffset.UTC));
    }

    private synchronized void limitar(String ip) {
        long ahora = System.currentTimeMillis();
        String clave = ip == null || ip.isBlank() ? "desconocida" : ip;
        Ventana actual = ventanas.get(clave);
        if (actual == null || ahora - actual.inicio >= VENTANA_MS) {
            ventanas.put(clave, new Ventana(ahora, 1));
        } else if (actual.cantidad >= MAXIMO_POR_VENTANA) {
            throw ApiException.tooManyRequests("Se alcanzó el límite de mensajes. Inténtalo más tarde.");
        } else {
            ventanas.put(clave, new Ventana(actual.inicio, actual.cantidad + 1));
        }
        if (ventanas.size() > MAXIMO_IPS) {
            ventanas.entrySet().removeIf(entry -> ahora - entry.getValue().inicio >= VENTANA_MS);
            if (ventanas.size() > MAXIMO_IPS) {
                String primera = ventanas.keys().nextElement();
                ventanas.remove(primera);
            }
        }
    }

    private record Ventana(long inicio, int cantidad) {
    }
}