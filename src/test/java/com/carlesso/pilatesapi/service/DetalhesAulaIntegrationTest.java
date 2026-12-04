package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Modalidade e observação da aula (#276) contra o PostgreSQL com a V61: o padrão das aulas geradas, a gravação, a
 * projeção da agenda e a preservação no remarcar e na troca de profissional.
 */
@PostgresDataJpaTest
class DetalhesAulaIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalTime OITO = LocalTime.of(8, 0);
    private static final LocalDate INICIO = LocalDate.of(2026, 3, 2);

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
    TestEntityManager entityManager;

    @Autowired
    JdbcTemplate jdbc;

    AulaService aulaService;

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
        camila = entityManager.persist(profissional("Camila"));
    }

    @Test
    void aulaGerada_nascePresencialESemObservacao() {
        Long id = pacote("Ana").get(0).getId();

        AulaResponseDTO resposta = aulaService.buscarPorId(id);
        assertThat(resposta.modalidade()).isEqualTo(ModalidadeAula.PRESENCIAL);
        assertThat(resposta.observacao()).isNull();
        assertThat(jdbc.queryForObject("SELECT modalidade FROM aulas WHERE id = ?", String.class, id))
                .isEqualTo("PRESENCIAL");
    }

    @Test
    void atualizarDetalhes_gravaEApareceNaAgenda() {
        Long id = pacote("Raquel").get(0).getId();

        AulaResponseDTO resposta = aulaService.atualizarDetalhes(id, ModalidadeAula.ONLINE, "  09/12 apenas  ");
        limpar();

        assertThat(resposta.modalidade()).isEqualTo(ModalidadeAula.ONLINE);
        assertThat(resposta.observacao()).isEqualTo("09/12 apenas");
        AulaResponseDTO daAgenda = aulaService.listarPorPeriodo(INICIO, INICIO, null, null, null).stream()
                .filter(a -> a.id().equals(id))
                .findFirst()
                .orElseThrow();
        assertThat(daAgenda.modalidade()).isEqualTo(ModalidadeAula.ONLINE);
        assertThat(daAgenda.observacao()).isEqualTo("09/12 apenas");
    }

    @Test
    void atualizarDetalhes_observacaoEmBranco_apagaAAtual() {
        Long id = pacote("Ana").get(0).getId();
        aulaService.atualizarDetalhes(id, ModalidadeAula.DOMICILIAR, "adiant. quarta");
        limpar();

        AulaResponseDTO resposta = aulaService.atualizarDetalhes(id, ModalidadeAula.DOMICILIAR, "   ");

        assertThat(resposta.observacao()).isNull();
        assertThat(resposta.modalidade()).isEqualTo(ModalidadeAula.DOMICILIAR);
    }

    @Test
    void atualizarDetalhes_valeParaAulaRealizada() {
        Long id = pacote("Ana").get(0).getId();
        aulaService.realizarAula(id);
        limpar();

        AulaResponseDTO resposta = aulaService.atualizarDetalhes(id, ModalidadeAula.ONLINE, null);

        assertThat(resposta.realizada()).isTrue();
        assertThat(resposta.modalidade()).isEqualTo(ModalidadeAula.ONLINE);
    }

    @Test
    void remarcarETrocarProfissional_preservamOsDetalhes() {
        Long id = pacote("Gabi").get(0).getId();
        aulaService.atualizarDetalhes(id, ModalidadeAula.DOMICILIAR, "adiant. quarta");
        limpar();
        Profissional claudia = entityManager.persist(profissional("Claudia"));
        limpar();

        AulaResponseDTO remarcada = aulaService.remarcar(id, INICIO.plusDays(1), LocalTime.of(10, 0));
        limpar();
        AulaResponseDTO trocada = aulaService.atribuirProfissional(id, claudia.getId());
        limpar();

        assertThat(remarcada.modalidade()).isEqualTo(ModalidadeAula.DOMICILIAR);
        assertThat(remarcada.observacao()).isEqualTo("adiant. quarta");
        assertThat(trocada.profissionalId()).isEqualTo(claudia.getId());
        assertThat(trocada.modalidade()).isEqualTo(ModalidadeAula.DOMICILIAR);
        assertThat(trocada.observacao()).isEqualTo("adiant. quarta");
    }

    private List<Aula> pacote(String nome) {
        Pagamento pagamento = pagamentoPago(plano(paciente(nome)));
        limpar();
        aulaService.gerarAulas(entityManager.find(Pagamento.class, pagamento.getId()));
        limpar();
        return aulaRepository.findByPagamentoIdOrderByData(pagamento.getId());
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Paciente paciente(String nome) {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome(nome);
        paciente.setEmail("detalhes" + sequencial + "@email.com");
        paciente.setCpf(String.format("7%010d", sequencial));
        paciente.setTelefone("(45) 99999-000" + sequencial % 10);
        paciente.setProfissionalPadrao(camila);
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
        profissional.setEmail(nome.toLowerCase() + sequencial + "@detalhes.com");
        profissional.setCpf(String.format("6%010d", sequencial));
        profissional.setTipoContrato(TipoContrato.AUTONOMO);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2026, 1, 1));
        return profissional;
    }
}
