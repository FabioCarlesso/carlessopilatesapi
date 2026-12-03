package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;

/**
 * Período bloqueado do estúdio ou da agenda de um profissional. {@code dataFim} é inclusiva — um feriado de um dia só
 * repete a mesma data nas duas pontas. {@code horaInicio}/{@code horaFim} são opcionais, mas só valem juntas: as duas
 * ausentes significam dia inteiro, e mandar apenas uma é recusado com 400. {@code tipo} ausente vale {@code OUTRO}; só
 * {@code FERIADO} de dia inteiro marca as aulas do período como realizadas (#244).
 *
 * <p>Desde a #274: {@code profissionalId} ausente = estúdio inteiro (motivo obrigatório); preenchido = agenda do
 * profissional (motivo opcional). {@code diasSemana} preenchido torna o bloqueio recorrente, e só então {@code dataFim}
 * pode faltar (sem fim). As regras que cruzam campos ficam no {@code BloqueioAgendaService}.
 */
public record BloqueioAgendaRequestDTO(
        @NotNull(message = "dataInicio é obrigatória") LocalDate dataInicio,
        @Schema(description = "Data final inclusiva. Opcional só no bloqueio recorrente, que sem ela não tem fim")
                LocalDate dataFim,
        LocalTime horaInicio,
        LocalTime horaFim,
        @Schema(description = "Obrigatório no bloqueio do estúdio; opcional no bloqueio de profissional")
                @Size(max = 200, message = "motivo deve ter no máximo 200 caracteres") String motivo,
        TipoBloqueio tipo,
        @Schema(description = "Profissional cuja agenda é bloqueada; ausente = estúdio inteiro") Long profissionalId,
        @Schema(description = "Dias da semana do bloqueio recorrente; ausente ou vazio = avulso")
                Set<DayOfWeek> diasSemana) {}
