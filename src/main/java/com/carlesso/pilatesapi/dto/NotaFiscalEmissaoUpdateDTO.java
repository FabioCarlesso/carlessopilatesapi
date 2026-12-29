package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** O que ainda se corrige numa nota emitida. Substitui os quatro campos: opcional ausente fica nulo. */
public record NotaFiscalEmissaoUpdateDTO(
        @Schema(description = "Obrigatório") @Size(max = 60) String numeroNota,
        @Schema(description = "Obrigatória; não pode ser futura nem anterior à competência") LocalDate dataEmissao,
        @Size(max = 2048) @Pattern(
                        regexp = NotaFiscalEmitidaRequestDTO.LINK_ARQUIVO_REGEX,
                        message = "deve ser um endereço começando com http:// ou https://")
                String linkArquivo,
        String observacoes,
        @Schema(
                        description =
                                "Versão recebida no GET; ausente ou divergente da atual retorna 409 concurrent-modification",
                        example = "0")
                Long version) {}
