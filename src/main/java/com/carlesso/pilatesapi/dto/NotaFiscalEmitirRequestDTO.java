package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * Marca a nota como emitida com os dados enviados, que substituem os do rascunho: o registro fica igual ao que a pessoa
 * conferiu na tela, mesmo que o cadastro tenha mudado enquanto isso. Número e data ausentes respondem {@code 422}, junto
 * das demais pendências.
 */
public record NotaFiscalEmitirRequestDTO(
        @NotNull @Valid NotaFiscalDadosDTO dados,
        @Schema(description = "Obrigatório") @Size(max = 60) String numeroNota,
        @Schema(description = "Obrigatória; não pode ser futura") LocalDate dataEmissao,
        @Size(max = 2048) @Pattern(
                        regexp = NotaFiscalEmitidaRequestDTO.LINK_ARQUIVO_REGEX,
                        message = "deve ser um endereço começando com http:// ou https://")
                String linkArquivo,
        String observacoes,
        @Schema(
                        description =
                                "Versão recebida no GET; divergente da atual retorna 409 concurrent-modification. Ausente só enquanto a nota não foi salva",
                        example = "0")
                Long version) {}
