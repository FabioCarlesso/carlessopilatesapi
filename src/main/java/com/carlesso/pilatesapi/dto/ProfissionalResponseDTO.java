package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ProfissionalResponseDTO(
        Long id,
        String nome,
        String email,
        String cpf,
        String telefone,
        TipoContrato tipoContrato,
        BigDecimal percentualPagamentoAula,
        LocalDate dataInicio,
        boolean ativo,
        String numeroRegistro,
        Long version,
        @Schema(description = "Cor na agenda (#278), #RRGGBB; nula = paleta automática") String cor) {
    public static ProfissionalResponseDTO from(Profissional profissional) {
        return new ProfissionalResponseDTO(
                profissional.getId(),
                profissional.getNome(),
                profissional.getEmail(),
                profissional.getCpf(),
                profissional.getTelefone(),
                profissional.getTipoContrato(),
                profissional.getPercentualPagamentoAula(),
                profissional.getDataInicio(),
                profissional.isAtivo(),
                profissional.getNumeroRegistro(),
                profissional.getVersion(),
                profissional.getCor());
    }

    /** Profissional sem cor: o formato anterior à #278. */
    public ProfissionalResponseDTO(
            Long id,
            String nome,
            String email,
            String cpf,
            String telefone,
            TipoContrato tipoContrato,
            BigDecimal percentualPagamentoAula,
            LocalDate dataInicio,
            boolean ativo,
            String numeroRegistro,
            Long version) {
        this(
                id,
                nome,
                email,
                cpf,
                telefone,
                tipoContrato,
                percentualPagamentoAula,
                dataInicio,
                ativo,
                numeroRegistro,
                version,
                null);
    }
}
