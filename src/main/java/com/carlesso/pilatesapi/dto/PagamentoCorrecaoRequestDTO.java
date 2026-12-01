package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Corpo de {@code PATCH /pagamentos/{id}/correcao} (#267). */
public record PagamentoCorrecaoRequestDTO(
        @Schema(description = "Valor correto do pagamento", example = "800.00")
                @NotNull(message = "valor é obrigatório") @DecimalMin(value = "0.01", message = "valor deve ser maior que zero") @Digits(integer = 8, fraction = 2, message = "valor deve ter no máximo 2 casas decimais") BigDecimal valor,
        @Schema(
                        description =
                                "Aulas do pacote, só para reduzir: de 1 até o pacote atual. Ausente mantém o pacote. As"
                                        + " aulas do pagamento além dessa quantidade (as últimas datas) são removidas",
                        example = "4")
                @Min(value = 1, message = "aulasPacote deve ser ao menos 1") Integer aulasPacote,
        @Schema(
                        description = "Por que o pagamento está sendo corrigido",
                        example = "Importado com 5 aulas; o plano é 4")
                @NotBlank(message = "motivo é obrigatório") @Size(max = 500, message = "motivo deve ter no máximo 500 caracteres") String motivo) {}
