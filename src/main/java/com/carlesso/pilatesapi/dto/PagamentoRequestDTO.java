package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

public record PagamentoRequestDTO(
        @NotNull(message = "pacienteId é obrigatório") Long pacienteId,
        @NotNull(message = "planoId é obrigatório") Long planoId,
        @Schema(
                        description =
                                "Valor da cobrança. Ausente usa o sugerido: valor do plano × (aulas normais + aulas"
                                        + " reservadas × percentual da reserva) ÷ pacote do plano, em 2 casas. Com o pacote"
                                        + " cheio e sem reserva não pode ser menor que o valor do plano",
                        example = "250.00")
                @DecimalMin(value = "0.01", message = "valor deve ser maior que zero") BigDecimal valor,
        @NotNull(message = "dataVencimento é obrigatória") LocalDate dataVencimento,
        @NotNull(message = "periodoInicio é obrigatório") LocalDate periodoInicio,
        @Schema(
                        description =
                                "Aulas do pacote desta cobrança (#262), de 1 até o pacote do plano. Ausente usa o pacote"
                                        + " do plano",
                        example = "5")
                @Min(value = 1, message = "aulasPacote deve ser ao menos 1") Integer aulasPacote,
        @Schema(
                        description = "Início do período de ausência (#263), inclusivo: as datas do pacote dentro dele"
                                + " viram aulas reservadas, cobradas pelo percentual da reserva. Só vale junto com"
                                + " reservaFim",
                        example = "2026-12-14")
                LocalDate reservaInicio,
        @Schema(description = "Fim do período de ausência (#263), inclusivo", example = "2026-12-23")
                LocalDate reservaFim) {

    /** Cobrança com o pacote cheio do plano. */
    public PagamentoRequestDTO(
            Long pacienteId, Long planoId, BigDecimal valor, LocalDate dataVencimento, LocalDate periodoInicio) {
        this(pacienteId, planoId, valor, dataVencimento, periodoInicio, null);
    }

    /** Cobrança sem reserva de horário. */
    public PagamentoRequestDTO(
            Long pacienteId,
            Long planoId,
            BigDecimal valor,
            LocalDate dataVencimento,
            LocalDate periodoInicio,
            Integer aulasPacote) {
        this(pacienteId, planoId, valor, dataVencimento, periodoInicio, aulasPacote, null, null);
    }
}
