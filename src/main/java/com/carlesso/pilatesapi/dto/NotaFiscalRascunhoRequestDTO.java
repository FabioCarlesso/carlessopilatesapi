package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Substitui os dados da nota inteiros: campo ausente ou em branco fica nulo. */
public record NotaFiscalRascunhoRequestDTO(
        @NotNull @Valid NotaFiscalDadosDTO dados,
        @Schema(
                        description =
                                "Versão recebida no GET; divergente da atual retorna 409 concurrent-modification. Ausente só enquanto a nota não foi salva",
                        example = "0")
                Long version) {}
