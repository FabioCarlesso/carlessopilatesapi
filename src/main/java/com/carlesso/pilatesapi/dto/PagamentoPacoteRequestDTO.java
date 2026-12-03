package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Corpo de {@code PATCH /pagamentos/{id}/pacote} (#262, #263): ajusta o pacote e a reserva de uma cobrança ainda não
 * paga. É substituição completa: sem {@code reservaInicio}/{@code reservaFim}, a cobrança fica sem reserva.
 */
public record PagamentoPacoteRequestDTO(
        @Schema(description = "Aulas do pacote desta cobrança, de 1 até o pacote do plano", example = "5")
                @NotNull(message = "aulasPacote é obrigatório") @Min(value = 1, message = "aulasPacote deve ser ao menos 1") Integer aulasPacote,
        @Schema(
                        description =
                                "Novo valor da cobrança. Ausente usa o sugerido: valor do plano × (aulas normais +"
                                        + " aulas reservadas × percentual da reserva) ÷ pacote do plano, em 2 casas. Com o"
                                        + " pacote cheio e sem reserva não pode ser menor que o valor do plano",
                        example = "250.00")
                @DecimalMin(value = "0.01", message = "valor deve ser maior que zero") BigDecimal valor,
        @Schema(
                        description = "Início do período de ausência (#263), inclusivo: as datas do pacote dentro dele"
                                + " viram aulas reservadas, cobradas pelo percentual da reserva. Só vale junto com"
                                + " reservaFim",
                        example = "2026-12-14")
                LocalDate reservaInicio,
        @Schema(description = "Fim do período de ausência (#263), inclusivo", example = "2026-12-23")
                LocalDate reservaFim) {

    /** Ajuste sem reserva de horário. */
    public PagamentoPacoteRequestDTO(Integer aulasPacote, BigDecimal valor) {
        this(aulasPacote, valor, null, null);
    }
}
