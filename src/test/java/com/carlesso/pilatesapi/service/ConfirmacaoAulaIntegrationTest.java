package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.dto.ConfirmacaoAulaRequestDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
import com.carlesso.pilatesapi.repository.EvolucaoSessaoRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/**
 * Confirmação e ausência da aula (#275) contra o PostgreSQL com a V60: os dois desfechos e o efeito deles no repasse, na
 * vaga do horário, nas aulas sem evolução e no atendimento; a reposição pendente até a remarcação; e a posição no pacote.
 */
@PostgresDataJpaTest
class ConfirmacaoAulaIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalTime OITO = LocalTime.of(8, 0);
    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 3, 1, 9, 15);
    private static final LocalDate INICIO = LocalDate.of(2026, 3, 2);
    private static final LocalDate MARCO_FIM = LocalDate.of(2026, 3, 31);
    private static final String RECEPCAO = "recepcao@carlessopilates.com";

    @Autowired
    AulaRepository aulaRepository;

    @Autowired
    ProfissionalRepository profissionalRepository;

    @Autowired
    BloqueioAgendaRepository bloqueioRepository;

    @Autowired
    DisponibilidadeProfissionalRepository disponibilidadeRepository;

    @Autowired
    SessaoPilatesRepository sessaoRepository;

    @Autowired
    EvolucaoSessaoRepository evolucaoRepository;

    @Autowired
    PacienteRepository pacienteRepository;

    @Autowired
    TestEntityManager entityManager;

    AulaService aulaService;
    ConfirmacaoAulaService confirmacaoService;
    AtendimentoService atendimentoService;

    private int sequencial;
    private Profissional camila;

    @BeforeEach
    void setUp() {
        aulaService = new AulaService(
                aulaRepository,
                profissionalRepository,
                new AgendaProperties(60, 3),
                bloqueioRepository,
                disponibilidadeRepository,
                sessaoRepository);
        Clock relogio = Clock.fixed(AGORA.atZone(FUSO).toInstant(), FUSO);
        confirmacaoService = new ConfirmacaoAulaService(aulaService, aulaRepository, sessaoRepository, relogio);
        atendimentoService = new AtendimentoService(
                aulaService,
                sessaoRepository,
                new EvolucaoSessaoService(evolucaoRepository, sessaoRepository, pacienteRepository),
                evolucaoRepository,
                relogio);
        camila = entityManager.persist(profissional("Camila"));
    }

    @Test
    void naoVemRealizada_entraNoRepasse_eDesfazerReverte() {
        List<Aula> aulas = pacote("Vagner");
        Long id = aulas.get(0).getId();

        AulaResponseDTO resposta = confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REALIZADA, "Viagem");
        assertThat(resposta.realizada()).isTrue();
        assertThat(resposta.statusConfirmacao()).isEqualTo(StatusConfirmacao.NAO_VEM);
        assertThat(resposta.desfechoAusencia()).isEqualTo(DesfechoAusencia.REALIZADA);
        assertThat(resposta.confirmacaoObservacao()).isEqualTo("Viagem");
        assertThat(resposta.confirmacaoPor()).isEqualTo(RECEPCAO);
        assertThat(resposta.confirmacaoEm()).isEqualTo(AGORA);
        assertThat(repasse()).containsExactly(id);

        AulaResponseDTO desfeita = confirmar(id, StatusConfirmacao.PENDENTE, null, null);
        assertThat(desfeita.realizada()).isFalse();
        assertThat(desfeita.desfechoAusencia()).isNull();
        assertThat(repasse()).isEmpty();
    }

    @Test
    void naoVemReposicao_ficaForaDoRepasse_eSaiDasPendentesAoSerRemarcada() {
        Long id = pacote("Gabi").get(0).getId();

        AulaResponseDTO resposta = confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, "Filho doente");
        assertThat(resposta.realizada()).isFalse();
        assertThat(repasse()).isEmpty();
        assertThat(confirmacaoService.reposicoesPendentes(null))
                .extracting(AulaResponseDTO::id)
                .containsExactly(id);
        assertThatThrownBy(() -> aulaService.realizarAula(id))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("não vem");

        // Sexta-feira depois do fim do pacote (25/03): não é dia do plano, então a reposição pode cair lá.
        AulaResponseDTO remarcada = aulaService.remarcar(id, LocalDate.of(2026, 3, 27), null);
        assertThat(remarcada.reposicao()).isTrue();
        assertThat(remarcada.statusConfirmacao()).isEqualTo(StatusConfirmacao.PENDENTE);
        assertThat(remarcada.desfechoAusencia()).isNull();
        assertThat(confirmacaoService.reposicoesPendentes(null)).isEmpty();
    }

    @Test
    void reposicao_naoCaiEmDiaDoPlanoDepoisDoFimDoPacote() {
        Long id = pacote("Milena").get(0).getId();
        confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, null);

        // Segunda 30/03 é a primeira aula do pacote seguinte: a geração dele contaria a data em dobro.
        assertThatThrownBy(() -> aulaService.remarcar(id, LocalDate.of(2026, 3, 30), null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("próximo pacote");
        assertThat(confirmacaoService.reposicoesPendentes(null)).hasSize(1);
    }

    @Test
    void remarcarAulaConfirmada_voltaAPendente() {
        Long id = pacote("Salete").get(0).getId();
        confirmar(id, StatusConfirmacao.CONFIRMADA, null, null);

        AulaResponseDTO remarcada = aulaService.remarcar(id, LocalDate.of(2026, 3, 3), null);

        assertThat(remarcada.statusConfirmacao()).isEqualTo(StatusConfirmacao.PENDENTE);
        assertThat(remarcada.confirmacaoPor()).isNull();
        assertThat(remarcada.reposicao()).isFalse();
    }

    @Test
    void naoVem_liberaAVaga_eSaiDasAulasSemEvolucao() {
        Long ausente = pacote("Ana").get(0).getId();
        pacote("Bia");
        pacote("Caio");
        Long quarta = pacote("Davi", null).get(0).getId();

        assertThatThrownBy(() -> aulaService.atribuirProfissional(quarta, camila.getId()))
                .isInstanceOf(ConflictException.class);

        confirmar(ausente, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REALIZADA, null);
        assertThat(aulaService.atribuirProfissional(quarta, camila.getId()).profissionalId())
                .isEqualTo(camila.getId());
        assertThat(aulaRepository.findSemEvolucao(INICIO, MARCO_FIM, MARCO_FIM))
                .extracting(p -> p.getAulaId())
                .doesNotContain(ausente);
    }

    @Test
    void ausenciaRealizada_aceitaTrocaDeProfissional() {
        Long id = pacote("Ana").get(0).getId();
        Profissional claudia = entityManager.persist(profissional("Claudia"));
        confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REALIZADA, null);

        assertThat(aulaService.atribuirProfissional(id, claudia.getId()).profissionalId())
                .isEqualTo(claudia.getId());
    }

    @Test
    void atendimento_recusaAulaDeQuemNaoVem() {
        Long id = pacote("Ana").get(0).getId();
        confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, null);

        assertThatThrownBy(() -> atendimentoService.registrar(id, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("não vem");
    }

    @Test
    void naoVem_recusaAulaComAtendimento() {
        Long id = pacote("Ana").get(0).getId();
        atendimentoService.registrar(id, null);
        limpar();

        assertThatThrownBy(() -> confirmar(id, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("atendimento");
    }

    @Test
    void naoVemSemDesfecho_eDesfechoForaDoNaoVem_saoRecusados() {
        Long id = pacote("Ana").get(0).getId();

        assertThatThrownBy(() -> confirmar(id, StatusConfirmacao.NAO_VEM, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> confirmar(id, StatusConfirmacao.CONFIRMADA, DesfechoAusencia.REALIZADA, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void feriado_recusaConfirmacao_eAPendenteDeReposicaoViraFeriado() {
        List<Aula> aulas = pacote("Ana");
        Long pendente = aulas.get(1).getId();
        confirmar(pendente, StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, null);

        BloqueioAgenda feriado = new BloqueioAgenda();
        feriado.setDataInicio(aulas.get(1).getData());
        feriado.setDataFim(aulas.get(1).getData());
        feriado.setMotivo("Feriado municipal");
        feriado.setTipo(TipoBloqueio.FERIADO);
        aulaService.sincronizarFeriado(null, bloqueioRepository.save(feriado));
        limpar();

        Aula aula = entityManager.find(Aula.class, pendente);
        assertThat(aula.isFeriado()).isTrue();
        assertThat(aula.getStatusConfirmacao()).isEqualTo(StatusConfirmacao.PENDENTE);
        assertThat(confirmacaoService.reposicoesPendentes(null)).isEmpty();
        assertThatThrownBy(() -> confirmar(pendente, StatusConfirmacao.CONFIRMADA, null, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("feriado");
    }

    @Test
    void resposta_trazTelefoneEPosicaoNoPacote() {
        List<Aula> aulas = pacote("Ana");

        AulaResponseDTO segunda = aulaService.buscarPorId(aulas.get(1).getId());
        assertThat(segunda.numeroNoPacote()).isEqualTo(2L);
        assertThat(segunda.aulasPacote()).isEqualTo(8L);
        assertThat(segunda.pacienteTelefone()).startsWith("(45) 99999-000");

        AulaResponseDTO daAgenda = aulaRepository.findAgendaPorPeriodo(INICIO, MARCO_FIM, null, null, null).stream()
                .filter(a -> a.id().equals(aulas.get(7).getId()))
                .findFirst()
                .orElseThrow();
        assertThat(daAgenda.numeroNoPacote()).isEqualTo(8L);
        assertThat(daAgenda.aulasPacote()).isEqualTo(8L);
        assertThat(daAgenda.statusConfirmacao()).isEqualTo(StatusConfirmacao.PENDENTE);
    }

    private AulaResponseDTO confirmar(Long id, StatusConfirmacao status, DesfechoAusencia desfecho, String observacao) {
        AulaResponseDTO resposta =
                confirmacaoService.confirmar(id, new ConfirmacaoAulaRequestDTO(status, desfecho, observacao), RECEPCAO);
        limpar();
        return resposta;
    }

    /** Aulas da Camila no repasse de março. */
    private List<Long> repasse() {
        return aulaRepository
                .findRelatorioPagamentoByProfissionalIdAndPeriodo(camila.getId(), INICIO, MARCO_FIM)
                .stream()
                .map(AulaRepository.ProfissionalPagamentoAulaProjection::getAulaId)
                .toList();
    }

    private List<Aula> pacote(String nome) {
        return pacote(nome, camila);
    }

    /** Pacote de março (segunda e quarta, 8h, 8 aulas de 02/03 a 25/03) gerado pelo serviço. */
    private List<Aula> pacote(String nome, Profissional padrao) {
        Pagamento pagamento = pagamentoPago(plano(paciente(nome, padrao)));
        limpar();
        aulaService.gerarAulas(entityManager.find(Pagamento.class, pagamento.getId()));
        limpar();
        return aulaRepository.findByPagamentoIdOrderByData(pagamento.getId());
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Paciente paciente(String nome, Profissional padrao) {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome(nome);
        paciente.setEmail("confirmacao" + sequencial + "@email.com");
        paciente.setCpf(String.format("8%010d", sequencial));
        paciente.setTelefone("(45) 99999-000" + sequencial % 10);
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

    private Pagamento pagamentoPago(Plano plano) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("400.00"));
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataVencimento(INICIO.plusDays(10));
        pagamento.setPeriodoInicio(INICIO);
        pagamento.setPeriodoFim(AulaService.fimDoPacote(plano, INICIO));
        Pagamento salvo = entityManager.persist(pagamento);
        entityManager.flush();
        return salvo;
    }

    private Profissional profissional(String nome) {
        sequencial++;
        Profissional profissional = new Profissional();
        profissional.setNome(nome);
        profissional.setEmail(nome.toLowerCase() + sequencial + "@confirmacao.com");
        profissional.setCpf(String.format("9%010d", sequencial));
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        return profissional;
    }
}
