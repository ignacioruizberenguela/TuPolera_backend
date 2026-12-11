package cl.tupolera.sales.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import cl.tupolera.sales.model.Boleta;
import cl.tupolera.sales.model.EstadoBoleta;

public interface BoletaRepository extends JpaRepository<Boleta, Long> {

    /** Búsqueda de idempotencia: la misma clave del mismo usuario es la misma compra. */
    @EntityGraph(attributePaths = "detalles")
    Optional<Boleta> findByUsuarioIdAndClaveIdempotencia(Long usuarioId, String claveIdempotencia);

    @EntityGraph(attributePaths = "detalles")
    Optional<Boleta> findWithDetallesById(Long id);

    Page<Boleta> findByUsuarioId(Long usuarioId, Pageable pageable);

        @Query("""
            select b from Boleta b
            where (:estado is null or b.estado = :estado)
              and (:busqueda is null or lower(b.numeroBoleta) like lower(concat('%', :busqueda, '%'))
               or lower(b.compradorRun) like lower(concat('%', :busqueda, '%'))
               or lower(b.compradorCorreo) like lower(concat('%', :busqueda, '%')))
            """)
        Page<Boleta> buscarAdministracion(@Param("busqueda") String busqueda,
            @Param("estado") EstadoBoleta estado, Pageable pageable);
}
