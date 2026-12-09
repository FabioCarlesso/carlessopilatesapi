package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.util.CompetenciaUtils;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public record NotaFiscalEmitidaRequestDTO(
        @NotNull Long pacienteId,
        @NotNull @Pattern(
                        regexp = CompetenciaUtils.COMPETENCIA_REGEX,
                        message = "competencia deve estar no formato MM/AAAA")
                String competencia,
        @Size(max = 60, message = "numeroNota deve ter no máximo 60 caracteres") String numeroNota,
        @NotNull LocalDate dataEmissao,
        BigDecimal valor,
        String observacoes,
        @Size(max = 2048, message = "linkArquivo deve ter no máximo 2048 caracteres") @Pattern(
                        regexp = LINK_ARQUIVO_REGEX,
                        message = "linkArquivo deve ser um endereço começando com http:// ou https://")
                String linkArquivo) {

    /**
     * Aceita texto em branco (gravado como nulo) ou um endereço {@code http://}/{@code https://} sem espaços. Recusar
     * outros esquemas impede que um {@code javascript:} chegue ao {@code href} da tela.
     */
    public static final String LINK_ARQUIVO_REGEX = "(?i)\\s*(https?://\\S+)?\\s*";
}
