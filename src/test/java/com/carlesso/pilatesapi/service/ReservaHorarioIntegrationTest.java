package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaSemEvolucaoProjection;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/**
 * Reserva de horário (#263) no PostgreSQL com as migrations: a aula reservada ocupa a vaga e a grade, fica fora da
 * frequência e das aulas sem evolução, entra no repasse com o seu valor base, e o índice único parcial da V57 só
 * restringe os pacotes.
 */
@PostgresDataJpaTest
class ReservaHorarioIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalTime OITO = LocalTime.of(8, 0);

    @Autowired
    AulaRepository aulaRepository;

    @Autowired
    PagamentoRepository pagamentoRepository;

    @Autowired
    ProfissionalRepository profissionalRepository;

    @Autowired
    BloqueioAgendaRepository bloqueioRepository;

    @Autowired
    DisponibilidadeProfissionalRepository disponibilidadeRepository;

    @Autowired
    SessaoPilatesRepository sessaoRepository;

    @Autowired
    TestEntityManager entityManager;

    AulaService aulaService;

    private int sequencial;

    @BeforeEach
    void setUp() {
        aulaService = new AulaService(
                aulaRepository,
                profissionalRepository,
                new AgendaProperties(60, 3),
                bloqueioRepository,
                disponibilidadeRepository,
                sessaoRepository);
    }

    @Test
    void gerarAulas_comReserva_gravaReservadasEValorBaseQueSomaOPagamento() {
        Profissional camila = entityManager.persist(profissional("Camila"));
        Paciente ana = paciente("Ana", camila);
        Pagamento pagamento = pagamentoPago(plano(ana), LocalDate.of(2026, 3, 2), "355.00");
        pagamento.definirReserva(LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 23), new BigDecimal("70.00"));
        limpar();

        aulaService.gerarAulas(entityManager.find(Pagamento.class, pagamento.getId()));
        limpar();

        List<Aula> aulas = aulaRepository.findByPagamentoIdOrderByData(pagamento.getId());
        assertThat(aulas).hasSize(8);
        assertThat(aulas.stream().filter(Aula::isReservada).map(Aula::getData))
                .containsExactly(LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 18), LocalDate.of(2026, 3, 23));
        assertThat(aulas.stream().map(Aula::getValorBase).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("355.00");
        assertThat(aulas)
                .allSatisfy(a -> assertThat(a.getProfissional().getId()).isEqualTo(camila.getId()));
    }

    @Test
    void aulaReservada_ocupaAVagaDoHorario() {
        Profissional camila = entityManager.persist(profissional("Camila"));
        LocalDate dia = LocalDate.of(2026, 3, 16);
        // Duas aulas normais e uma reservada no mesmo horário: a capacidade (3) está cheia.
        aula(pagamentoPago(plano(paciente("Bia", null)), dia, "400.00"), dia, camila, false);
        aula(pagamentoPago(plano(paciente("Caio", null)), dia, "400.00"), dia, camila, false);
        aula(pagamentoPago(plano(paciente("Ana", null)), dia, "400.00"), dia, camila, true);
        Long quarta = aula(pagamentoPago(plano(paciente("Davi", null)), dia, "400.00"), dia, null, false);
        limpar();

        assertThat(aulaRepository.countConcorrentesDoProfissional(camila.getId(), dia, null, null, quarta))
                .isEqualTo(3);
        assertThatThrownBy(() -> aulaService.atribuirProfissional(quarta, camila.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("capacidade por horário é 3");
        // A grade de ocupação parte das mesmas aulas da agenda: a reservada aparece nela.
        assertThat(aulaRepository.findAgendaPorPeriodo(dia, dia, camila.getId(), null, null))
                .filteredOn(a -> a.reservada())
                .hasSize(1);
    }

    @Test
    void aulaReservada_foraDaFrequenciaEDasAulasSemEvolucao_eNoRepasseComOValorBase() {
        Profissional camila = entityManager.persist(profissional("Camila"));
        Pagamento pagamento = pagamentoPago(plano(paciente("Ana", null)), LocalDate.of(2026, 3, 2), "85.00");
        Long normal = aula(pagamento, LocalDate.of(2026, 3, 2), camila, false);
        Long reservada = aula(pagamento, LocalDate.of(2026, 3, 4), camila, true);
        Aula aulaNormal = entityManager.find(Aula.class, normal);
        aulaNormal.setRealizada(true);
        aulaNormal.setValorBase(new BigDecimal("50.00"));
        entityManager.find(Aula.class, reservada).setValorBase(new BigDecimal("35.00"));
        limpar();

        LocalDate inicio = LocalDate.of(2026, 3, 1);
        LocalDate fim = LocalDate.of(2026, 3, 31);
        assertThat(aulaRepository.findParaFrequencia(inicio, fim))
                .extracting(AulaRepository.AulaFrequenciaProjection::getData)
                .containsExactly(LocalDate.of(2026, 3, 2));
        assertThat(aulaRepository.findRealizadasSemEvolucao(inicio, fim))
                .extracting(AulaSemEvolucaoProjection::getAulaId)
                .containsExactly(normal);
        assertThat(aulaRepository.findRelatorioPagamentoByProfissionalIdAndPeriodo(camila.getId(), inicio, fim))
                .extracting(a -> a.getValorBase().toPlainString() + "/" + a.getReservada())
                .containsExactly("50.00/false", "35.00/true");
    }

    @Test
    void contadoresDoPagamento_reservadaSemProfissionalEntraEmSemProfissional() {
        Pagamento pagamento = pagamentoPago(plano(paciente("Ana", null)), LocalDate.of(2026, 3, 2), "400.00");
        aula(pagamento, LocalDate.of(2026, 3, 4), null, true);
        limpar();

        var contadores =
                aulaRepository.contarPorPagamento(List.of(pagamento.getId())).get(0);
        assertThat(contadores.getRealizadas()).isEqualTo(1);
        assertThat(contadores.getSemProfissional()).isEqualTo(1);
    }

    @Test
    void indiceUnicoParcial_soRestringeOsPacotes() {
        Plano plano = plano(paciente("Ana", null));
        LocalDate dia = LocalDate.of(2026, 3, 18);
        complemento(plano, dia);
        complemento(plano, dia);
        limpar();

        assertThat(pagamentoRepository.findAll())
                .filteredOn(p -> p.getTipo() == TipoCobranca.COMPLEMENTO)
                .hasSize(2);

        pagamentoPago(plano, dia, "400.00");
        assertThatThrownBy(() -> pagamentoPago(plano, dia, "400.00")).isInstanceOf(RuntimeException.class);
    }

    @Test
    void consultasDoScheduler_ignoramComplementosEOProprioPlano() {
        Paciente ana = paciente("Ana", null);
        Plano antigo = plano(ana);
        Plano novo = plano(ana);
        Pagamento dezembro = pagamentoPago(antigo, LocalDate.of(2026, 12, 2), "800.00");
        dezembro.setPeriodoFim(LocalDate.of(2026, 12, 31));
        complemento(antigo, LocalDate.of(2027, 1, 20));
        complemento(novo, LocalDate.of(2027, 1, 25));
        limpar();

        assertThat(pagamentoRepository.findFimDoUltimoPeriodoEmOutrosPlanos(ana.getId(), novo.getId()))
                .isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(pagamentoRepository.findFimDoUltimoPeriodoEmOutrosPlanos(ana.getId(), antigo.getId()))
                .isNull();
        assertThat(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(novo, TipoCobranca.PACOTE))
                .isEmpty();
        assertThat(pagamentoRepository
                        .findTopByPlanoAndTipoOrderByPeriodoFimDesc(antigo, TipoCobranca.PACOTE)
                        .orElseThrow()
                        .getId())
                .isEqualTo(dezembro.getId());
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Paciente paciente(String nome, Profissional padrao) {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome(nome);
        paciente.setEmail("reserva" + sequencial + "@email.com");
        paciente.setCpf(String.format("7%010d", sequencial));
        paciente.setProfissionalPadrao(padrao);
        return entityManager.persist(paciente);
    }

    private Plano plano(Paciente paciente) {
        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("400.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY));
        plano.setHorario(OITO);
        plano.setDataInicio(LocalDate.of(2026, 1, 1));
        return entityManager.persist(plano);
    }

    private Pagamento pagamentoPago(Plano plano, LocalDate inicio, String valor) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal(valor));
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataVencimento(inicio.plusDays(10));
        pagamento.setPeriodoInicio(inicio);
        pagamento.setPeriodoFim(AulaService.fimDoPacote(plano, inicio));
        Pagamento salvo = entityManager.persist(pagamento);
        entityManager.flush();
        return salvo;
    }

    private void complemento(Plano plano, LocalDate dia) {
        Pagamento complemento = new Pagamento();
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        complemento.setPaciente(plano.getPaciente());
        complemento.setPlano(plano);
        complemento.setValor(new BigDecimal("15.00"));
        complemento.setAulasPacote(1);
        complemento.setPercentualReserva(new BigDecimal("70.00"));
        complemento.setDataVencimento(dia.plusDays(10));
        complemento.setPeriodoInicio(dia);
        complemento.setPeriodoFim(dia);
        entityManager.persist(complemento);
        entityManager.flush();
    }

    private Long aula(Pagamento pagamento, LocalDate data, Profissional profissional, boolean reservada) {
        Aula aula = new Aula();
        aula.setPaciente(pagamento.getPaciente());
        aula.setPagamento(pagamento);
        aula.setData(data);
        aula.setHorario(OITO);
        aula.setProfissional(profissional);
        if (reservada) {
            aula.marcarReservada();
        }
        return entityManager.persist(aula).getId();
    }

    private Profissional profissional(String nome) {
        sequencial++;
        Profissional profissional = new Profissional();
        profissional.setNome(nome);
        profissional.setEmail(nome.toLowerCase() + sequencial + "@reserva.com");
        profissional.setCpf(String.format("6%010d", sequencial));
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        return profissional;
    }
}
