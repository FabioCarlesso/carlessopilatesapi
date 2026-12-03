package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public record BloqueioAgendaResponseDTO(
        Long id,
        LocalDate dataInicio,
        @Schema(description = "Nula no bloqueio recorrente sem fim") LocalDate dataFim,
        LocalTime horaInicio,
        LocalTime horaFim,
        boolean diaInteiro,
        String motivo,
        TipoBloqueio tipo,
        @Schema(description = "Profissional da agenda bloqueada; nulo = estúdio inteiro (#274)") Long profissionalId,
        String profissionalNome,
        @Schema(description = "Dias da semana do bloqueio recorrente, de segunda a domingo; vazio = avulso (#274)")
                List<DayOfWeek> diasSemana,
        boolean recorrente,
        LocalDateTime dataCriacao,
        LocalDateTime dataAtualizacao) {

    public static BloqueioAgendaResponseDTO from(BloqueioAgenda bloqueio) {
        Profissional profissional = bloqueio.getProfissional();
        return new BloqueioAgendaResponseDTO(
                bloqueio.getId(),
                bloqueio.getDataInicio(),
                bloqueio.getDataFim(),
                bloqueio.getHoraInicio(),
                bloqueio.getHoraFim(),
                bloqueio.isDiaInteiro(),
                bloqueio.getMotivo(),
                bloqueio.getTipo(),
                profissional != null ? profissional.getId() : null,
                profissional != null ? profissional.getNome() : null,
                bloqueio.getDiasSemana().stream().sorted().toList(),
                bloqueio.isRecorrente(),
                bloqueio.getDataCriacao(),
                bloqueio.getDataAtualizacao());
    }
}
