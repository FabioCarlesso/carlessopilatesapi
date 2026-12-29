package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public record NotaFiscalPendenciaDTO(
        @Schema(
                        description =
                                "Caminho do campo na nota, igual ao de `campos` nos erros; nulo se não for de um campo",
                        example = "dados.tomadorCpfCnpj",
                        nullable = true)
                String campo,
        String mensagem) {}
