package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.SessaoPilates;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoSessao;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.support.MetricsTestConfig;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/** Aulas geradas na criação da cobrança, sem esperar o pagamento (#284). */
@PostgresDataJpaTest
@Import({PagamentoService.class, PagamentoExclusaoService.class, AulaService.class, MetricsTestConfig.class})
@EnableConfigurationProperties({AppProperties.class, AgendaProperties.class})
@TestPropertySource(
        properties = {
            "app.cobranca.cron-vencidos=0 0 6 * * *",
            "app.cobranca.cron-cobrancas-futuras=0 0 7 * * *",
            "app.cobranca.vencimento-dias=10",
            "app.agenda.duracao-aula-minutos=60",
            "app.agenda.capacidade-por-horario=3"
        })
class AulasNaCriacaoDaCobrancaIntegrationTest extends PostgresTestcontainerSupport {

    /** Quarta-feira sempre futura: as regras de reservada e feriado dependem de a data já ter passado. */
    private static final LocalDate D1 = LocalDate.now().plusDays(14).with(TemporalAdjusters.next(DayOfWeek.WEDNESDAY));

    private static final LocalDate D2 = D1.plusWeeks(1);
    private static final LocalDate D3 = D1.plusWeeks(2);
    private static final LocalDate D4 = D1.plusWeeks(3);

    @Autowired
    PagamentoService service;

    @Autowired
    PagamentoExclusaoService exclusao;

    @Autowired
    PagamentoRepository pagamentos;

    @Autowired
    AulaRepository aulas;

    @Autowired
    TestEntityManager em;

    @Test
    void criar_geraAsAulasEPagarNaoDuplicaNemDesfazRemarcacao() {
        Long id = criar(plano());
        assertThat(datas(id)).containsExactly(D1, D2, D3, D4);
        assertThat(soma(id)).isEqualByComparingTo("400.00");
        assertThat(aulas.findAgendaPorPeriodo(D1, D1, null, null, null)).hasSize(1);

        aula(id, D2).setData(D2.plusDays(1));
        aula(id, D1).setRealizada(true);
        limpar();
        service.pagar(id, LocalDate.now(), null);
        limpar();

        assertThat(datas(id)).containsExactly(D1, D2.plusDays(1), D3, D4);
        assertThat(aula(id, D1).isRealizada()).isTrue();
        assertThat(pagamentos.findById(id).orElseThrow().getStatus()).isEqualTo(StatusPagamento.PAGO);
    }

    @Test
    void cobrancaVencida_mantemAsAulas() {
        Plano plano = plano();
        Long id = service.criar(new PagamentoRequestDTO(
                        plano.getPaciente().getId(),
                        plano.getId(),
                        new BigDecimal("400.00"),
                        LocalDate.now().minusDays(1),
                        D1))
                .id();
        service.atualizarVencidos();
        limpar();

        assertThat(pagamentos.findById(id).orElseThrow().getStatus()).isEqualTo(StatusPagamento.VENCIDO);
        assertThat(datas(id)).hasSize(4);
    }

    @Test
    void aulaRealizadaDeCobrancaEmAberto_entraNoRepasse() {
        Long id = criar(plano());
        Profissional profissional = profissional();
        aula(id, D1).setProfissional(profissional);
        aula(id, D1).setRealizada(true);
        limpar();

        assertThat(aulas.findRelatorioPagamentoByProfissionalIdAndPeriodo(profissional.getId(), D1, D4))
                .singleElement()
                .satisfies(a -> assertThat(a.getValorBase()).isEqualByComparingTo("100.00"));
    }

    @Test
    void ajustarParaMenosEParaMais_acompanhaOPacoteEPreservaARemarcada() {
        Long id = criar(plano());
        aula(id, D1).setData(D1.plusDays(1));
        limpar();

        ajustar(id, 2, null, null);
        assertThat(datas(id)).containsExactly(D1.plusDays(1), D2);
        assertThat(soma(id)).isEqualByComparingTo("200.00");
        assertThat(pagamentos.findById(id).orElseThrow().getPeriodoFim()).isEqualTo(D2);

        ajustar(id, 4, null, null);
        assertThat(datas(id)).containsExactly(D1.plusDays(1), D2, D3, D4);
        assertThat(soma(id)).isEqualByComparingTo("400.00");
        assertThat(pagamentos.findById(id).orElseThrow().getPeriodoFim()).isEqualTo(D4);
    }

