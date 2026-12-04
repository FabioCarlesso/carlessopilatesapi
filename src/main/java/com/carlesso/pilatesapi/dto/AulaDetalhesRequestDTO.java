package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Modalidade e observação da aula (#276). O corpo substitui os dois campos: observação ausente ou em branco apaga. */
public record AulaDetalhesRequestDTO(
        @NotNull(message = "modalidade é obrigatória") ModalidadeAula modalidade,
        @Schema(description = "Observação curta da agenda (\"09/12 apenas\"); ausente ou em branco apaga a atual")
                @Size(max = 200, message = "observacao deve ter no máximo 200 caracteres") String observacao) {}
