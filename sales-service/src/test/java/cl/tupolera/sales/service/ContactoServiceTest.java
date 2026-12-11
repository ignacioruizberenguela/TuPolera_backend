package cl.tupolera.sales.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import cl.tupolera.sales.dto.MensajeContactoRequest;
import cl.tupolera.sales.exception.ApiException;
import cl.tupolera.sales.model.MensajeContacto;
import cl.tupolera.sales.repository.MensajeContactoRepository;

@ExtendWith(MockitoExtension.class)
class ContactoServiceTest {

    @Mock private MensajeContactoRepository repository;

    @Test
    void limitaCincoMensajesPorIpEnDiezMinutos() {
        when(repository.save(any(MensajeContacto.class))).thenAnswer(invocacion -> invocacion.getArgument(0));
        ContactoService service = new ContactoService(repository);
        MensajeContactoRequest request = new MensajeContactoRequest("Ana", "Pérez", "ana@example.com",
                "+56912345678", "Consulta sobre tallas");

        for (int intento = 0; intento < 5; intento++) {
            service.recibir(request, "192.0.2.10");
        }

        assertThatThrownBy(() -> service.recibir(request, "192.0.2.10"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("límite");
    }
}