    @Test
    void ajustarReserva_aplicaEDesfazNasAulas() {
        Long id = criar(plano());

        ajustar(id, 4, D3, D4);
        assertThat(aula(id, D2).isReservada()).isFalse();
        assertThat(aula(id, D3).isReservada()).isTrue();
        assertThat(aula(id, D4).isRealizada()).isTrue();
        assertThat(soma(id)).isEqualByComparingTo("340.00");
        assertThat(aula(id, D3).getValorBase()).isEqualByComparingTo("70.00");

        ajustar(id, 4, null, null);
        assertThat(aulas.findTodasDoPagamento(id)).noneMatch(a -> a.isReservada() || a.isRealizada());
        assertThat(soma(id)).isEqualByComparingTo("400.00");
    }

    @Test
    void ajustarReservaSobreFeriado_reservadaVenceEOFeriadoVolta() {
        feriado(D3);
        Long id = criar(plano());
        assertThat(aula(id, D3).isFeriado()).isTrue();

        ajustar(id, 4, D3, D3);
        assertThat(aula(id, D3).isReservada()).isTrue();
        assertThat(aula(id, D3).isFeriado()).isFalse();

        ajustar(id, 4, null, null);
        assertThat(aula(id, D3).isReservada()).isFalse();
        assertThat(aula(id, D3).isFeriado()).isTrue();
        assertThat(aula(id, D3).isRealizada()).isTrue();
    }

    @Test
    void ajustarComDataDeOutraCobranca_aDataContaNoPacote() {
        Plano plano = plano();
        Pagamento outra = antiga(plano, D1.minusWeeks(8));
        Aula ocupada = new Aula();
        ocupada.setPaciente(plano.getPaciente());
        ocupada.setPagamento(outra);
        ocupada.setData(D1);
        em.persist(ocupada);
        Long id = criar(plano);
        assertThat(datas(id)).containsExactly(D2, D3, D4);

        ajustar(id, 3, null, null);
        assertThat(datas(id)).containsExactly(D2, D3);
        ajustar(id, 4, null, null);
        assertThat(datas(id)).containsExactly(D2, D3, D4);
    }

