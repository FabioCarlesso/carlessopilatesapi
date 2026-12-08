package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano.A_ENCERRAR;
import static com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano.ENCERRADO;
import static com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano.SEM_COBRANCA;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PlanoSemCobranca;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** Planos sem cobrança vigente (#292) contra o PostgreSQL: cobertura, situações, limites de data e totais. */
@PostgresDataJpaTest
class RelatorioPlanosSemCobrancaServiceIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 8);

    @Autowired
    PlanoRepository planoRepository;

    @Autowired
    PagamentoRepository pagamentoRepository;

    @Autowired
    AulaRepository aulaRepository;

    @Autowired
    TestEntityManager entityManager;

    RelatorioPlanosSemCobrancaService service;

    private int sequencial;

    @BeforeEach
    void setUp() {
        // 23:30 de 08/12 no estúdio, já 09/12 em UTC: o dia é o do estúdio.
        Clock relogio = Clock.fixed(Instant.parse("2026-12-09T02:30:00Z"), ZoneId.of("America/Sao_Paulo"));
        service = new RelatorioPlanosSemCobrancaService(planoRepository, pagamentoRepository, aulaRepository, relogio);
    }

    @Test
    void gerar_situacoesLimitesEOrdem() {
        plano("Sem B", HOJE.plusDays(15));
        plano("sem A", HOJE.minusDays(40));
        plano("Começa depois", HOJE.plusDays(16));
        cobranca(plano("Ontem"), HOJE.minusDays(1));
        cobranca(plano("Antigo"), HOJE.minusDays(20));
        cobranca(plano("No limite"), HOJE.plusDays(15));
        cobranca(plano("Hoje"), HOJE);
        cobranca(plano("Coberto"), HOJE.plusDays(16));

        assertThat(gerar(15))
                .extracting(
                        i -> i.paciente().nome(),
                        PlanoSemCobranca::situacao,
                        PlanoSemCobranca::periodoFim,
                        PlanoSemCobranca::diasRestantes)
                .containsExactly(
                        tuple("sem A", SEM_COBRANCA, null, null),
                        tuple("Sem B", SEM_COBRANCA, null, null),
                        tuple("Antigo", ENCERRADO, HOJE.minusDays(20), -20L),
                        tuple("Ontem", ENCERRADO, HOJE.minusDays(1), -1L),
                        tuple("Hoje", A_ENCERRAR, HOJE, 0L),
                        tuple("No limite", A_ENCERRAR, HOJE.plusDays(15), 15L));
        assertThat(gerar(0)).extracting(i -> i.paciente().nome()).containsExactly("sem A", "Antigo", "Ontem", "Hoje");
    }

    @ParameterizedTest
    @EnumSource(StatusPagamento.class)
    void gerar_cobrancaSeguinteEmQualquerStatus_cobre(StatusPagamento status) {
        Plano plano = plano("Ana");
        cobranca(plano, HOJE.minusDays(1));
        cobranca(plano, HOJE.plusDays(30)).setStatus(status);

        assertThat(gerar(15)).isEmpty();
    }

    @Test
    void gerar_trocaDePlano_aCobrancaDoPlanoAntigoCobre() {
        Plano antigo = plano("Ana");
        antigo.setAtivo(false);
        cobranca(antigo, HOJE.plusDays(30));
        plano(antigo.getPaciente(), HOJE);

        assertThat(gerar(15)).isEmpty();
        assertThat(gerar(30)).extracting(PlanoSemCobranca::situacao).containsExactly(A_ENCERRAR);
    }

    @Test
    void gerar_trocaDePlanoQueAindaVaiComecar_naoApareceAntesDaAntecedencia() {
        Plano antigo = plano("Ana");
        antigo.setAtivo(false);
        cobranca(antigo, HOJE.minusDays(5));
        plano(antigo.getPaciente(), HOJE.plusDays(20));

        assertThat(gerar(15)).isEmpty();
        assertThat(gerar(20)).singleElement().satisfies(item -> {
            assertThat(item.situacao()).isEqualTo(ENCERRADO);
            assertThat(item.periodoInicioSugerido()).isEqualTo(HOJE.plusDays(20));
        });
    }

    @Test
    void gerar_complementoNaoCobre() {
        Plano plano = plano("Ana");
        cobranca(plano, HOJE.plusDays(30)).setTipo(TipoCobranca.COMPLEMENTO);

        assertThat(gerar(15)).extracting(PlanoSemCobranca::situacao).containsExactly(SEM_COBRANCA);
    }

    @Test
    void gerar_planoOuPacienteInativo_naoAparece() {
        plano("Plano inativo").setAtivo(false);
        plano("Paciente inativo").getPaciente().setAtivo(false);

        assertThat(gerar(15)).isEmpty();
    }

    @Test
    void gerar_aulasInicioSugeridoETotais() {
        Plano ana = plano("Ana");
        Pagamento pagamento = cobranca(ana, HOJE.minusDays(2));
        aula(pagamento, HOJE.minusDays(9), true);
        aula(pagamento, HOJE.minusDays(2), false);
        plano("Bia", HOJE.minusDays(3));
        cobranca(plano("Caio"), HOJE.plusDays(3));
        limpar();

        var relatorio = service.gerar(15);

        assertThat(relatorio.planos())
                .extracting(
                        i -> i.paciente().nome(),
                        PlanoSemCobranca::aulasRealizadas,
                        PlanoSemCobranca::aulasPacote,
                        PlanoSemCobranca::periodoInicioSugerido)
                .containsExactly(
                        tuple("Bia", null, null, HOJE.minusDays(3)),
                        tuple("Ana", 1L, 8, HOJE.minusDays(1)),
                        tuple("Caio", 0L, 8, HOJE.plusDays(4)));
        assertThat(relatorio.planos().get(1).plano().diasSemana())
                .containsExactly(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY);
        assertThat(relatorio.totais().total()).isEqualTo(3);
        assertThat(relatorio.totais().semCobranca()).isEqualTo(1);
        assertThat(relatorio.totais().encerrados()).isEqualTo(1);
        assertThat(relatorio.totais().aEncerrar()).isEqualTo(1);
        // O "a encerrar" ainda está coberto: só Ana e Bia.
        assertThat(relatorio.totais().valorNaoLancado()).isEqualByComparingTo("600.00");
        assertThat(relatorio.geradoEm().toLocalDate()).isEqualTo(HOJE);
    }

    @Test
    void gerar_numeroDeConsultasNaoCresceComOsPacientes() {
        for (int i = 0; i < 5; i++) {
            cobranca(plano("Paciente " + i), HOJE);
        }
        limpar();
        Statistics estatisticas = entityManager
                .getEntityManager()
                .getEntityManagerFactory()
                .unwrap(SessionFactory.class)
                .getStatistics();
        estatisticas.setStatisticsEnabled(true);
        estatisticas.clear();

        assertThat(service.gerar(15).planos()).hasSize(5);
        // Coberturas, planos e aulas realizadas.
        assertThat(estatisticas.getPrepareStatementCount()).isEqualTo(3);
    }

    @Test
    void gerar_antecedenciaForaDoLimite_recusa() {
        assertThatThrownBy(() -> service.gerar(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.gerar(61)).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.gerar(60).planos()).isEmpty();
    }

    private List<PlanoSemCobranca> gerar(int dias) {
        limpar();
        return service.gerar(dias).planos();
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Plano plano(String nome) {
        return plano(nome, LocalDate.of(2026, 1, 5));
    }

    private Plano plano(String nome, LocalDate inicio) {
        Paciente paciente = new Paciente();
        paciente.setNome(nome);
        paciente.setCpf(String.format("%011d", ++sequencial));
        paciente.setEmail("sem-cobranca" + sequencial + "@email.com");
        return plano(entityManager.persist(paciente), inicio);
    }

    private Plano plano(Paciente paciente, LocalDate inicio) {
        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("300.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY, DayOfWeek.MONDAY));
        plano.setDataInicio(inicio);
        return entityManager.persist(plano);
    }

    private Pagamento cobranca(Plano plano, LocalDate fim) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setValor(plano.getValor());
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setPeriodoInicio(fim.minusDays(28));
        pagamento.setPeriodoFim(fim);
        pagamento.setDataVencimento(fim.minusDays(18));
        return entityManager.persist(pagamento);
    }

    private void aula(Pagamento pagamento, LocalDate data, boolean realizada) {
        Aula aula = new Aula();
        aula.setPaciente(pagamento.getPaciente());
        aula.setPagamento(pagamento);
        aula.setData(data);
        aula.setRealizada(realizada);
        entityManager.persist(aula);
    }
}
