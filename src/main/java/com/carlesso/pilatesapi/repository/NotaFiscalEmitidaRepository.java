package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.NotaFiscalEmitida;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotaFiscalEmitidaRepository extends JpaRepository<NotaFiscalEmitida, Long> {

    /** Nota do registro manual, única por paciente e competência; as ligadas a pagamentos ficam de fora (#303). */
    Optional<NotaFiscalEmitida> findByPacienteIdAndCompetenciaAndPagamentoIsNull(
            Long pacienteId, LocalDate competencia);

    Optional<NotaFiscalEmitida> findByPagamentoId(Long pagamentoId);

    List<NotaFiscalEmitida> findByPagamentoIdIn(Collection<Long> pagamentoIds);

    /** Notas do registro manual que podem ser de um dos pagamentos consultados. */
    List<NotaFiscalEmitida> findByPagamentoIsNullAndPacienteIdInAndCompetenciaIn(
            Collection<Long> pacienteIds, Collection<LocalDate> competencias);

    /** Só as emitidas. Ordenação vem do {@code Pageable}; a contagem é explícita porque não pode carregar o {@code join fetch}. */
    @Query(
            value =
                    """
                    select n
                    from NotaFiscalEmitida n
                    join fetch n.paciente
                    where n.paciente.id = :pacienteId
                      and n.situacao = com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal.EMITIDA
                    """,
            countQuery =
                    """
                    select count(n)
                    from NotaFiscalEmitida n
                    where n.paciente.id = :pacienteId
                      and n.situacao = com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal.EMITIDA
                    """)
    Page<NotaFiscalEmitida> findByPacienteId(@Param("pacienteId") Long pacienteId, Pageable pageable);

    @Query(
            """
            select distinct n.paciente.id
            from NotaFiscalEmitida n
            where n.paciente.id in :pacienteIds
              and n.competencia < :competencia
              and n.situacao = com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal.EMITIDA
            """)
    List<Long> findPacienteIdsComNotaEmitidaAntes(
            @Param("pacienteIds") List<Long> pacienteIds, @Param("competencia") LocalDate competencia);
}
