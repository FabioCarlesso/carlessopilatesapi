package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/** Corpo de {@code PATCH /pagamentos/{id}/pacote} (#262): ajusta o pacote de uma cobrança ainda não paga. */
public record PagamentoPacoteRequestDTO(
        @Schema(description = "Aulas do pacote desta cobrança, de 1 até o pacote do plano", example = "5")
                @NotNull(message = "aulasPacote é obrigatório") @Min(value = 1, message = "aulasPacote deve ser ao menos 1") Integer aulasPacote,
        @Schema(
                        description = "Novo valor da cobrança. Ausente usa o proporcional ao pacote: valor do plano ×"
                                + " aulasPacote ÷ pacote do plano, em 2 casas. Com o pacote cheio não pode ser"
                                + " menor que o valor do plano",
                        example = "250.00")
                @DecimalMin(value = "0.01", message = "valor deve ser maior que zero") BigDecimal valor) {}
