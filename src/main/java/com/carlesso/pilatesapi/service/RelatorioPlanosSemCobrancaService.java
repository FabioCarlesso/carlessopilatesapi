package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.DadosPlanoSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PacienteSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PlanoSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.TotaisSemCobranca;
import com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaRepository.ContadoresAulasPagamentoProjection;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository.CoberturaPacienteProjection;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Planos ativos sem cobrança vigente (#292). Com a geração automática desligada (#271), a renovação que ninguém lança
 * tira o paciente da agenda e da cobrança sem aviso; este relatório aponta o que falta lançar.
 */
@Service
public class RelatorioPlanosSemCobrancaService {

    static final int LIMITE_DIAS = 60;

    private static final Comparator<PlanoSemCobranca> ORDEM = Comparator.comparing(PlanoSemCobranca::situacao)
            .thenComparing(PlanoSemCobranca::periodoFim, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(item -> item.paciente().nome(), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(item -> item.plano().id());

    private final PlanoRepository planoRepository;
    private final PagamentoRepository pagamentoRepository;
    private final AulaRepository aulaRepository;
    private final Clock relogio;

    @Autowired
    public RelatorioPlanosSemCobrancaService(
            PlanoRepository planoRepository,
            PagamentoRepository pagamentoRepository,
            AulaRepository aulaRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(planoRepository, pagamentoRepository, aulaRepository, Clock.system(ZoneId.of(fusoHorario)));
    }

    RelatorioPlanosSemCobrancaService(
            PlanoRepository planoRepository,
            PagamentoRepository pagamentoRepository,
            AulaRepository aulaRepository,
            Clock relogio) {
        this.planoRepository = planoRepository;
        this.pagamentoRepository = pagamentoRepository;
        this.aulaRepository = aulaRepository;
        this.relogio = relogio;
    }

    /**
     * @param dias antecedência: até quantos dias antes do fim do período o plano já aparece
     * @throws IllegalArgumentException antecedência fora de 0–{@value #LIMITE_DIAS} ({@code 400})
     */
    @Transactional(readOnly = true)
    public RelatorioPlanosSemCobrancaDTO gerar(int dias) {
        if (dias < 0 || dias > LIMITE_DIAS) {
            throw new IllegalArgumentException("dias deve estar entre 0 e " + LIMITE_DIAS);
        }
        LocalDateTime agora = LocalDateTime.now(relogio);
        LocalDate hoje = agora.toLocalDate();
        LocalDate limite = hoje.plusDays(dias);

        Map<Long, CoberturaPacienteProjection> coberturas =
                pagamentoRepository.findCoberturaDosPacientesAtivos().stream()
                        .collect(Collectors.toMap(CoberturaPacienteProjection::getPacienteId, c -> c));
        // O plano que só começa depois da antecedência ainda não tem o que cobrar, mesmo com o período anterior
        // vencido.
        List<Plano> planos = planoRepository.findAtivosDePacientesAtivos().stream()
                .filter(plano -> !plano.getDataInicio().isAfter(limite))
                .filter(plano -> descoberto(coberturas.get(plano.getPaciente().getId()), limite))
                .toList();
        Map<Long, Long> realizadas = aulasRealizadas(planos, coberturas);

        List<PlanoSemCobranca> itens = planos.stream()
                .map(plano -> item(plano, coberturas.get(plano.getPaciente().getId()), realizadas, hoje))
                .sorted(ORDEM)
                .toList();
        return new RelatorioPlanosSemCobrancaDTO(dias, totais(itens), itens, agora);
    }

    private static boolean descoberto(CoberturaPacienteProjection cobertura, LocalDate limite) {
        return cobertura == null || !cobertura.getPeriodoFim().isAfter(limite);
    }

    /** Aulas realizadas das últimas cobranças listadas, por id do pagamento, numa consulta só. */
    private Map<Long, Long> aulasRealizadas(List<Plano> planos, Map<Long, CoberturaPacienteProjection> coberturas) {
        List<Long> pagamentos = planos.stream()
                .map(plano -> coberturas.get(plano.getPaciente().getId()))
                .filter(Objects::nonNull)
                .map(CoberturaPacienteProjection::getPagamentoId)
                .distinct()
                .toList();
        if (pagamentos.isEmpty()) {
            return Map.of();
        }
        return aulaRepository.contarPorPagamento(pagamentos).stream()
                .collect(Collectors.toMap(
                        ContadoresAulasPagamentoProjection::getPagamentoId,
                        ContadoresAulasPagamentoProjection::getRealizadas));
    }

    private static PlanoSemCobranca item(
            Plano plano, CoberturaPacienteProjection cobertura, Map<Long, Long> realizadas, LocalDate hoje) {
        Paciente paciente = plano.getPaciente();
        var dadosPaciente = new PacienteSemCobranca(paciente.getId(), paciente.getNome(), paciente.getTelefone());
        var dadosPlano = new DadosPlanoSemCobranca(
                plano.getId(),
                plano.getTipo(),
                plano.getFrequenciaSemanal(),
                plano.getDiasSemana().stream().sorted().toList(),
                plano.getHorario(),
                plano.getValor());
        if (cobertura == null) {
            return new PlanoSemCobranca(
                    dadosPaciente,
                    dadosPlano,
                    SituacaoCobrancaPlano.SEM_COBRANCA,
                    null,
                    null,
                    null,
                    null,
                    plano.getDataInicio());
        }
        LocalDate fim = cobertura.getPeriodoFim();
        LocalDate seguinte = fim.plusDays(1);
        return new PlanoSemCobranca(
                dadosPaciente,
                dadosPlano,
                fim.isBefore(hoje) ? SituacaoCobrancaPlano.ENCERRADO : SituacaoCobrancaPlano.A_ENCERRAR,
                fim,
                ChronoUnit.DAYS.between(hoje, fim),
                realizadas.getOrDefault(cobertura.getPagamentoId(), 0L),
                cobertura.getAulasPacote(),
                plano.getDataInicio().isAfter(seguinte) ? plano.getDataInicio() : seguinte);
    }

    private static TotaisSemCobranca totais(List<PlanoSemCobranca> itens) {
        Map<SituacaoCobrancaPlano, Long> porSituacao = itens.stream()
                .collect(Collectors.groupingBy(
                        PlanoSemCobranca::situacao,
                        () -> new EnumMap<>(SituacaoCobrancaPlano.class),
                        Collectors.counting()));
        BigDecimal valorNaoLancado = itens.stream()
                .filter(item -> item.situacao() != SituacaoCobrancaPlano.A_ENCERRAR)
                .map(item -> item.plano().valor())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new TotaisSemCobranca(
                itens.size(),
                porSituacao.getOrDefault(SituacaoCobrancaPlano.SEM_COBRANCA, 0L),
                porSituacao.getOrDefault(SituacaoCobrancaPlano.ENCERRADO, 0L),
                porSituacao.getOrDefault(SituacaoCobrancaPlano.A_ENCERRAR, 0L),
                valorNaoLancado);
    }
}
