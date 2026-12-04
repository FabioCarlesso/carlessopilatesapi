package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ProfissionalUpdateDTO(
        String nome,
        @Email String email,
        String telefone,
        TipoContrato tipoContrato,
        @DecimalMin("0.01") @DecimalMax("100.00") BigDecimal percentualPagamentoAula,
        LocalDate dataInicio,
        @Size(max = 30) String numeroRegistro,
        @Schema(
                        description =
                                "Cor na agenda (#278), #RRGGBB. Ausente preserva a atual; vazia (\"\") apaga e volta à"
                                        + " paleta automática",
                        example = "#E91E63")
                @Pattern(regexp = "^(#[0-9A-Fa-f]{6})?$", message = "cor deve estar no formato #RRGGBB")
                String cor,
        @Schema(
                        description =
                                "Versão recebida no GET; divergente da atual retorna 409 concurrent-modification. Ausente: sem checagem (modo legado)",
                        example = "0")
                Long version) {

    /** Atualização sem cor (preserva a atual): o formato anterior à #278. */
    public ProfissionalUpdateDTO(
            String nome,
            String email,
            String telefone,
            TipoContrato tipoContrato,
            BigDecimal percentualPagamentoAula,
            LocalDate dataInicio,
            String numeroRegistro,
            Long version) {
        this(nome, email, telefone, tipoContrato, percentualPagamentoAula, dataInicio, numeroRegistro, null, version);
    }
}
