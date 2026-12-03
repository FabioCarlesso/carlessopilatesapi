package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;

/** Corpo opcional de {@code PATCH /aulas/{id}/converter-reserva} (#263). */
public record ConversaoReservaRequestDTO(
        @Schema(
                        description = "Valor da cobrança complementar. Ausente usa a diferença para a aula cheia: valor"
                                + " base da aula × (100 − percentual da reserva) ÷ percentual, em 2 casas",
                        example = "15.00")
                @DecimalMin(value = "0.01", message = "valorComplemento deve ser maior que zero") BigDecimal valorComplemento) {}
