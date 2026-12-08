package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.dto.PeriodoDTO;
import com.carlesso.pilatesapi.dto.RelatorioAulasSemEvolucaoDTO;
import com.carlesso.pilatesapi.dto.SituacaoAulaSemEvolucao;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaRepository.AulasComEvolucaoProjection;
import com.carlesso.pilatesapi.repository.AulaSemEvolucaoProjection;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.util.PeriodoGuard;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Relatório de aulas sem evolução registrada (#234, #293): as realizadas e as que já terminaram sem ninguém marcar.
 *
 * <p>Registrar o atendimento já marca a aula como realizada (#246); olhar só as realizadas escondia justamente a aula
 * que ninguém registrou. A correspondência entre a aula e a evolução está em {@link AulaRepository#findSemEvolucao}.
 */
@Service
public class RelatorioAulasSemEvolucaoService {

    /** Mesmo teto dos relatórios por período do financeiro. */
    static final long LIMITE_DIAS = 366;

    static final String SEM_PROFISSIONAL = "Sem profissional";

    private final AulaRepository aulaRepository;
    private final ProfissionalRepository profissionalRepository;
    private final AgendaProperties agendaProperties;
    private final Clock relogio;

    @Autowired
    public RelatorioAulasSemEvolucaoService(
            AulaRepository aulaRepository,
            ProfissionalRepository profissionalRepository,
            AgendaProperties agendaProperties,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(aulaRepository, profissionalRepository, agendaProperties, Clock.system(ZoneId.of(fusoHorario)));
    }

    RelatorioAulasSemEvolucaoService(
            AulaRepository aulaRepository,
            ProfissionalRepository profissionalRepository,
            AgendaProperties agendaProperties,
            Clock relogio) {
        this.aulaRepository = aulaRepository;
        this.profissionalRepository = profissionalRepository;
        this.agendaProperties = agendaProperties;
        this.relogio = relogio;
    }

    /**
     * @param profissionalId filtro opcional: só as aulas desse profissional, nas linhas e no resumo
     * @param situacao filtro opcional, só das linhas: o resumo continua com todas as situações
     * @throws IllegalArgumentException período ausente, invertido, acima de {@value #LIMITE_DIAS} dias ou volume acima
     *     do teto de registros ({@code 400})
     */
    @Transactional(readOnly = true)
    public RelatorioAulasSemEvolucaoDTO gerar(
            LocalDate inicio, LocalDate fim, Long profissionalId, SituacaoAulaSemEvolucao situacao) {
        PeriodoGuard.exigirPeriodoValido(inicio, fim, LIMITE_DIAS);

        LocalDateTime agora = LocalDateTime.now(relogio);
        LocalDate hoje = agora.toLocalDate();
        // O filtro vai em memória: o período já limita o volume, e parâmetro opcional nulo no JPQL exige casts no
        // PostgreSQL — mesma escolha do relatório de recebimentos.
        List<RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao> pendentes =
                aulaRepository.findSemEvolucao(inicio, fim, hoje).stream()
                        .filter(a -> profissionalId == null || Objects.equals(a.getProfissionalId(), profissionalId))
                        .filter(a -> a.getRealizada() || terminou(a, agora))
                        .map(a -> linha(a, hoje))
                        .toList();
        PeriodoGuard.exigirVolumeSuportado(pendentes.size());

        List<AulasComEvolucaoProjection> comEvolucao =
                aulaRepository.contarComEvolucaoPorProfissional(inicio, fim, hoje).stream()
                        .filter(c -> profissionalId == null || Objects.equals(c.getProfissionalId(), profissionalId))
                        .toList();

        String profissionalNome = profissionalId == null
                ? null
                : profissionalRepository
                        .findById(profissionalId)
                        .map(Profissional::getNome)
                        .orElse(null);
        return new RelatorioAulasSemEvolucaoDTO(
                new PeriodoDTO(inicio, fim),
                new RelatorioAulasSemEvolucaoDTO.Filtros(profissionalId, profissionalNome, situacao),
                resumo(pendentes, comEvolucao),
                situacao == null
                        ? pendentes
                        : pendentes.stream()
                                .filter(a -> a.situacao() == situacao)
                                .toList(),
                agora);
    }

    /** A aula não realizada só é pendência depois do fim do horário; sem horário, a partir do dia seguinte. */
    private boolean terminou(AulaSemEvolucaoProjection aula, LocalDateTime agora) {
        if (aula.getHorario() == null) {
            return aula.getData().isBefore(agora.toLocalDate());
        }
        return !aula.getData()
                .atTime(aula.getHorario())
                .plusMinutes(agendaProperties.duracaoAulaMinutos())
                .isAfter(agora);
    }

    private static RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao linha(AulaSemEvolucaoProjection aula, LocalDate hoje) {
        return new RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao(
                aula.getAulaId(),
                aula.getData(),
                aula.getHorario(),
                aula.getPacienteId(),
                aula.getPacienteNome(),
                aula.getProfissionalId(),
                aula.getProfissionalNome(),
                aula.getRealizada()
                        ? SituacaoAulaSemEvolucao.REALIZADA_SEM_EVOLUCAO
                        : SituacaoAulaSemEvolucao.NAO_MARCADA,
                // Aula marcada como realizada antes da data não está atrasada.
                Math.max(0, ChronoUnit.DAYS.between(aula.getData(), hoje)));
    }

    /** Por nome do profissional; o grupo sem profissional fica por último. */
    private static RelatorioAulasSemEvolucaoDTO.Resumo resumo(
            List<RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao> pendentes,
            List<AulasComEvolucaoProjection> comEvolucao) {
        // A chave nula, que o HashMap aceita, é o grupo sem profissional.
        Map<Long, Contagem> grupos = new HashMap<>();
        Contagem total = new Contagem(null, null);
        for (RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao aula : pendentes) {
            Contagem grupo = grupos.computeIfAbsent(
                    aula.profissionalId(), id -> new Contagem(id, nomeDoGrupo(id, aula.profissionalNome())));
            grupo.somarPendente(aula.situacao());
            total.somarPendente(aula.situacao());
        }
        for (AulasComEvolucaoProjection linha : comEvolucao) {
            Contagem grupo = grupos.computeIfAbsent(
                    linha.getProfissionalId(), id -> new Contagem(id, nomeDoGrupo(id, linha.getProfissionalNome())));
            grupo.comEvolucao += linha.getQuantidade();
            total.comEvolucao += linha.getQuantidade();
        }

        List<RelatorioAulasSemEvolucaoDTO.TotalPorProfissional> porProfissional = grupos.values().stream()
                .sorted(Comparator.comparing((Contagem g) -> g.profissionalId == null)
                        .thenComparing(g -> g.nome, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(g -> g.profissionalId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(Contagem::totalPorProfissional)
                .toList();
        return new RelatorioAulasSemEvolucaoDTO.Resumo(
                total.pendentes(),
                total.consideradas(),
                total.comEvolucao,
                total.naoMarcadas,
                total.realizadasSemEvolucao,
                total.percentualEmDia(),
                porProfissional);
    }

    private static String nomeDoGrupo(Long profissionalId, String nome) {
        return profissionalId == null ? SEM_PROFISSIONAL : nome;
    }

    /** Acumulador dos totais de um profissional, ou do relatório inteiro. */
    private static final class Contagem {
        private final Long profissionalId;
        private final String nome;
        private long comEvolucao;
        private long naoMarcadas;
        private long realizadasSemEvolucao;

        Contagem(Long profissionalId, String nome) {
            this.profissionalId = profissionalId;
            this.nome = nome;
        }

        void somarPendente(SituacaoAulaSemEvolucao situacao) {
            if (situacao == SituacaoAulaSemEvolucao.NAO_MARCADA) {
                naoMarcadas++;
            } else {
                realizadasSemEvolucao++;
            }
        }

        long pendentes() {
            return naoMarcadas + realizadasSemEvolucao;
        }

        long consideradas() {
            return comEvolucao + pendentes();
        }

        /** A divisão inteira arredonda para baixo: 100 só aparece sem nenhuma pendência. */
        Integer percentualEmDia() {
            return consideradas() == 0 ? null : (int) (comEvolucao * 100 / consideradas());
        }

        RelatorioAulasSemEvolucaoDTO.TotalPorProfissional totalPorProfissional() {
            return new RelatorioAulasSemEvolucaoDTO.TotalPorProfissional(
                    profissionalId,
                    nome,
                    pendentes(),
                    consideradas(),
                    comEvolucao,
                    naoMarcadas,
                    realizadasSemEvolucao,
                    percentualEmDia());
        }
    }
}
