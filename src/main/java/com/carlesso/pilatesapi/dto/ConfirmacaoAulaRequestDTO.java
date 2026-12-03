package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Confirmação da aula (#275). {@code desfecho} é obrigatório com {@code NAO_VEM} e proibido nos outros status — a regra
 * cruza campos e fica no {@code ConfirmacaoAulaService}.
 */
public record ConfirmacaoAulaRequestDTO(
        @NotNull(message = "status é obrigatório") StatusConfirmacao status,
        @Schema(description = "Obrigatório com status NAO_VEM; ausente nos outros") DesfechoAusencia desfecho,
        @Size(max = 200, message = "observacao deve ter no máximo 200 caracteres") String observacao) {}
