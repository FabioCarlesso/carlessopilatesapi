package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.metrics.BusinessMetrics;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoCorrecaoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PagamentoServiceTest {

    @Mock
    PagamentoRepository pagamentoRepository;

    @Mock
    PacienteRepository pacienteRepository;

    @Mock
    PlanoRepository planoRepository;

    @Mock
    AulaService aulaService;

    @Mock
    AulaRepository aulaRepository;

    @Mock
    PagamentoCorrecaoRepository pagamentoCorrecaoRepository;

    PagamentoService service;

    private Paciente paciente;
    private Plano plano;
    private AppProperties appProperties;
    private BusinessMetrics businessMetrics;

    @BeforeEach
    void setUp() {
        businessMetrics = new BusinessMetrics(new SimpleMeterRegistry());
        appProperties = new AppProperties(new AppProperties.Cobranca("0 0 6 * * *", "0 0 7 * * *", 10));
        service = new PagamentoService(
                pagamentoRepository,
                pacienteRepository,
                planoRepository,
                aulaService,
                aulaRepository,
                appProperties,
                businessMetrics,
                pagamentoCorrecaoRepository,
                java.time.Clock.systemDefaultZone());

        paciente = new Paciente();
        paciente.setNome("Ana");
        paciente.setEmail("ana@email.com");
        paciente.setCpf("111.222.333-44");

        plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("200.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY));
        plano.setDataInicio(LocalDate.now());
    }

    @Test
    void criarPagamento_comSucesso() {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.existsByPlanoAndPeriodoInicioAndTipo(plano, dto.periodoInicio(), TipoCobranca.PACOTE))
                .thenReturn(false);

        Pagamento salvo = new Pagamento();
        salvo.setPaciente(paciente);
        salvo.setPlano(plano);
        salvo.setValor(dto.valor());
        salvo.setDataVencimento(dto.dataVencimento());
        salvo.setPeriodoInicio(dto.periodoInicio());
        salvo.setPeriodoFim(dto.periodoInicio().plusMonths(1).minusDays(1));
        when(pagamentoRepository.save(any())).thenReturn(salvo);

        PagamentoResponseDTO response = service.criar(dto);

        assertThat(response.status()).isEqualTo(StatusPagamento.PENDENTE);
        assertThat(response.valor()).isEqualByComparingTo(new BigDecimal("200.00"));
    }

    @Test
    void criarPagamento_pacienteInativo_lancaExcecao() {
        paciente.setAtivo(false);
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("inativo");
    }

    @Test
    void criarPagamento_valorMenorQuePlano_lancaExcecao() {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("100.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("menor que o valor do plano");
    }

    @Test
    void criarPagamento_duplicadoParaMesmoPeriodo_lancaExcecao() {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.existsByPlanoAndPeriodoInicioAndTipo(plano, dto.periodoInicio(), TipoCobranca.PACOTE))
                .thenReturn(true);

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Já existe um pagamento");
    }

    @Test
    void criarPagamento_pacienteNaoEncontrado_lancaExcecao() {
        var dto = new PagamentoRequestDTO(
                99L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pacienteRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.criar(dto)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void pagar_cobrancaAntigaSemAulas_registraPagamentoEGeraAulas() {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("200.00"));
        pagamento.setStatus(StatusPagamento.PENDENTE);
        pagamento.setDataVencimento(LocalDate.now().plusDays(5));
        pagamento.setPeriodoInicio(LocalDate.now());
        pagamento.setPeriodoFim(LocalDate.now().plusMonths(1).minusDays(1));

        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pagamento));
        when(pagamentoRepository.save(any())).thenReturn(pagamento);

        PagamentoResponseDTO response = service.pagar(1L, LocalDate.now(), null);

        assertThat(response.status()).isEqualTo(StatusPagamento.PAGO);
        verify(aulaService).gerarAulas(pagamento);
    }

    @Test
    void pagar_comForma_gravaEDevolveAForma() {
        Pagamento pagamento = pagamentoPendente();
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pagamento));

        PagamentoResponseDTO response = service.pagar(1L, LocalDate.of(2026, 2, 10), FormaPagamento.DINHEIRO);

        assertThat(pagamento.getFormaPagamento()).isEqualTo(FormaPagamento.DINHEIRO);
        assertThat(response.formaPagamento()).isEqualTo(FormaPagamento.DINHEIRO);
        assertThat(response.dataPagamento()).isEqualTo(LocalDate.of(2026, 2, 10));
        verify(pagamentoRepository).save(pagamento);
    }

    @Test
    void pagar_semForma_confirmaComFormaNula() {
        Pagamento pagamento = pagamentoPendente();
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pagamento));

        PagamentoResponseDTO response = service.pagar(1L, null, null);

        assertThat(response.status()).isEqualTo(StatusPagamento.PAGO);
        assertThat(response.formaPagamento()).isNull();
        assertThat(response.dataPagamento()).isEqualTo(LocalDate.now());
    }

    private Pagamento pagamentoPendente() {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("200.00"));
        pagamento.setStatus(StatusPagamento.PENDENTE);
        pagamento.setDataVencimento(LocalDate.now().plusDays(5));
        pagamento.setPeriodoInicio(LocalDate.now());
        pagamento.setPeriodoFim(LocalDate.now().plusMonths(1).minusDays(1));
        return pagamento;
    }

    @Test
    void pagar_pagamentoJaConfirmado_lancaExcecao() {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("200.00"));
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataVencimento(LocalDate.now());
        pagamento.setPeriodoInicio(LocalDate.now());
        pagamento.setPeriodoFim(LocalDate.now().plusMonths(1).minusDays(1));

        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pagamento));

        assertThatThrownBy(() -> service.pagar(1L, null, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já foi confirmado");
    }

    @Test
    void gerarCobrancasFuturas_usaVencimentoDiasConfigurado() {
        appProperties = new AppProperties(new AppProperties.Cobranca("0 0 6 * * *", "0 0 7 * * *", 15));
        service = new PagamentoService(
                pagamentoRepository,
                pacienteRepository,
                planoRepository,
                aulaService,
                aulaRepository,
                appProperties,
                businessMetrics,
                pagamentoCorrecaoRepository,
                java.time.Clock.systemDefaultZone());

        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());

        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        int total = service.gerarCobrancasFuturas();

        assertThat(total).isEqualTo(1);
        Pagamento gerado = captor.getValue();
        assertThat(gerado.getDataVencimento())
                .isEqualTo(gerado.getPeriodoInicio().plusDays(15));
    }

    @Test
    void gerarCobrancasFuturas_excecaoAoSalvarPropagaGarantindoRollback() {
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());
        when(pagamentoRepository.save(any(Pagamento.class))).thenThrow(new RuntimeException("simulated DB failure"));

        assertThatThrownBy(() -> service.gerarCobrancasFuturas())
                .isInstanceOf(RuntimeException.class)
                .hasMessage("simulated DB failure");

        verify(pagamentoRepository).save(any(Pagamento.class));
    }

    @Test
    void atualizarVencidos_marcaPagamentosExpirados() {
        Pagamento p1 = new Pagamento();
        p1.setPaciente(paciente);
        p1.setPlano(plano);
        p1.setValor(new BigDecimal("200.00"));
        p1.setStatus(StatusPagamento.PENDENTE);
        p1.setDataVencimento(LocalDate.now().minusDays(1));
        p1.setPeriodoInicio(LocalDate.now().minusMonths(1));
        p1.setPeriodoFim(LocalDate.now().minusDays(1));

        when(pagamentoRepository.findByStatusAndDataVencimentoBefore(eq(StatusPagamento.PENDENTE), any()))
                .thenReturn(List.of(p1));

        int total = service.atualizarVencidos();

        assertThat(total).isEqualTo(1);
        assertThat(p1.getStatus()).isEqualTo(StatusPagamento.VENCIDO);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listar_acrescentaIdComoDesempateNaOrdenacao() {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setStatus(StatusPagamento.VENCIDO);
        when(pagamentoRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(pagamento)));

        Page<PagamentoResponseDTO> pagina = service.listar(
                List.of(StatusPagamento.VENCIDO),
                null,
                null,
                null,
                null,
                PageRequest.of(2, 5, Sort.by("dataVencimento")));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pagamentoRepository).findAll(any(Specification.class), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(2);
        assertThat(captor.getValue().getPageSize()).isEqualTo(5);
        assertThat(captor.getValue().getSort()).isEqualTo(Sort.by("dataVencimento", "id"));
        assertThat(pagina.getContent())
                .extracting(PagamentoResponseDTO::status)
                .containsExactly(StatusPagamento.VENCIDO);
    }

    @Test
    void listar_faixaDeVencimentoInvertida_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listar(
                        null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 2, 1), null, null, PageRequest.of(0, 10)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("vencimentoDe");

        verifyNoInteractions(pagamentoRepository);
    }

    @Test
    void listar_campoDeOrdenacaoNaoAceito_lancaIllegalArgument() {
        assertThatThrownBy(
                        () -> service.listar(null, null, null, null, null, PageRequest.of(0, 10, Sort.by("plano.id"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("plano.id");

        verifyNoInteractions(pagamentoRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listarParaExportacao_pedeUmaLinhaAlemDoTetoComOrdenacaoEDesempate() {
        when(pagamentoRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        service.listarParaExportacao(
                List.of(StatusPagamento.PENDENTE), null, null, null, null, Sort.by(Sort.Direction.DESC, "valor"));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pagamentoRepository).findAll(any(Specification.class), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isZero();
        assertThat(captor.getValue().getPageSize()).isEqualTo(PagamentoService.LIMITE_EXPORTACAO + 1);
        assertThat(captor.getValue().getSort())
                .isEqualTo(Sort.by(Sort.Direction.DESC, "valor").and(Sort.by(Sort.Direction.ASC, "id")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listarParaExportacao_acimaDoTeto_lancaIllegalArgument() {
        List<Pagamento> acimaDoTeto =
                java.util.Collections.nCopies(PagamentoService.LIMITE_EXPORTACAO + 1, new Pagamento());
        when(pagamentoRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(acimaDoTeto));

        assertThatThrownBy(() -> service.listarParaExportacao(null, null, null, null, null, Sort.by("dataVencimento")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limitada a " + PagamentoService.LIMITE_EXPORTACAO);
    }

    @Test
    void listarParaExportacao_faixaInvertidaOuOrdenacaoNaoAceita_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listarParaExportacao(
                        null, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1), null, null, Sort.unsorted()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.listarParaExportacao(null, null, null, null, null, Sort.by("paciente.cpf")))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(pagamentoRepository);
    }

    @Test
    void listarPorPaciente_ordenaPorVencimentoDescComDesempatePorId() {
        when(pagamentoRepository.findByPacienteId(eq(1L), any(Pageable.class))).thenReturn(Page.empty());

        service.listarPorPaciente(1L, PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "dataVencimento")));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pagamentoRepository).findByPacienteId(eq(1L), captor.capture());
        assertThat(captor.getValue().getSort()).isEqualTo(Sort.by(Sort.Direction.DESC, "dataVencimento", "id"));
    }

    @Test
    void listarPorPaciente_ordenarPeloNomeDoPaciente_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listarPorPaciente(1L, PageRequest.of(0, 10, Sort.by("paciente.nome"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Campo de ordenação inválido: paciente.nome. Aceitos: dataVencimento, status, valor");

        verifyNoInteractions(pagamentoRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listar_semPaginacao_repassaPageableSemAlterar() {
        when(pagamentoRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(Page.empty());

        service.listar(null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), 1L, null, Pageable.unpaged());

        verify(pagamentoRepository).findAll(any(Specification.class), eq(Pageable.unpaged()));
    }

    @Test
    void criarPagamento_periodoFimNaUltimaAulaDoPacote() {
        // Março de 2026 tem cinco segundas (2, 9, 16, 23, 30): o pacote 1x/semana termina na quarta, dia 23.
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        LocalDate inicio = LocalDate.of(2026, 3, 1);
        var dto = new PagamentoRequestDTO(1L, 1L, new BigDecimal("200.00"), inicio.plusDays(10), inicio);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.criar(dto);

        assertThat(captor.getValue().getPeriodoFim()).isEqualTo(LocalDate.of(2026, 3, 23));
        assertThat(response.aulasPacote()).isEqualTo(4);
        assertThat(response.aulasRealizadas()).isZero();
    }

    @Test
    void gerarCobrancasFuturas_renovacaoComecaNoDiaSeguinteEFechaNoPacote() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        Pagamento anterior = new Pagamento();
        anterior.setPlano(plano);
        anterior.setPeriodoInicio(LocalDate.now().minusDays(27));
        anterior.setPeriodoFim(LocalDate.now());
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(anterior));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.gerarCobrancasFuturas()).isEqualTo(1);

        Pagamento renovacao = captor.getValue();
        assertThat(renovacao.getPeriodoInicio()).isEqualTo(LocalDate.now().plusDays(1));
        assertThat(renovacao.getPeriodoFim())
                .isEqualTo(AulaService.fimDoPacote(plano, LocalDate.now().plusDays(1)))
                .isEqualTo(AulaService.datasDoPacote(plano, LocalDate.now().plusDays(1))
                        .get(3))
                .isAfter(renovacao.getPeriodoInicio());
    }

    @Test
    void buscarPorId_preencheContadoresDoPacote() {
        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        when(pagamentoRepository.findById(1L)).thenReturn(Optional.of(pagamento));
        var contadores = org.mockito.Mockito.mock(AulaRepository.ContadoresAulasPagamentoProjection.class);
        when(contadores.getPagamentoId()).thenReturn(null);
        when(contadores.getRealizadas()).thenReturn(3L);
        when(contadores.getSemProfissional()).thenReturn(2L);
        when(aulaRepository.contarPorPagamento(any())).thenReturn(List.of(contadores));

        PagamentoResponseDTO response = service.buscarPorId(1L);

        assertThat(response.aulasPacote()).isEqualTo(8);
        assertThat(response.aulasRealizadas()).isEqualTo(3);
        assertThat(response.aulasSemProfissional()).isEqualTo(2);
    }

    // Cobrança proporcional (#262): plano de R$ 200, 2x/semana (segunda e quarta), pacote de 8 aulas.

    @Test
    void criarPagamento_pacoteReduzidoSemValor_usaProporcionalEFechaNaQuintaAula() {
        LocalDate inicio = LocalDate.of(2026, 3, 2); // segunda
        var dto = new PagamentoRequestDTO(1L, 1L, null, inicio.plusDays(10), inicio, 5);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.criar(dto);

        // 2, 4, 9, 11 e 16 de março: a quinta aula é a segunda-feira 16.
        assertThat(captor.getValue().getPeriodoFim()).isEqualTo(LocalDate.of(2026, 3, 16));
        assertThat(captor.getValue().getAulasPacote()).isEqualTo(5);
        assertThat(response.valor()).isEqualByComparingTo("125.00");
        assertThat(response.aulasPacote()).isEqualTo(5);
        assertThat(response.valorPorAula()).isEqualByComparingTo("25.00");
    }

    @Test
    void criarPagamento_semValorESemPacote_usaPacoteEValorDoPlano() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(1L, 1L, null, inicio.plusDays(10), inicio, null);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.criar(dto);

        assertThat(response.valor()).isEqualByComparingTo("200.00");
        assertThat(response.aulasPacote()).isEqualTo(8);
    }

    @Test
    void criarPagamento_pacoteReduzidoComValorAbaixoDoPlano_aceitaOValorInformado() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(1L, 1L, new BigDecimal("110.00"), inicio.plusDays(10), inicio, 5);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.criar(dto).valor()).isEqualByComparingTo("110.00");
    }

    @Test
    void criarPagamento_pacoteMaiorQueODoPlano_lancaIllegalArgument() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(1L, 1L, null, inicio.plusDays(10), inicio, 9);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("entre 1 e o pacote do plano (8)");
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void criarPagamento_pacoteCheioInformadoComValorAbaixoDoPlano_lancaIllegalArgument() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(1L, 1L, new BigDecimal("150.00"), inicio.plusDays(10), inicio, 8);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não pode ser menor que o valor do plano");
    }

    @Test
    void valorProporcional_multiplicaAntesDeDividirParaNaoSomarArredondamento() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.TRES_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));

        // R$ 200 × 5 ÷ 12 = 83,333…; arredondar o valor por aula antes daria 5 × 16,67 = 83,35.
        assertThat(PagamentoService.valorProporcional(plano, 5)).isEqualByComparingTo("83.33");
        assertThat(PagamentoService.valorProporcional(plano, 12)).isEqualByComparingTo("200.00");
    }

    @Test
    void ajustarPacote_cobrancaPendenteMaisRecente_recalculaValorEPeriodo() {
        Pagamento pendente = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pendente));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(pendente));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(5, null));

        assertThat(response.aulasPacote()).isEqualTo(5);
        assertThat(response.valor()).isEqualByComparingTo("125.00");
        assertThat(response.periodoInicio()).isEqualTo(LocalDate.of(2026, 3, 2));
        assertThat(response.periodoFim()).isEqualTo(LocalDate.of(2026, 3, 16));
    }

    @Test
    void ajustarPacote_devolvendoAoPacoteCheio_estendeOPeriodo() {
        Pagamento pendente = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        pendente.setAulasPacote(5);
        pendente.setPeriodoFim(LocalDate.of(2026, 3, 16));
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pendente));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(pendente));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(8, null));

        assertThat(response.valor()).isEqualByComparingTo("200.00");
        assertThat(response.periodoFim()).isEqualTo(LocalDate.of(2026, 3, 25));
    }

    @Test
    void ajustarPacote_pagamentoPago_lancaConflito() {
        Pagamento pago = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        pago.setStatus(StatusPagamento.PAGO);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pago));

        assertThatThrownBy(() -> service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(5, null)))
                .isInstanceOf(ConflictException.class);
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void ajustarPacote_vencidoMaisRecente_permiteAjuste() {
        Pagamento vencido = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        vencido.setStatus(StatusPagamento.VENCIDO);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(vencido));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(vencido));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(4, new BigDecimal("90.00")))
                        .valor())
                .isEqualByComparingTo("90.00");
    }

    @Test
    void ajustarPacote_cobrancaComSucessora_lancaBusinessException() {
        Pagamento antigo = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        Pagamento seguinte = pagamentoPendenteDoPlano(2L, LocalDate.of(2026, 3, 30));
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(antigo));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(seguinte));

        assertThatThrownBy(() -> service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(5, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("mais recente");
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void ajustarPacote_pacoteMaiorQueODoPlano_lancaIllegalArgument() {
        Pagamento pendente = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pendente));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(pendente));

        assertThatThrownBy(() -> service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(9, null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ajustarPacote_pagamentoInexistente_lancaNotFound() {
        when(pagamentoRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ajustarPacote(99L, new PagamentoPacoteRequestDTO(5, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void gerarCobrancasFuturas_depoisDeMesProporcional_voltaAoPacoteCheio() {
        Pagamento proporcional = pagamentoPendenteDoPlano(1L, LocalDate.now().minusDays(14));
        proporcional.setAulasPacote(5);
        proporcional.setPeriodoFim(LocalDate.now());
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(proporcional));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        service.gerarCobrancasFuturas();

        Pagamento renovacao = captor.getValue();
        assertThat(renovacao.getPeriodoInicio()).isEqualTo(LocalDate.now().plusDays(1));
        assertThat(renovacao.getAulasPacote()).isEqualTo(8);
        assertThat(renovacao.getValor()).isEqualByComparingTo("200.00");
    }

    // Reserva de horário (#263): plano de R$ 400, 2x/semana (seg e qua); março/2026 a partir de 02/03 (segunda):
    // 02, 04, 09, 11, 16, 18, 23 e 25.

    @Test
    void criarPagamento_comReservaSemValor_sugereNormaisMaisReservadasAoPercentual() {
        plano.setValor(new BigDecimal("400.00"));
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        // 16, 18 e 23/03 reservadas.
        var dto = new PagamentoRequestDTO(
                1L, 1L, null, inicio.plusDays(10), inicio, null, LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 23));
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.criar(dto);

        assertThat(response.valor()).isEqualByComparingTo("355.00");
        assertThat(response.aulasReservadas()).isEqualTo(3);
        assertThat(response.percentualReserva()).isEqualByComparingTo("70");
        assertThat(response.reservaInicio()).isEqualTo(LocalDate.of(2026, 3, 16));
        assertThat(response.tipo()).isEqualTo(TipoCobranca.PACOTE);
        assertThat(captor.getValue().getPeriodoFim()).isEqualTo(LocalDate.of(2026, 3, 25));
    }

    @Test
    void criarPagamento_ausenciaNoPacoteInteiro_cobraSetentaPorCento() {
        plano.setValor(new BigDecimal("400.00"));
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(
                1L, 1L, null, inicio.plusDays(10), inicio, null, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.criar(dto).valor()).isEqualByComparingTo("280.00");
    }

    @Test
    void criarPagamento_comReservaEValorAbaixoDoPlano_aceita() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        var dto = new PagamentoRequestDTO(
                1L,
                1L,
                new BigDecimal("150.00"),
                inicio.plusDays(10),
                inicio,
                null,
                LocalDate.of(2026, 3, 16),
                LocalDate.of(2026, 3, 16));
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.criar(dto).valor()).isEqualByComparingTo("150.00");
    }

    @Test
    void criarPagamento_ausenciaSemNenhumaAulaDoPacote_lancaBusinessException() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        // 05 a 08/03: quinta a domingo, sem aula.
        var dto = new PagamentoRequestDTO(
                1L, 1L, null, inicio.plusDays(10), inicio, null, LocalDate.of(2026, 3, 5), LocalDate.of(2026, 3, 8));
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("não contém nenhuma aula do pacote");
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void criarPagamento_reservaComUmaPontaOuInvertida_lancaIllegalArgument() {
        LocalDate inicio = LocalDate.of(2026, 3, 2);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(planoRepository.findById(1L)).thenReturn(Optional.of(plano));

        assertThatThrownBy(() -> service.criar(new PagamentoRequestDTO(
                        1L, 1L, null, inicio.plusDays(10), inicio, null, LocalDate.of(2026, 3, 16), null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("juntos");
        assertThatThrownBy(() -> service.criar(new PagamentoRequestDTO(
                        1L,
                        1L,
                        null,
                        inicio.plusDays(10),
                        inicio,
                        null,
                        LocalDate.of(2026, 3, 20),
                        LocalDate.of(2026, 3, 16))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("anterior");
    }

    @Test
    void ajustarPacote_comReserva_defineAReservaEOValor() {
        plano.setValor(new BigDecimal("400.00"));
        Pagamento pendente = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pendente));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(pendente));
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        PagamentoResponseDTO response = service.ajustarPacote(
                1L, new PagamentoPacoteRequestDTO(8, null, LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 23)));

        assertThat(response.valor()).isEqualByComparingTo("355.00");
        assertThat(response.aulasReservadas()).isEqualTo(3);

        // Substituição completa: sem as datas, a reserva sai.
        PagamentoResponseDTO semReserva = service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(8, null));
        assertThat(semReserva.valor()).isEqualByComparingTo("400.00");
        assertThat(semReserva.reservaInicio()).isNull();
        assertThat(semReserva.percentualReserva()).isNull();
    }

    @Test
    void ajustarPacote_complemento_lancaBusinessException() {
        Pagamento complemento = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(complemento));

        assertThatThrownBy(() -> service.ajustarPacote(1L, new PagamentoPacoteRequestDTO(1, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("complementar");
    }

    @Test
    void pagar_complemento_naoGeraAulas() {
        Pagamento complemento = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(complemento));
        when(aulaRepository.contarPorPagamento(any())).thenReturn(List.of());

        assertThat(service.pagar(1L, LocalDate.of(2026, 3, 5), null).status()).isEqualTo(StatusPagamento.PAGO);
        verify(aulaService, never()).gerarAulas(any());
    }

    @Test
    void converterReserva_criaComplementoDaDiferencaEDevolveAAulaAoValorCheio() {
        Pagamento origem = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        origem.setStatus(StatusPagamento.PAGO);
        origem.setPercentualReserva(new BigDecimal("70.00"));
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(origem);
        aula.setData(LocalDate.of(2026, 3, 18));
        aula.marcarReservada();
        aula.setValorBase(new BigDecimal("35.00"));
        when(aulaService.encontrar(5L)).thenReturn(aula);
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        var resposta = servicoNaData(LocalDate.of(2026, 3, 10)).converterReserva(5L, null);

        verify(aulaService).converterReserva(aula, new BigDecimal("50.00"));
        Pagamento complemento = captor.getValue();
        assertThat(complemento.getTipo()).isEqualTo(TipoCobranca.COMPLEMENTO);
        assertThat(complemento.getValor()).isEqualByComparingTo("15.00");
        assertThat(complemento.getStatus()).isEqualTo(StatusPagamento.PENDENTE);
        assertThat(complemento.getAulaComplemento()).isSameAs(aula);
        assertThat(complemento.getPeriodoInicio()).isEqualTo(LocalDate.of(2026, 3, 18));
        assertThat(complemento.getPeriodoFim()).isEqualTo(LocalDate.of(2026, 3, 18));
        assertThat(complemento.getDataVencimento()).isEqualTo(LocalDate.of(2026, 3, 20));
        assertThat(resposta.complemento().tipo()).isEqualTo(TipoCobranca.COMPLEMENTO);
    }

    @Test
    void converterReserva_comValorInformado_usaOValor() {
        Pagamento origem = pagamentoPendenteDoPlano(1L, LocalDate.of(2026, 3, 2));
        origem.setPercentualReserva(new BigDecimal("70.00"));
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(origem);
        aula.setData(LocalDate.of(2026, 3, 18));
        aula.marcarReservada();
        aula.setValorBase(new BigDecimal("35.00"));
        when(aulaService.encontrar(5L)).thenReturn(aula);
        when(pagamentoRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var resposta = service.converterReserva(5L, new BigDecimal("10.00"));

        verify(aulaService).converterReserva(aula, new BigDecimal("45.00"));
        assertThat(resposta.complemento().valor()).isEqualByComparingTo("10.00");
    }

    @Test
    void converterReserva_aulaNaoReservada_lancaConflitoSemCobrar() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        when(aulaService.encontrar(5L)).thenReturn(aula);

        assertThatThrownBy(() -> service.converterReserva(5L, null)).isInstanceOf(ConflictException.class);
        verify(pagamentoRepository, never()).save(any());
    }

    // Primeira cobrança do scheduler (#266). 2026-12-01 é terça; o plano é seg e qua.

    @Test
    void gerarCobrancasFuturas_primeiraCobranca_inicioDoPlanoDistante_naoGera() {
        plano.setDataInicio(LocalDate.of(2026, 12, 21));
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());

        assertThat(servicoNaData(LocalDate.of(2026, 12, 1)).gerarCobrancasFuturas())
                .isZero();
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void gerarCobrancasFuturas_primeiraCobranca_comecaNoPrimeiroDiaDeAulaDoPlano() {
        plano.setDataInicio(LocalDate.of(2026, 12, 4)); // sexta: a primeira aula é a segunda, 07/12
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(servicoNaData(LocalDate.of(2026, 12, 1)).gerarCobrancasFuturas())
                .isEqualTo(1);
        assertThat(captor.getValue().getPeriodoInicio()).isEqualTo(LocalDate.of(2026, 12, 7));
    }

    @Test
    void gerarCobrancasFuturas_trocaDePlano_naoCobraDeNovoOPeriodoJaCobradoNoPlanoAntigo() {
        // Caso da paciente 41: dezembro cobrado no plano antigo até 31/12; plano novo com início 08/12.
        plano.setDataInicio(LocalDate.of(2026, 12, 8));
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());
        when(pagamentoRepository.findFimDoUltimoPeriodoEmOutrosPlanos(any(), any()))
                .thenReturn(LocalDate.of(2026, 12, 31));

        // Em 02/12 o início seria 04/01/2027: longe demais, nada é gerado.
        assertThat(servicoNaData(LocalDate.of(2026, 12, 2)).gerarCobrancasFuturas())
                .isZero();

        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));
        assertThat(servicoNaData(LocalDate.of(2026, 12, 28)).gerarCobrancasFuturas())
                .isEqualTo(1);
        // 01/01/2027 é sexta: a primeira aula do plano novo é a segunda, 04/01.
        assertThat(captor.getValue().getPeriodoInicio()).isEqualTo(LocalDate.of(2027, 1, 4));
    }

    @Test
    void gerarCobrancasFuturas_primeiraCobranca_semHistoricoEInicioPassado_comecaNaPrimeiraAulaAPartirDeHoje() {
        plano.setDataInicio(LocalDate.of(2026, 10, 1));
        when(planoRepository.findByAtivoTrue()).thenReturn(List.of(plano));
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.empty());
        when(pagamentoRepository.findFimDoUltimoPeriodoEmOutrosPlanos(any(), any()))
                .thenReturn(LocalDate.of(2026, 11, 15));
        ArgumentCaptor<Pagamento> captor = ArgumentCaptor.forClass(Pagamento.class);
        when(pagamentoRepository.save(captor.capture())).thenAnswer(inv -> inv.getArgument(0));

        servicoNaData(LocalDate.of(2026, 12, 1)).gerarCobrancasFuturas();

        // Terça 01/12: a primeira aula a partir de hoje é a quarta, 02/12.
        assertThat(captor.getValue().getPeriodoInicio()).isEqualTo(LocalDate.of(2026, 12, 2));
    }

    private PagamentoService servicoNaData(LocalDate hoje) {
        return new PagamentoService(
                pagamentoRepository,
                pacienteRepository,
                planoRepository,
                aulaService,
                aulaRepository,
                appProperties,
                businessMetrics,
                pagamentoCorrecaoRepository,
                java.time.Clock.fixed(
                        hoje.atStartOfDay(java.time.ZoneId.of("America/Sao_Paulo"))
                                .plusHours(12)
                                .toInstant(),
                        java.time.ZoneId.of("America/Sao_Paulo")));
    }

    private Pagamento pagamentoPendenteDoPlano(Long id, LocalDate inicio) {
        Pagamento pagamento = new Pagamento();
        ReflectionTestUtils.setField(pagamento, "id", id);
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(plano.getValor());
        pagamento.setAulasPacote(plano.getTamanhoDoPacote());
        pagamento.setDataVencimento(inicio.plusDays(10));
        pagamento.setPeriodoInicio(inicio);
        pagamento.setPeriodoFim(AulaService.fimDoPacote(plano, inicio));
        return pagamento;
    }
}
