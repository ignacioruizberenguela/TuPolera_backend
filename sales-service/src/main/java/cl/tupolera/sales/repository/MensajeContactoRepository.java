package cl.tupolera.sales.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import cl.tupolera.sales.model.MensajeContacto;

public interface MensajeContactoRepository extends JpaRepository<MensajeContacto, Long> {
}