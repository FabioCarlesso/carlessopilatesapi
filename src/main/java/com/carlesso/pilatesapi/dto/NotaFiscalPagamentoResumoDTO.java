package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Linha da lista de notas do mês. */
public record NotaFiscalPagamentoResumoDTO(
        Long pagamentoId,
        Long pacienteId,
        String pacienteNome,
        @Schema(description = "Nome do tomador; nulo quando a nota sai sem identificá-lo") String tomadorNome,
        LocalDate dataPagamento,
        BigDecimal valorPagamento,
        @Schema(description = "Valor na nota, que pode ter sido alterado no rascunho") BigDecimal valorNota,
        SituacaoNotaFiscal situacao,
        String numeroNota,
        LocalDate dataEmissao,
        @Schema(description = "O que impede marcar como emitida") List<NotaFiscalPendenciaDTO> pendencias,
        @Schema(description = "O que merece conferência, sem impedir a emissão") List<NotaFiscalPendenciaDTO> avisos) {

    public static NotaFiscalPagamentoResumoDTO from(NotaFiscalPagamentoResponseDTO nota) {
        return new NotaFiscalPagamentoResumoDTO(
                nota.pagamentoId(),
                nota.pacienteId(),
                nota.pacienteNome(),
                nota.dados().tomadorNome(),
                nota.dataPagamento(),
                nota.valorPagamento(),
                nota.dados().valor(),
                nota.situacao(),
                nota.numeroNota(),
                nota.dataEmissao(),
                nota.pendencias(),
                nota.avisos());
    }
}
