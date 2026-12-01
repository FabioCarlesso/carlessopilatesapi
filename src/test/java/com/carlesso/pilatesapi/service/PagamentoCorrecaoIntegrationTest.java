package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.dto.PagamentoCorrecaoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoCorrecaoResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.SessaoPilates;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusSessao;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoSessao;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PagamentoCorrecaoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;

/** Correção de pagamento pago (#267) sobre o PostgreSQL real, com as migrations até a V58. */
@PostgresDataJpaTest
class PagamentoCorrecaoIntegrationTest extends PostgresTestcontainerSupport {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final LocalDate HOJE = LocalDate.of(2026, 12, 1);

    @Autowired
    PagamentoRepository pagamentoRepository;

    @Autowired
    PagamentoCorrecaoRepository correcaoRepository;

    @Autowired
    AulaRepository aulaRepository;

    @Autowired
    SessaoPilatesRepository sessaoRepository;

    @Autowired
    TestEntityManager entityManager;

    PagamentoCorrecaoService service;

    private int sequencial;

    @BeforeEach
    void setUp() {
        Clock relogio = Clock.fixed(HOJE.atTime(12, 0).atZone(FUSO).toInstant(), FUSO);
        service = new PagamentoCorrecaoService(
                pagamentoRepository, correcaoRepository, aulaRepository, sessaoRepository, relogio);
    }

