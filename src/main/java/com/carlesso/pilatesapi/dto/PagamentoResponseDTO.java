package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

public record PagamentoResponseDTO(
        Long id,
        Long pacienteId,
        String pacienteNome,
        Long planoId,
        BigDecimal valor,
        StatusPagamento status,
        LocalDate dataPagamento,
        FormaPagamento formaPagamento,
        LocalDate dataVencimento,
        LocalDate periodoInicio,
        LocalDate periodoFim,
        int aulasPacote,
        BigDecimal valorPorAula,
        long aulasRealizadas,
        long aulasSemProfissional) {

    /** Sem contadores: para o pagamento que ainda não tem aulas (recém-criado ou pendente). */
    public static PagamentoResponseDTO from(Pagamento pagamento) {
        return from(pagamento, 0, 0);
    }

    /**
     * {@code aulasPacote} é o tamanho do pacote da cobrança — o do plano (#243) ou menos, no mês proporcional (#262) — e
     * {@code valorPorAula} é o valor dividido por ele; {@code aulasRealizadas} conta as de feriado, que
     * consomem o pacote; {@code aulasSemProfissional} são as sem profissional ainda não realizadas ou de feriado, que aceitam
     * a atribuição (#245).
     */
    public static PagamentoResponseDTO from(Pagamento pagamento, long aulasRealizadas, long aulasSemProfissional) {
        return new PagamentoResponseDTO(
                pagamento.getId(),
                pagamento.getPaciente().getId(),
                pagamento.getPaciente().getNome(),
                pagamento.getPlano().getId(),
                pagamento.getValor(),
                pagamento.getStatus(),
                pagamento.getDataPagamento(),
                pagamento.getFormaPagamento(),
                pagamento.getDataVencimento(),
                pagamento.getPeriodoInicio(),
                pagamento.getPeriodoFim(),
                pagamento.getAulasPacote(),
                valorPorAula(pagamento),
                aulasRealizadas,
                aulasSemProfissional);
    }

    private static BigDecimal valorPorAula(Pagamento pagamento) {
        BigDecimal valor = pagamento.getValor();
        return valor == null
                ? null
                : valor.divide(BigDecimal.valueOf(pagamento.getAulasPacote()), 2, RoundingMode.HALF_UP);
    }
}
