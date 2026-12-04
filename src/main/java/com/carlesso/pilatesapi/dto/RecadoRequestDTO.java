package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** Cadastro e edição de recado (#277). O {@code PUT} substitui os quatro campos: o ausente é apagado. */
public record RecadoRequestDTO(
        @NotBlank(message = "texto é obrigatório") @Size(max = 500, message = "texto deve ter no máximo 500 caracteres") String texto,
        @Schema(description = "Destinatário; ausente = recado geral") Long profissionalId,
        @Schema(description = "Paciente de que o recado trata, se houver") Long pacienteId,
        @Schema(description = "A partir de quando o recado aparece no filtro por dia; ausente = sempre")
                LocalDate dataLembrete) {}