    @Test
    void casoPaciente41_corrigeValorRemoveAQuintaAulaERecalculaOValorDasAulas() {
        // Importado antes da regra do pacote fixo: 5 quartas de dezembro por R$ 1000 num plano de 4 aulas por R$ 800.
        Plano plano = planoQuarta("800.00");
        Pagamento dezembro = pagamentoPago(plano, LocalDate.of(2026, 12, 1), "1000.00", 4, LocalDate.of(2026, 12, 31));
        Long primeira = null;
        for (int dia : new int[] {2, 9, 16, 23, 30}) {
            Long id = aula(dezembro, LocalDate.of(2026, 12, dia));
            primeira = primeira == null ? id : primeira;
        }
        entityManager.find(Aula.class, primeira).setRealizada(true);
        limpar();

        PagamentoResponseDTO resposta = service.corrigir(
                dezembro.getId(),
                new PagamentoCorrecaoRequestDTO(new BigDecimal("800.00"), 4, "Importado com 5 aulas; o plano é 4"),
                "admin@email.com");
        limpar();

        assertThat(resposta.valor()).isEqualByComparingTo("800.00");
        assertThat(resposta.periodoFim()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(resposta.corrigido()).isTrue();
        assertThat(resposta.aulasPacote()).isEqualTo(4);
        assertThat(resposta.aulasRealizadas()).isEqualTo(1);
        List<Aula> aulas = aulaRepository.findTodasDoPagamento(dezembro.getId());
        assertThat(aulas)
                .extracting(Aula::getData)
                .containsExactly(
                        LocalDate.of(2026, 12, 2),
                        LocalDate.of(2026, 12, 9),
                        LocalDate.of(2026, 12, 16),
                        LocalDate.of(2026, 12, 23));
        assertThat(aulas).allSatisfy(a -> assertThat(a.getValorBase()).isEqualByComparingTo("200.00"));

        List<PagamentoCorrecaoResponseDTO> historico = service.listar(dezembro.getId());
        assertThat(historico).hasSize(1);
        PagamentoCorrecaoResponseDTO correcao = historico.get(0);
        assertThat(correcao.valorAnterior()).isEqualByComparingTo("1000.00");
        assertThat(correcao.valorNovo()).isEqualByComparingTo("800.00");
        assertThat(correcao.periodoFimAnterior()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(correcao.periodoFimNovo()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(correcao.aulasRemovidas()).isEqualTo(1);
        assertThat(correcao.motivo()).isEqualTo("Importado com 5 aulas; o plano é 4");
        assertThat(correcao.registradoPor()).isEqualTo("admin@email.com");
        assertThat(correcao.registradoEm().toLocalDate()).isEqualTo(HOJE);
    }

    @Test
    void semAulasPacote_corrigeSoOValorSemRemoverAulaNemMudarOPeriodo() {
        Plano plano = planoQuarta("800.00");
        Pagamento dezembro = pagamentoPago(plano, LocalDate.of(2026, 12, 1), "1000.00", 4, LocalDate.of(2026, 12, 31));
        for (int dia : new int[] {2, 9, 16, 23, 30}) {
            aula(dezembro, LocalDate.of(2026, 12, dia));
        }
        limpar();

        PagamentoResponseDTO resposta = service.corrigir(
                dezembro.getId(),
                new PagamentoCorrecaoRequestDTO(new BigDecimal("900.00"), null, "Desconto combinado"),
                "admin@email.com");
        limpar();

        assertThat(resposta.periodoFim()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(aulaRepository.findTodasDoPagamento(dezembro.getId()))
                .hasSize(5)
                .allSatisfy(a -> assertThat(a.getValorBase()).isEqualByComparingTo("180.00"));
    }

    @Test
    void aulaRealizadaEntreAsExcedentes_recusaSemAlterarNada() {
        Plano plano = planoQuarta("800.00");
        Pagamento novembro = pagamentoPago(plano, LocalDate.of(2026, 11, 4), "800.00", 4, LocalDate.of(2026, 11, 25));
        Long ultima = null;
        for (int dia : new int[] {4, 11, 18, 25}) {
            ultima = aula(novembro, LocalDate.of(2026, 11, dia));
        }
        entityManager.find(Aula.class, ultima).setRealizada(true);
        limpar();

        assertThatThrownBy(() -> service.corrigir(
                        novembro.getId(),
                        new PagamentoCorrecaoRequestDTO(new BigDecimal("600.00"), 3, "Faltou uma aula"),
                        "admin@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já foi realizada");
        limpar();

        assertThat(aulaRepository.findTodasDoPagamento(novembro.getId())).hasSize(4);
        assertThat(pagamentoRepository.findById(novembro.getId()).orElseThrow().getValor())
                .isEqualByComparingTo("800.00");
        assertThat(correcaoRepository.count()).isZero();
    }

    @Test
    void aulaComSessaoEntreAsExcedentes_recusa() {
        Plano plano = planoQuarta("800.00");
        Pagamento dezembro = pagamentoPago(plano, LocalDate.of(2026, 12, 2), "800.00", 4, LocalDate.of(2026, 12, 23));
        Long ultima = null;
        for (int dia : new int[] {2, 9, 16, 23}) {
            ultima = aula(dezembro, LocalDate.of(2026, 12, dia));
        }
        SessaoPilates sessao = new SessaoPilates();
        sessao.setPaciente(plano.getPaciente());
        sessao.setTipo(TipoSessao.PILATES);
        sessao.setStatus(StatusSessao.AGENDADA);
        sessao.setData(LocalDate.of(2026, 12, 23));
        sessao.setAula(entityManager.find(Aula.class, ultima));
        entityManager.persist(sessao);
        limpar();

        assertThatThrownBy(() -> service.corrigir(
                        dezembro.getId(),
                        new PagamentoCorrecaoRequestDTO(new BigDecimal("600.00"), 3, "Viagem"),
                        "admin@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("sessão vinculada");
    }

    @Test
    void reservadaPassadaSaiRecusadaEFuturaSaiComRateioPeloPercentual() {
        Plano plano = planoQuarta("800.00");
        // Pacote de 4 com reserva nas duas últimas: 2 × R$ 200 + 2 × R$ 140 = R$ 680.
        Pagamento passado = pagamentoPago(plano, LocalDate.of(2026, 11, 4), "680.00", 4, LocalDate.of(2026, 11, 25));
        passado.definirReserva(LocalDate.of(2026, 11, 18), LocalDate.of(2026, 11, 25), new BigDecimal("70.00"));
        aula(passado, LocalDate.of(2026, 11, 4));
        aula(passado, LocalDate.of(2026, 11, 11));
        aulaReservada(passado, LocalDate.of(2026, 11, 18));
        aulaReservada(passado, LocalDate.of(2026, 11, 25));
        limpar();

        assertThatThrownBy(() -> service.corrigir(
                        passado.getId(),
                        new PagamentoCorrecaoRequestDTO(new BigDecimal("540.00"), 3, "Reserva lançada a mais"),
                        "admin@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("reservada e a data já passou");

        Plano outro = planoQuarta("800.00");
        Pagamento futuro = pagamentoPago(outro, LocalDate.of(2026, 12, 2), "680.00", 4, LocalDate.of(2026, 12, 23));
        futuro.definirReserva(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 23), new BigDecimal("70.00"));
        aula(futuro, LocalDate.of(2026, 12, 2));
        aula(futuro, LocalDate.of(2026, 12, 9));
        aulaReservada(futuro, LocalDate.of(2026, 12, 16));
        aulaReservada(futuro, LocalDate.of(2026, 12, 23));
        limpar();

        service.corrigir(
                futuro.getId(),
                new PagamentoCorrecaoRequestDTO(new BigDecimal("540.00"), 3, "Volta antes da viagem"),
                "admin@email.com");
        limpar();

        // R$ 540 entre pesos 1 + 1 + 0,7: R$ 200 + R$ 200 + R$ 140.
        assertThat(aulaRepository.findTodasDoPagamento(futuro.getId()))
                .extracting(a -> a.getValorBase().setScale(2))
                .containsExactly(new BigDecimal("200.00"), new BigDecimal("200.00"), new BigDecimal("140.00"));
    }

    @Test
    void aulaConvertidaQueFica_pesaOPercentualESomaOComplemento() {
        Plano plano = planoQuarta("800.00");
        Pagamento dezembro = pagamentoPago(plano, LocalDate.of(2026, 12, 2), "680.00", 4, LocalDate.of(2026, 12, 23));
        dezembro.definirReserva(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 23), new BigDecimal("70.00"));
        aula(dezembro, LocalDate.of(2026, 12, 2));
        aula(dezembro, LocalDate.of(2026, 12, 9));
        Long convertida = aula(dezembro, LocalDate.of(2026, 12, 16));
        aulaReservada(dezembro, LocalDate.of(2026, 12, 23));
        complemento(plano, entityManager.find(Aula.class, convertida), "60.00");
        limpar();

        // Corrige o valor para R$ 714 (pesos 1 + 1 + 0,7 + 0,7 = 3,4 → R$ 210 por peso inteiro).
        service.corrigir(
                dezembro.getId(),
                new PagamentoCorrecaoRequestDTO(new BigDecimal("714.00"), null, "Valor do plano novo"),
                "admin@email.com");
        limpar();

        assertThat(aulaRepository.findTodasDoPagamento(dezembro.getId()))
                .extracting(a -> a.getValorBase().setScale(2))
                .containsExactly(
                        new BigDecimal("210.00"),
                        new BigDecimal("210.00"),
                        new BigDecimal("207.00"), // 147 da reserva + 60 do complemento
                        new BigDecimal("147.00"));
    }

    @Test
    void aulaConvertidaEntreAsExcedentes_recusa() {
        Plano plano = planoQuarta("800.00");
        Pagamento dezembro = pagamentoPago(plano, LocalDate.of(2026, 12, 2), "680.00", 4, LocalDate.of(2026, 12, 23));
        dezembro.definirReserva(LocalDate.of(2026, 12, 16), LocalDate.of(2026, 12, 23), new BigDecimal("70.00"));
        aula(dezembro, LocalDate.of(2026, 12, 2));
        aula(dezembro, LocalDate.of(2026, 12, 9));
        aula(dezembro, LocalDate.of(2026, 12, 16));
        Long convertida = aula(dezembro, LocalDate.of(2026, 12, 23));
        complemento(plano, entityManager.find(Aula.class, convertida), "60.00");
        limpar();

        assertThatThrownBy(() -> service.corrigir(
                        dezembro.getId(),
                        new PagamentoCorrecaoRequestDTO(new BigDecimal("540.00"), 3, "Reduzir"),
                        "admin@email.com"))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("cobrança complementar");
    }

    private void limpar() {
        entityManager.flush();
        entityManager.clear();
    }

    private Plano planoQuarta(String valor) {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome("Paciente " + sequencial);
        paciente.setEmail("correcao" + sequencial + "@email.com");
        paciente.setCpf(String.format("8%010d", sequencial));
        entityManager.persist(paciente);

        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal(valor));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY));
        plano.setHorario(LocalTime.of(14, 0));
        plano.setDataInicio(LocalDate.of(2026, 10, 1));
        return entityManager.persist(plano);
    }

    private Pagamento pagamentoPago(Plano plano, LocalDate inicio, String valor, int aulasPacote, LocalDate fim) {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal(valor));
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataPagamento(inicio);
        pagamento.setDataVencimento(inicio.plusDays(9));
        pagamento.setPeriodoInicio(inicio);
        pagamento.setPeriodoFim(fim);
        pagamento.setAulasPacote(aulasPacote);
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

    private void aulaReservada(Pagamento pagamento, LocalDate data) {
        Aula aula = new Aula();
        aula.setPaciente(pagamento.getPaciente());
        aula.setPagamento(pagamento);
        aula.setData(data);
        aula.setHorario(LocalTime.of(14, 0));
        aula.marcarReservada();
        entityManager.persist(aula);
    }

    private void complemento(Plano plano, Aula aula, String valor) {
        Pagamento complemento = new Pagamento();
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        complemento.setPaciente(plano.getPaciente());
        complemento.setPlano(plano);
        complemento.setValor(new BigDecimal(valor));
        complemento.setAulasPacote(1);
        complemento.setPercentualReserva(new BigDecimal("70.00"));
        complemento.setAulaComplemento(aula);
        complemento.setDataVencimento(aula.getData().plusDays(10));
        complemento.setPeriodoInicio(aula.getData());
        complemento.setPeriodoFim(aula.getData());
        entityManager.persist(complemento);
    }
}
