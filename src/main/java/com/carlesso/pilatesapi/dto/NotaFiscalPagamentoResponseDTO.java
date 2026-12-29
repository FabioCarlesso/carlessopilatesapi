package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Nota de um pagamento: a proposta, enquanto {@code PENDENTE}, ou a que foi salva. */
public record NotaFiscalPagamentoResponseDTO(
        Long pagamentoId,
        Long pacienteId,
        String pacienteNome,
        LocalDate dataPagamento,
        BigDecimal valorPagamento,
        SituacaoNotaFiscal situacao,
        NotaFiscalDadosDTO dados,
        String numeroNota,
        LocalDate dataEmissao,
        String linkArquivo,
        String observacoes,
        @Schema(description = "O que impede marcar como emitida") List<NotaFiscalPendenciaDTO> pendencias,
        @Schema(description = "O que merece conferência, sem impedir a emissão") List<NotaFiscalPendenciaDTO> avisos,
        @Schema(description = "Nula enquanto a nota não foi salva", example = "0") Long version) {}
