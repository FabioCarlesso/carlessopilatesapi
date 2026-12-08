package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** Planos ativos sem cobrança vigente, ou com ela perto do fim (#292): as renovações que a equipe precisa lançar. */
public record RelatorioPlanosSemCobrancaDTO(
        @Schema(description = "Antecedência aplicada, em dias") int dias,
        TotaisSemCobranca totais,
        List<PlanoSemCobranca> planos,
        LocalDateTime geradoEm) {

    @Schema(
            description =
                    "Totais das linhas; valorNaoLancado soma o valor dos planos SEM_COBRANCA e ENCERRADO, e não o dos"
                            + " A_ENCERRAR")
    public record TotaisSemCobranca(
            long total, long semCobranca, long encerrados, long aEncerrar, BigDecimal valorNaoLancado) {}

    @Schema(
            description =
                    "periodoFim, diasRestantes (negativo se encerrado), aulasRealizadas e aulasPacote são da última"
                            + " cobrança do paciente, e null sem cobrança")
    public record PlanoSemCobranca(
            PacienteSemCobranca paciente,
            DadosPlanoSemCobranca plano,
            SituacaoCobrancaPlano situacao,
            LocalDate periodoFim,
            Long diasRestantes,
            Long aulasRealizadas,
            Integer aulasPacote,
            LocalDate periodoInicioSugerido) {}

    public record PacienteSemCobranca(Long id, String nome, String telefone) {}

    public record DadosPlanoSemCobranca(
            Long id,
            TipoPagamento tipo,
            FrequenciaSemanal frequenciaSemanal,
            List<DayOfWeek> diasSemana,
            LocalTime horario,
            BigDecimal valor) {}
}
