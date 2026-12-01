package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.PagamentoCorrecao;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Uma correção registrada de um pagamento pago (#267). */
public record PagamentoCorrecaoResponseDTO(
        Long id,
        Long pagamentoId,
        BigDecimal valorAnterior,
        BigDecimal valorNovo,
        int aulasAnterior,
        int aulasNovo,
        LocalDate periodoFimAnterior,
        LocalDate periodoFimNovo,
        int aulasRemovidas,
        String motivo,
        String registradoPor,
        LocalDateTime registradoEm) {

    public static PagamentoCorrecaoResponseDTO from(PagamentoCorrecao correcao) {
        return new PagamentoCorrecaoResponseDTO(
                correcao.getId(),
                correcao.getPagamento().getId(),
                correcao.getValorAnterior(),
                correcao.getValorNovo(),
                correcao.getAulasAnterior(),
                correcao.getAulasNovo(),
                correcao.getPeriodoFimAnterior(),
                correcao.getPeriodoFimNovo(),
                correcao.getAulasRemovidas(),
                correcao.getMotivo(),
                correcao.getRegistradoPor(),
                correcao.getRegistradoEm());
    }
}
