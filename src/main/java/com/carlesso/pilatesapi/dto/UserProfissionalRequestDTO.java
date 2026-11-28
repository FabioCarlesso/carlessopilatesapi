package com.carlesso.pilatesapi.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Corpo de {@code PATCH /users/{id}/profissional} (#255).
 *
 * <p>Obrigatório mas anulável, como no profissional padrão do paciente: {@code null} explícito remove o vínculo e
 * omitir o campo retorna {@code 400}, para um corpo {@code {}} montado por engano não apagar o vínculo em silêncio.
 */
public record UserProfissionalRequestDTO(
        @JsonProperty(required = true)
                @Schema(
                        description =
                                "ID do profissional vinculado; `null` remove o vínculo. Omitir o campo retorna 400",
                        types = {"integer", "null"},
                        format = "int64",
                        requiredMode = Schema.RequiredMode.REQUIRED,
                        example = "7")
                Long profissionalId) {}
