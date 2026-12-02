package com.carlesso.pilatesapi.scheduler;

import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import com.carlesso.pilatesapi.security.UsuarioAuditorAware;
import com.carlesso.pilatesapi.service.AulaService;
import com.carlesso.pilatesapi.service.PagamentoService;
import com.carlesso.pilatesapi.support.MetricsTestConfig;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

@PostgresDataJpaTest
@Import({PagamentoService.class, AulaService.class, CobrancaScheduler.class, MetricsTestConfig.class})
@EnableConfigurationProperties({AppProperties.class, AgendaProperties.class})
@TestPropertySource(
        properties = {
            "app.cobranca.cron-vencidos=0 0 6 * * *",
            "app.cobranca.cron-cobrancas-futuras=0 0 7 * * *",
            "app.cobranca.vencimento-dias=10",
            "app.agenda.duracao-aula-minutos=60",
            "app.agenda.capacidade-por-horario=3"
        })
class CobrancaSchedulerIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private CobrancaScheduler scheduler;

    @Autowired
    private PagamentoService pagamentoService;

    @Autowired
    private PagamentoRepository pagamentoRepository;

    @Autowired
    private PlanoRepository planoRepository;

    @Autowired
    private PacienteRepository pacienteRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private MeterRegistry meterRegistry;

    @Value("${app.fuso-horario:America/Sao_Paulo}")
    private String fusoHorario;

    /**
     * Hoje no fuso da clínica, o mesmo relógio que a geração de cobranças usa. {@code LocalDate.now()} usa o fuso da
     * JVM (UTC na CI) e, entre 21h e meia-noite de Brasília, já está no dia seguinte: a conta de dias erra por um.
     */
    private LocalDate hoje() {
        return LocalDate.now(ZoneId.of(fusoHorario));
    }

    @BeforeEach
    void limpar() {
        pagamentoRepository.deleteAll();
        planoRepository.deleteAll();
        pacienteRepository.deleteAll();
        entityManager.flush();
    }

    // ── atualizarPagamentosVencidos ──────────────────────────────────────

    @Test
    void atualizarVencidos_marcaVencidoPagamentoPendenteSuperado() {
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        Pagamento pendente = pagamentoRepository.save(pagamento(
                paciente, plano, StatusPagamento.PENDENTE, LocalDate.now().minusDays(1)));

        scheduler.atualizarPagamentosVencidos();

        Pagamento atualizado = pagamentoRepository.findById(pendente.getId()).orElseThrow();
        assertThat(atualizado.getStatus()).isEqualTo(StatusPagamento.VENCIDO);
    }

    @Test
    void atualizarVencidos_registraSystemComoAutorDaAlteracao() {
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        Pagamento pendente = pagamentoRepository.save(pagamento(
                paciente, plano, StatusPagamento.PENDENTE, LocalDate.now().minusDays(1)));

        scheduler.atualizarPagamentosVencidos();
        entityManager.flush();
        entityManager.clear();

        Pagamento atualizado = pagamentoRepository.findById(pendente.getId()).orElseThrow();
        assertThat(atualizado.getAlteradoPor()).isEqualTo(UsuarioAuditorAware.SISTEMA);
        assertThat(atualizado.getDataAtualizacao()).isNotNull();
    }

    @Test
    void atualizarVencidos_naoAlteraPendenteDentroDoVencimento() {
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        Pagamento pendente =
                pagamentoRepository.save(pagamento(paciente, plano, StatusPagamento.PENDENTE, LocalDate.now()));

        scheduler.atualizarPagamentosVencidos();

        Pagamento resultado = pagamentoRepository.findById(pendente.getId()).orElseThrow();
        assertThat(resultado.getStatus()).isEqualTo(StatusPagamento.PENDENTE);
    }

    @Test
    void atualizarVencidos_naoAlteraPagamentoJaConfirmado() {
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        Pagamento pago = pagamentoRepository.save(
                pagamento(paciente, plano, StatusPagamento.PAGO, LocalDate.now().minusDays(5)));

        scheduler.atualizarPagamentosVencidos();

        Pagamento resultado = pagamentoRepository.findById(pago.getId()).orElseThrow();
        assertThat(resultado.getStatus()).isEqualTo(StatusPagamento.PAGO);
    }

    @Test
    void atualizarVencidos_retornaContagemCorreta() {
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        pagamentoRepository.save(pagamento(
                paciente, plano, StatusPagamento.PENDENTE, LocalDate.now().minusDays(3)));
        pagamentoRepository.save(pagamento(
                paciente,
                plano,
                StatusPagamento.PENDENTE,
                LocalDate.now().minusDays(2),
                LocalDate.now().minusDays(60),
                LocalDate.now().minusDays(31)));
        pagamentoRepository.save(pagamento(
                paciente,
                plano,
                StatusPagamento.PENDENTE,
                LocalDate.now().plusDays(1),
                LocalDate.now().plusDays(2),
                LocalDate.now().plusDays(32)));

        assertThat(pagamentoService.atualizarVencidos()).isEqualTo(2);
    }

    // ── gerarCobrancasFuturas ────────────────────────────────────────────

    @Test
    void gerarCobrancasFuturas_geraPagamentoParaPlanSemCobrancaExistente() {
        Paciente paciente = pacienteRepository.save(paciente("Bia", "bia@email.com", "22233344455", true));
        planoRepository.save(plano(paciente));

        scheduler.gerarCobrancasFuturas();

        List<Pagamento> pagamentos = pagamentoRepository.findByPacienteId(paciente.getId());
        assertThat(pagamentos).hasSize(1);
        assertThat(pagamentos.get(0).getStatus()).isEqualTo(StatusPagamento.PENDENTE);
    }

    @Test
    void gerarCobrancasFuturas_registraSystemComoAutorDaCobranca() {
        Paciente paciente = pacienteRepository.save(paciente("Bia", "bia@email.com", "22233344455", true));
        planoRepository.save(plano(paciente));

        scheduler.gerarCobrancasFuturas();

        Pagamento gerado =
                pagamentoRepository.findByPacienteId(paciente.getId()).get(0);
        assertThat(gerado.getCriadoPor()).isEqualTo(UsuarioAuditorAware.SISTEMA);
        assertThat(gerado.getDataCriacao()).isNotNull();
    }

    @Test
    void gerarCobrancasFuturas_geraPagamentoQuandoFaltam7DiasOuMenosParaFimDoPeriodo() {
        Paciente paciente = pacienteRepository.save(paciente("Bia", "bia@email.com", "22233344455", true));
        Plano plano = planoRepository.save(plano(paciente));
        LocalDate periodoFim = hoje().plusDays(6);
        LocalDate periodoInicio = periodoFim.minusMonths(1).plusDays(1);
        pagamentoRepository.save(
                pagamento(paciente, plano, StatusPagamento.PENDENTE, hoje().plusDays(10), periodoInicio, periodoFim));

        scheduler.gerarCobrancasFuturas();

        List<Pagamento> pagamentos = pagamentoRepository.findByPacienteId(paciente.getId());
        assertThat(pagamentos).hasSize(2);
    }

    @Test
    void gerarCobrancasFuturas_naoGeraPagamentoQuandoPeriodoAindaEstaLonge() {
        Paciente paciente = pacienteRepository.save(paciente("Bia", "bia@email.com", "22233344455", true));
        Plano plano = planoRepository.save(plano(paciente));
        LocalDate periodoFim = hoje().plusDays(15);
        LocalDate periodoInicio = periodoFim.minusMonths(1).plusDays(1);
        pagamentoRepository.save(
                pagamento(paciente, plano, StatusPagamento.PENDENTE, hoje().plusDays(10), periodoInicio, periodoFim));

        scheduler.gerarCobrancasFuturas();

        List<Pagamento> pagamentos = pagamentoRepository.findByPacienteId(paciente.getId());
        assertThat(pagamentos).hasSize(1);
    }

    @Test
    void gerarCobrancasFuturas_ignoraPlanoDePacienteInativo() {
        Paciente pacienteInativo =
                pacienteRepository.save(paciente("Carlos", "carlos@email.com", "33344455566", false));
        planoRepository.save(plano(pacienteInativo));

        scheduler.gerarCobrancasFuturas();

        assertThat(pagamentoRepository.findByPacienteId(pacienteInativo.getId()))
                .isEmpty();
    }

    @Test
    void gerarCobrancasFuturas_ignoraPlanoInativo() {
        Paciente paciente = pacienteRepository.save(paciente("Dani", "dani@email.com", "44455566677", true));
        Plano plano = plano(paciente);
        plano.setAtivo(false);
        planoRepository.save(plano);

        scheduler.gerarCobrancasFuturas();

        assertThat(pagamentoRepository.findByPacienteId(paciente.getId())).isEmpty();
    }

    @Test
    void gerarCobrancasFuturas_naoGeraCobrancaDuplicadaParaProximoPeriodo() {
        Paciente paciente = pacienteRepository.save(paciente("Eva", "eva@email.com", "55566677788", true));
        Plano plano = planoRepository.save(plano(paciente));
        LocalDate periodoFim = hoje().plusDays(5);
        LocalDate periodoInicio = periodoFim.minusMonths(1).plusDays(1);
        pagamentoRepository.save(
                pagamento(paciente, plano, StatusPagamento.PENDENTE, hoje().plusDays(10), periodoInicio, periodoFim));
        LocalDate proximoPeriodoInicio = periodoFim.plusDays(1);
        LocalDate proximoPeriodoFim = proximoPeriodoInicio.plusMonths(1).minusDays(1);
        pagamentoRepository.save(pagamento(
                paciente,
                plano,
                StatusPagamento.PENDENTE,
                proximoPeriodoInicio.plusDays(10),
                proximoPeriodoInicio,
                proximoPeriodoFim));

        int gerados = pagamentoService.gerarCobrancasFuturas();

        assertThat(gerados).isEqualTo(0);
    }

    @Test
    void gerarCobrancasFuturas_trocaDePlano_naoCobraDeNovoOPeriodoJaCobradoNoPlanoAntigo() {
        // #266: o mês já cobrado no plano antigo (inativado na troca) vai até daqui a 20 dias; o plano novo começa
        // hoje.
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano antigo = plano(paciente);
        antigo.setAtivo(false);
        planoRepository.save(antigo);
        pagamentoRepository.save(pagamento(
                paciente,
                antigo,
                StatusPagamento.PAGO,
                hoje().minusDays(5),
                hoje().minusDays(10),
                hoje().plusDays(20)));
        Plano novo = plano(paciente);
        novo.setDataInicio(hoje());
        planoRepository.save(novo);

        scheduler.gerarCobrancasFuturas();

        assertThat(pagamentoRepository.findAll()).hasSize(1);
    }

    @Test
    void gerarCobrancasFuturas_complementoNaoServeDeBaseParaARenovacao() {
        // #263: o complemento de uma aula convertida não é período do plano, mesmo terminando depois do pacote.
        Paciente paciente = pacienteRepository.save(paciente("Ana", "ana@email.com", "11122233344", true));
        Plano plano = planoRepository.save(plano(paciente));
        pagamentoRepository.save(
                pagamento(paciente, plano, StatusPagamento.PAGO, hoje(), hoje().minusDays(25), hoje().plusDays(2)));
        Pagamento complemento = pagamento(
                paciente,
                plano,
                StatusPagamento.PENDENTE,
                hoje().plusDays(10),
                hoje().plusDays(30),
                hoje().plusDays(30));
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        complemento.setAulasPacote(1);
        pagamentoRepository.save(complemento);

        scheduler.gerarCobrancasFuturas();

        assertThat(pagamentoRepository.findAll())
                .filteredOn(p -> p.getTipo() == TipoCobranca.PACOTE)
                .extracting(Pagamento::getPeriodoInicio)
                .contains(hoje().plusDays(3));
    }

    @Test
    void gerarCobrancasFuturas_vencimentoUsaConfiguracao() {
        Paciente paciente = pacienteRepository.save(paciente("Fia", "fia@email.com", "66677788899", true));
        planoRepository.save(plano(paciente));

        scheduler.gerarCobrancasFuturas();

        Pagamento gerado =
                pagamentoRepository.findByPacienteId(paciente.getId()).get(0);
        assertThat(gerado.getDataVencimento())
                .isEqualTo(gerado.getPeriodoInicio().plusDays(10));
    }

    // ── métricas ─────────────────────────────────────────────────────────

    @Test
    void gerarCobrancasFuturas_incrementaContadorDeCobrancasGeradas() {
        Paciente paciente = pacienteRepository.save(paciente("Gil", "gil@email.com", "77788899900", true));
        planoRepository.save(plano(paciente));
        double antes = contador("pilates.cobrancas.geradas");

        scheduler.gerarCobrancasFuturas();

        assertThat(contador("pilates.cobrancas.geradas")).isEqualTo(antes + 1);
    }

    @Test
    void atualizarVencidos_incrementaContadorDeCobrancasVencidas() {
        Paciente paciente = pacienteRepository.save(paciente("Hugo", "hugo@email.com", "88899900011", true));
        Plano plano = planoRepository.save(plano(paciente));
        pagamentoRepository.save(pagamento(
                paciente, plano, StatusPagamento.PENDENTE, LocalDate.now().minusDays(1)));
        double antes = contador("pilates.cobrancas.vencidas");

        scheduler.atualizarPagamentosVencidos();

        assertThat(contador("pilates.cobrancas.vencidas")).isEqualTo(antes + 1);
    }

    private double contador(String nome) {
        return meterRegistry.get(nome).counter().count();
    }

    // ── helpers ──────────────────────────────────────────────────────────

    private Paciente paciente(String nome, String email, String cpf, boolean ativo) {
        Paciente p = new Paciente();
        p.setNome(nome);
        p.setEmail(email);
        p.setCpf(cpf);
        p.setAtivo(ativo);
        return p;
    }

    private Plano plano(Paciente paciente) {
        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("250.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        plano.setDataInicio(LocalDate.of(2025, 1, 1));
        return plano;
    }

    private Pagamento pagamento(Paciente paciente, Plano plano, StatusPagamento status, LocalDate dataVencimento) {
        LocalDate periodoInicio = LocalDate.now().withDayOfMonth(1);
        LocalDate periodoFim = periodoInicio.plusMonths(1).minusDays(1);
        return pagamento(paciente, plano, status, dataVencimento, periodoInicio, periodoFim);
    }

    private Pagamento pagamento(
            Paciente paciente,
            Plano plano,
            StatusPagamento status,
            LocalDate dataVencimento,
            LocalDate periodoInicio,
            LocalDate periodoFim) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("250.00"));
        pagamento.setStatus(status);
        pagamento.setDataVencimento(dataVencimento);
        pagamento.setPeriodoInicio(periodoInicio);
        pagamento.setPeriodoFim(periodoFim);
        return pagamento;
    }
}
