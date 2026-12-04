package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.Recado;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RecadoRepository extends JpaRepository<Recado, Long> {

    /**
     * Recados do quadro (#277), com destinatário e paciente no mesmo SELECT porque a resposta mostra os nomes.
     *
     * <ul>
     *   <li>{@code resolvido} nulo traz os dois estados;
     *   <li>{@code profissionalId} traz só os recados desse destinatário (não os gerais);
     *   <li>{@code data} traz os recados sem lembrete e os com lembrete até essa data, inclusive.
     * </ul>
     *
     * Abertos primeiro; dentro de cada estado, os de lembrete mais próximo e, por fim, os mais novos.
     */
    @Query(
            """
            SELECT r
            FROM Recado r
            LEFT JOIN FETCH r.profissional profissional
            LEFT JOIN FETCH r.paciente paciente
            WHERE (:resolvido IS NULL OR r.resolvido = :resolvido)
              AND (:profissionalId IS NULL OR profissional.id = :profissionalId)
              AND (:pacienteId IS NULL OR paciente.id = :pacienteId)
              AND (CAST(:data AS LocalDate) IS NULL OR r.dataLembrete IS NULL OR r.dataLembrete <= :data)
            ORDER BY r.resolvido, r.dataLembrete NULLS LAST, r.id DESC
            """)
    List<Recado> buscar(
            @Param("resolvido") Boolean resolvido,
            @Param("profissionalId") Long profissionalId,
            @Param("pacienteId") Long pacienteId,
            @Param("data") LocalDate data);
}
