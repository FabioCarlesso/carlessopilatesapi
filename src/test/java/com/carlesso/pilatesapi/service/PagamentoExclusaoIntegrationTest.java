package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.ContatoCobranca;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.ContatoCobrancaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** Exclusão de pagamento em aberto (#272) sobre o PostgreSQL real: FKs de contatos e aulas sem cascade. */
@PostgresDataJpaTest
class PagamentoExclusaoIntegrationTest extends PostgresTestcontainerSupport {

    private static final LocalDate INICIO = LocalDate.of(2026, 12, 2);

    @Autowired
    PagamentoRepository pagamentoRepository;

    @Autowired
    AulaRepository aulaRepository;

    @Autowired
    ContatoCobrancaRepository contatoRepository;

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

    PagamentoExclusaoService service;

    private int sequencial;

    @BeforeEach
    void setUp() {
        service = new PagamentoExclusaoService(
                pagamentoRepository,
                aulaRepository,
                contatoRepository,
                new AulaService(
                        aulaRepository,
                        profissionalRepository,
                        new AgendaProperties(60, 3),
                        bloqueioRepository,
                        disponibilidadeRepository,
                        sessaoRepository),
                Clock.systemDefaultZone());
    }

    @Test
    void pendente_apagaOPagamentoEOsContatosDeleSemTocarOsDeOutroPagamento() {
        Plano plano = plano();
        Pagamento pendente = pagamento(plano, INICIO, StatusPagamento.PENDENTE);
        Pagamento outro = pagamento(plano, INICIO.plusMonths(1), StatusPagamento.PENDENTE);
        contato(pendente);
        contato(pendente);
        Long contatoDoOutro = contato(outro);
        limpar();

        service.excluir(pendente.getId(), "recepcao@email.com");
        limpar();

        assertThat(pagamentoRepository.findById(pendente.getId())).isEmpty();
        assertThat(contatoRepository.findByPagamentoIdOrderByDataContatoDescRegistradoEmDescIdDesc(pendente.getId()))
                .isEmpty();
        assertThat(pagamentoRepository.findById(outro.getId())).isPresent();
        assertThat(contatoRepository.findById(contatoDoOutro)).isPresent();
    }

    @Test
    void vencido_eApagado() {
        Pagamento vencido = pagamento(plano(), INICIO, StatusPagamento.VENCIDO);
        limpar();

        service.excluir(vencido.getId(), "financeiro@email.com");
        limpar();

        assertThat(pagamentoRepository.findById(vencido.getId())).isEmpty();
    }

    @Test
    void depoisDeApagar_aceitaOutraCobrancaNoMesmoPeriodo() {
        Plano plano = plano();
        Pagamento errado = pagamento(plano, INICIO, StatusPagamento.PENDENTE);
        limpar();

        service.excluir(errado.getId(), "recepcao@email.com");
        limpar();

        Pagamento novo = pagamento(entityManager.find(Plano.class, plano.getId()), INICIO, StatusPagamento.PENDENTE);
        limpar();
        assertThat(pagamentoRepository.findById(novo.getId())).isPresent();
    }

    @Test
    void pago_recusaCom409ENaoApaga() {
        Pagamento pago = pagamento(plano(), INICIO, StatusPagamento.PAGO);
        limpar();

        assertThatThrownBy(() -> service.excluir(pago.getId(), "recepcao@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já confirmado");
        limpar();
        assertThat(pagamentoRepository.findById(pago.getId())).isPresent();
    }

    @Test
    void comAulaRealizada_recusaCom409ENaoApagaNemOsContatos() {
        Pagamento pendente = pagamento(plano(), INICIO, StatusPagamento.PENDENTE);
        aula(pendente, INICIO.plusDays(7));
        entityManager.find(Aula.class, aula(pendente, INICIO)).setRealizada(true);
        Long contato = contato(pendente);
        limpar();

        assertThatThrownBy(() -> service.excluir(pendente.getId(), "recepcao@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já foi realizada");
        limpar();
        assertThat(pagamentoRepository.findById(pendente.getId())).isPresent();
        assertThat(contatoRepository.findById(contato)).isPresent();
    }

    @Test
    void complemento_recusaCom422ENaoApaga() {
        Plano plano = plano();
        Pagamento pago = pagamento(plano, INICIO, StatusPagamento.PAGO);
        Aula aula = entityManager.find(Aula.class, aula(pago, INICIO));
        Pagamento complemento = new Pagamento();
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        complemento.setPaciente(plano.getPaciente());
        complemento.setPlano(plano);
        complemento.setValor(new BigDecimal("15.00"));
        complemento.setAulasPacote(1);
        complemento.setAulaComplemento(aula);
        complemento.setDataVencimento(INICIO.plusDays(10));
        complemento.setPeriodoInicio(INICIO);
        complemento.setPeriodoFim(INICIO);
        entityManager.persist(complemento);
        limpar();

        assertThatThrownBy(() -> service.excluir(complemento.getId(), "recepcao@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("complementar");
        limpar();
        assertThat(pagamentoRepository.findById(complemento.getId())).isPresent();
    }

    @Test
    void inexistente_recusaCom404() {
        assertThatThrownBy(() -> service.excluir(999_999L, "recepcao@email.com"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Plano plano() {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome("Paciente " + sequencial);
        paciente.setEmail("exclusao" + sequencial + "@email.com");
        paciente.setCpf(String.format("7%010d", sequencial));
        entityManager.persist(paciente);

        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("400.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY));
        plano.setHorario(LocalTime.of(14, 0));
        plano.setDataInicio(LocalDate.of(2026, 10, 1));
        return entityManager.persist(plano);
    }

    private Pagamento pagamento(Plano plano, LocalDate inicio, StatusPagamento status) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("400.00"));
        pagamento.setStatus(status);
        if (status == StatusPagamento.PAGO) {
            pagamento.setDataPagamento(inicio);
        }
        pagamento.setDataVencimento(inicio.plusDays(10));
        pagamento.setPeriodoInicio(inicio);
        pagamento.setPeriodoFim(inicio.plusDays(21));
        pagamento.setAulasPacote(4);
        return entityManager.persist(pagamento);
    }

    private Long aula(Pagamento pagamento, LocalDate data) {
        Aula aula = new Aula();
        aula.setPaciente(pagamento.getPaciente());
        aula.setPagamento(pagamento);
        aula.setData(data);
        aula.setHorario(LocalTime.of(14, 0));
        return entityManager.persist(aula).getId();
    }

    private Long contato(Pagamento pagamento) {
        ContatoCobranca contato = new ContatoCobranca();
        contato.setPagamento(pagamento);
        contato.setDataContato(INICIO);
        contato.setObservacao("Mensagem no WhatsApp");
        contato.setRegistradoPor("admin@email.com");
        contato.setRegistradoEm(LocalDateTime.of(2026, 12, 2, 10, 0));
        return entityManager.persist(contato).getId();
    }
}