    @Test
    void ajustarQueRemoveriaAulaConfirmada_recusa() {
        Long id = criar(plano());
        confirmar(id, D4);

        assertThatThrownBy(() -> service.ajustarPacote(id, new PagamentoPacoteRequestDTO(3, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("confirmação");
        assertThat(aulas.findTodasDoPagamento(id)).hasSize(4);
    }

    @Test
    void ajustarDepoisDeConverterReserva_recusa() {
        Long id = criar(plano());
        ajustar(id, 4, D4, D4);
        service.converterReserva(aula(id, D4).getId(), null);
        limpar();

        assertThatThrownBy(() -> service.ajustarPacote(id, new PagamentoPacoteRequestDTO(3, null)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("convertida");
        assertThatThrownBy(() -> exclusao.excluir(id, "recepcao@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("convertida");
    }

    @Test
    void cobrancaAntigaSemAulas_ajusteNaoGeraEConfirmacaoGera() {
        Long id = antiga(plano(), D1).getId();

        ajustar(id, 3, null, null);
        assertThat(datas(id)).isEmpty();

        service.pagar(id, LocalDate.now(), null);
        limpar();
        assertThat(datas(id)).containsExactly(D1, D2, D3);
    }

    @Test
    void excluirComAulasIntocadas_apagaTudo() {
        Long id = criar(plano());

        exclusao.excluir(id, "recepcao@email.com");
        limpar();

        assertThat(pagamentos.findById(id)).isEmpty();
        assertThat(aulas.findTodasDoPagamento(id)).isEmpty();
    }

    @Test
    void excluirComAulaConfirmadaDeFeriadoOuComSessao_recusaSemApagar() {
        Long confirmada = criar(plano());
        confirmar(confirmada, D2);

        Long comSessao = criar(plano());
        SessaoPilates sessao = new SessaoPilates();
        sessao.setAula(aula(comSessao, D2));
        sessao.setPaciente(aula(comSessao, D2).getPaciente());
        sessao.setData(D2);
        sessao.setTipo(TipoSessao.PILATES);
        Profissional profissional = profissional();
        sessao.setProfissional(profissional);
        em.persist(sessao);

        feriado(D4);
        Long deFeriado = criar(plano());

        recusaExclusao(confirmada, "confirmação");
        recusaExclusao(comSessao, "sessão");
        recusaExclusao(deFeriado, "feriado");
    }

    private void recusaExclusao(Long id, String motivo) {
        limpar();
        assertThatThrownBy(() -> exclusao.excluir(id, "recepcao@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining(motivo);
        limpar();
        assertThat(pagamentos.findById(id)).isPresent();
        assertThat(datas(id)).hasSize(4);
    }

    private Long criar(Plano plano) {
        Long id = service.criar(new PagamentoRequestDTO(
                        plano.getPaciente().getId(), plano.getId(), new BigDecimal("400.00"), D1.plusDays(9), D1))
                .id();
        limpar();
        return id;
    }

    private void ajustar(Long id, int pacote, LocalDate inicio, LocalDate fim) {
        service.ajustarPacote(id, new PagamentoPacoteRequestDTO(pacote, null, inicio, fim));
        limpar();
    }

    private void confirmar(Long id, LocalDate data) {
        aula(id, data)
                .registrarConfirmacao(
                        StatusConfirmacao.CONFIRMADA, null, null, "recepcao@email.com", LocalDateTime.now());
        limpar();
    }

    private void feriado(LocalDate data) {
        BloqueioAgenda bloqueio = new BloqueioAgenda();
        bloqueio.setTipo(TipoBloqueio.FERIADO);
        bloqueio.setDataInicio(data);
        bloqueio.setDataFim(data);
        bloqueio.setMotivo("Feriado");
        em.persist(bloqueio);
        limpar();
    }

    private Pagamento antiga(Plano plano, LocalDate inicio) {
        Pagamento p = new Pagamento();
        p.setPaciente(plano.getPaciente());
        p.setPlano(plano);
        p.setValor(new BigDecimal("400.00"));
        p.setAulasPacote(4);
        p.setDataVencimento(inicio.plusDays(9));
        p.setPeriodoInicio(inicio);
        p.setPeriodoFim(inicio.plusWeeks(3));
        return em.persistAndFlush(p);
    }

    private Profissional profissional() {
        Profissional profissional = new Profissional();
        profissional.setNome("Camila");
        profissional.setEmail("camila@aulas284.com");
        profissional.setCpf("98765432100");
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        return em.persist(profissional);
    }

    private Plano plano() {
        String cpf = String.valueOf(System.nanoTime());
        Paciente paciente = new Paciente();
        paciente.setNome("Ana");
        paciente.setCpf(cpf.substring(cpf.length() - 11));
        paciente.setEmail(cpf + "@email.com");
        em.persist(paciente);
        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("400.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY));
        plano.setHorario(LocalTime.of(8, 0));
        plano.setDataInicio(D1);
        return em.persistAndFlush(plano);
    }

    private Aula aula(Long pagamentoId, LocalDate data) {
        return aulas.findTodasDoPagamento(pagamentoId).stream()
                .filter(a -> a.getData().equals(data))
                .findFirst()
                .orElseThrow();
    }

    private List<LocalDate> datas(Long pagamentoId) {
        return aulas.findTodasDoPagamento(pagamentoId).stream()
                .map(Aula::getData)
                .toList();
    }

    private BigDecimal soma(Long pagamentoId) {
        return aulas.findTodasDoPagamento(pagamentoId).stream()
                .map(Aula::getValorBase)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void limpar() {
        em.flush();
        em.clear();
    }
}
