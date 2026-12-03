package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BloqueioAgendaRepository extends JpaRepository<BloqueioAgenda, Long> {

    /**
     * Bloqueios que intersectam o período, incluindo os que começam antes de {@code inicio} ou terminam depois de
     * {@code fim}.
     *
     * <p>A condição é a interseção clássica de intervalos fechados ({@code dataInicio <= fim AND dataFim >= inicio}),
     * e não {@code dataInicio BETWEEN inicio AND fim}: férias coletivas de 20/12 a 05/01 precisam aparecer na consulta
     * de janeiro mesmo tendo começado em dezembro, senão a agenda do mês não avisaria nada. {@code dataFim} nula (bloqueio
     * recorrente sem fim, #274) não tem ponta direita e intersecta qualquer período a partir do início.
     *
     * <p>{@code profissionalId} nulo traz todos; preenchido traz só os bloqueios da agenda desse profissional. O
     * profissional vem no mesmo SELECT porque a resposta mostra o nome dele.
     */
    @Query(
            """
            SELECT b
            FROM BloqueioAgenda b
            LEFT JOIN FETCH b.profissional p
            WHERE b.dataInicio <= :fim
              AND (b.dataFim IS NULL OR b.dataFim >= :inicio)
              AND (:profissionalId IS NULL OR p.id = :profissionalId)
            ORDER BY b.dataInicio, b.id
            """)
    List<BloqueioAgenda> findQueIntersectamPeriodo(
            @Param("inicio") LocalDate inicio,
            @Param("fim") LocalDate fim,
            @Param("profissionalId") Long profissionalId);

    /** Todos os bloqueios que intersectam o período, do estúdio e de qualquer profissional. */
    default List<BloqueioAgenda> findQueIntersectamPeriodo(LocalDate inicio, LocalDate fim) {
        return findQueIntersectamPeriodo(inicio, fim, null);
    }

    /**
     * Bloqueios que afetam a agenda do profissional no período: os do estúdio e os dele. Com {@code profissionalId}
     * nulo, todos — é a base de {@code GET /bloqueios/ocorrencias} (#274).
     */
    @Query(
            """
            SELECT b
            FROM BloqueioAgenda b
            LEFT JOIN FETCH b.profissional p
            WHERE b.dataInicio <= :fim
              AND (b.dataFim IS NULL OR b.dataFim >= :inicio)
              AND (:profissionalId IS NULL OR p IS NULL OR p.id = :profissionalId)
            ORDER BY b.dataInicio, b.id
            """)
    List<BloqueioAgenda> findQueAfetamAgenda(
            @Param("inicio") LocalDate inicio,
            @Param("fim") LocalDate fim,
            @Param("profissionalId") Long profissionalId);

    /** Feriados de dia inteiro que intersectam o período: os que marcam aulas como realizadas (#244). */
    @Query(
            """
            SELECT b
            FROM BloqueioAgenda b
            WHERE b.tipo = com.carlesso.pilatesapi.entity.enums.TipoBloqueio.FERIADO
              AND b.profissional IS NULL
              AND b.horaInicio IS NULL
              AND b.horaFim IS NULL
              AND b.dataInicio <= :fim
              AND b.dataFim >= :inicio
            ORDER BY b.dataInicio, b.id
            """)
    List<BloqueioAgenda> findFeriadosDiaInteiroQueIntersectam(
            @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);
}
