package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.service.AulaService;
import io.swagger.v3.oas.annotations.media.Schema;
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
        long aulasSemProfissional,
        @Schema(description = "PACOTE ou COMPLEMENTO da conversão de uma aula reservada (#263)") TipoCobranca tipo,
        @Schema(description = "Período de ausência da cobrança (#263); nulo sem reserva") LocalDate reservaInicio,
        LocalDate reservaFim,
        @Schema(description = "Datas do pacote que caem no período de ausência: as aulas reservadas (#263)")
                int aulasReservadas,
        @Schema(description = "Percentual do valor da sessão cobrado por aula reservada (#263); nulo sem reserva")
                BigDecimal percentualReserva,
        @Schema(description = "Aula convertida cuja diferença esta cobrança COMPLEMENTO cobra (#263)")
                Long aulaComplementoId,
        @Schema(description = "O pagamento tem correção registrada pelo ADMIN (#267)") boolean corrigido) {

    /** Formato anterior à #267, sem a indicação de correção. */
    public PagamentoResponseDTO(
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
            long aulasSemProfissional,
            TipoCobranca tipo,
            LocalDate reservaInicio,
            LocalDate reservaFim,
            int aulasReservadas,
            BigDecimal percentualReserva,
            Long aulaComplementoId) {
        this(
                id,
                pacienteId,
                pacienteNome,
                planoId,
                valor,
                status,
                dataPagamento,
                formaPagamento,
                dataVencimento,
                periodoInicio,
                periodoFim,
                aulasPacote,
                valorPorAula,
                aulasRealizadas,
                aulasSemProfissional,
                tipo,
                reservaInicio,
                reservaFim,
                aulasReservadas,
                percentualReserva,
                aulaComplementoId,
                false);
    }

    /** A mesma resposta, marcando se o pagamento tem correção registrada (#267). */
    public PagamentoResponseDTO comCorrigido(boolean corrigido) {
        return new PagamentoResponseDTO(
                id,
                pacienteId,
                pacienteNome,
                planoId,
                valor,
                status,
                dataPagamento,
                formaPagamento,
                dataVencimento,
                periodoInicio,
                periodoFim,
                aulasPacote,
                valorPorAula,
                aulasRealizadas,
                aulasSemProfissional,
                tipo,
                reservaInicio,
                reservaFim,
                aulasReservadas,
                percentualReserva,
                aulaComplementoId,
                corrigido);
    }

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
                aulasSemProfissional,
                pagamento.getTipo(),
                pagamento.getReservaInicio(),
                pagamento.getReservaFim(),
                AulaService.contarDatasReservadas(pagamento),
                pagamento.getPercentualReserva(),
                pagamento.getAulaComplemento() != null
                        ? pagamento.getAulaComplemento().getId()
                        : null,
                false);
    }

    /** Cobrança de pacote sem reserva: o formato anterior à #263. */
    public PagamentoResponseDTO(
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
        this(
                id,
                pacienteId,
                pacienteNome,
                planoId,
                valor,
                status,
                dataPagamento,
                formaPagamento,
                dataVencimento,
                periodoInicio,
                periodoFim,
                aulasPacote,
                valorPorAula,
                aulasRealizadas,
                aulasSemProfissional,
                TipoCobranca.PACOTE,
                null,
                null,
                0,
                null,
                null);
    }

    private static BigDecimal valorPorAula(Pagamento pagamento) {
        BigDecimal valor = pagamento.getValor();
        return valor == null
                ? null
                : valor.divide(BigDecimal.valueOf(pagamento.getAulasPacote()), 2, RoundingMode.HALF_UP);
    }
}
