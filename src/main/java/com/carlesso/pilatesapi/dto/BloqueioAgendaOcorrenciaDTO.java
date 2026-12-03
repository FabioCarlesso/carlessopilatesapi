package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Um dia efetivamente bloqueado (#274): o bloqueio avulso de vários dias e o recorrente viram uma linha por data, para
 * que a agenda desenhe o bloqueio sem reimplementar a regra da recorrência.
 */
public record BloqueioAgendaOcorrenciaDTO(
        Long bloqueioId,
        LocalDate data,
        LocalTime horaInicio,
        LocalTime horaFim,
        boolean diaInteiro,
        @Schema(description = "Profissional da agenda bloqueada; nulo = estúdio inteiro") Long profissionalId,
        String profissionalNome,
        String motivo,
        TipoBloqueio tipo,
        boolean recorrente) {

    public static BloqueioAgendaOcorrenciaDTO de(BloqueioAgenda bloqueio, LocalDate data) {
        Profissional profissional = bloqueio.getProfissional();
        return new BloqueioAgendaOcorrenciaDTO(
                bloqueio.getId(),
                data,
                bloqueio.getHoraInicio(),
                bloqueio.getHoraFim(),
                bloqueio.isDiaInteiro(),
                profissional != null ? profissional.getId() : null,
                profissional != null ? profissional.getNome() : null,
                bloqueio.getMotivo(),
                bloqueio.getTipo(),
                bloqueio.isRecorrente());
    }
}
