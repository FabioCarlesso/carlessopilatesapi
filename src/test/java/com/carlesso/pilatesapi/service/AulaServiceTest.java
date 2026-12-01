package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.DisponibilidadeProfissional;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.util.PeriodoGuard;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.annotation.Transactional;

@ExtendWith(MockitoExtension.class)
class AulaServiceTest {

    @Mock
    AulaRepository aulaRepository;

    @Mock
    ProfissionalRepository profissionalRepository;

    @Mock
    BloqueioAgendaRepository bloqueioAgendaRepository;

    @Mock
    DisponibilidadeProfissionalRepository disponibilidadeRepository;

    @Mock
    SessaoPilatesRepository sessaoRepository;

    AulaService service;

    private Paciente paciente;
    private Plano plano;
    private Pagamento pagamentoPago;

    @BeforeEach
    void setUp() {
        service = new AulaService(
                aulaRepository,
                profissionalRepository,
                new AgendaProperties(60, 3),
                bloqueioAgendaRepository,
                disponibilidadeRepository,
                sessaoRepository);

        paciente = new Paciente();
        paciente.setNome("Ana");
        paciente.setEmail("ana@email.com");
        paciente.setCpf("111.222.333-44");

        // Fevereiro 2025: MONDAY (3,10,17,24) e WEDNESDAY (5,12,19,26) → 8 aulas exatas
        plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("200.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY));
        plano.setDataInicio(LocalDate.of(2025, 2, 1));

        pagamentoPago = new Pagamento();
        pagamentoPago.setPaciente(paciente);
        pagamentoPago.setPlano(plano);
        pagamentoPago.setValor(new BigDecimal("200.00"));
        pagamentoPago.setStatus(StatusPagamento.PAGO);
        pagamentoPago.setPeriodoInicio(LocalDate.of(2025, 2, 1));
        pagamentoPago.setPeriodoFim(LocalDate.of(2025, 2, 28));
        pagamentoPago.setDataVencimento(LocalDate.of(2025, 2, 10));
    }

    @Test
    void metodosDeLeitura_saoTransacionaisReadOnly() throws Exception {
        assertReadOnly("buscarPorId", Long.class);
        assertReadOnly("buscarPorPaciente", Long.class, Pageable.class);
        assertReadOnly("buscarPorPagamento", Long.class);
        assertReadOnly("listarPorPeriodo", LocalDate.class, LocalDate.class, Long.class, Long.class, Boolean.class);
    }

    @Test
    void listarPorPeriodo_repassaFiltrosAoRepositorio() {
        AulaResponseDTO aula = new AulaResponseDTO(
                1L, 1L, "Ana", 7L, "Paula Mendes", 1L, LocalDate.of(2025, 2, 3), null, true, false, null, false);
        when(aulaRepository.findAgendaPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), 7L, 1L, true))
                .thenReturn(List.of(aula));

        var aulas = service.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), 7L, 1L, true);

        assertThat(aulas).containsExactly(aula);
    }

    @Test
    void listarPorPeriodo_periodoInvertido_lancaIllegalArgument() {
        assertThatThrownBy(() ->
                        service.listarPorPeriodo(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 2, 1), null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não pode ser maior");
        verifyNoInteractions(aulaRepository);
    }

    @Test
    void listarPorPeriodo_acimaDoLimiteDeDias_lancaIllegalArgument() {
        assertThatThrownBy(() ->
                        service.listarPorPeriodo(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 4, 3), null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("92 dias");
        verifyNoInteractions(aulaRepository);
    }

    @Test
    void listarPorPeriodo_acimaDoLimiteDeRegistros_lancaIllegalArgument() {
        AulaResponseDTO aula = new AulaResponseDTO(
                1L, 1L, "Ana", null, null, 1L, LocalDate.of(2025, 2, 3), null, false, false, null, false);
        when(aulaRepository.findAgendaPorPeriodo(any(), any(), any(), any(), any()))
                .thenReturn(Collections.nCopies(PeriodoGuard.LIMITE_REGISTROS_AGENDA + 1, aula));

        assertThatThrownBy(() ->
                        service.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5000 registros");
    }

    @Test
    void listarPorPeriodo_noLimiteExatoDeRegistros_retornaLista() {
        AulaResponseDTO aula = new AulaResponseDTO(
                1L, 1L, "Ana", null, null, 1L, LocalDate.of(2025, 2, 3), null, false, false, null, false);
        when(aulaRepository.findAgendaPorPeriodo(any(), any(), any(), any(), any()))
                .thenReturn(Collections.nCopies(PeriodoGuard.LIMITE_REGISTROS_AGENDA, aula));

        assertThat(service.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), null, null, null))
                .hasSize(PeriodoGuard.LIMITE_REGISTROS_AGENDA);
    }

    @Test
    void listarPorPeriodo_noLimiteExatoDeDias_consultaRepositorio() {
        when(aulaRepository.findAgendaPorPeriodo(any(), any(), any(), any(), any()))
                .thenReturn(List.of());

        // 2025-01-01 a 2025-04-02 = 92 dias contando as duas pontas
        assertThat(service.listarPorPeriodo(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 4, 2), null, null, null))
                .isEmpty();
    }

    @Test
    void gerarAulas_calculaCorretamenteQuantidadePorFrequencia() {
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        // Fevereiro 2025: 4 segundas + 4 quartas = 8 aulas
        assertThat(aulas).hasSize(8);
    }

    @Test
    void gerarAulas_geraDatasCorrentes() {
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        List<LocalDate> datas = aulas.stream().map(Aula::getData).toList();
        assertThat(datas)
                .containsExactlyInAnyOrder(
                        LocalDate.of(2025, 2, 3), // seg
                        LocalDate.of(2025, 2, 5), // qua
                        LocalDate.of(2025, 2, 10), // seg
                        LocalDate.of(2025, 2, 12), // qua
                        LocalDate.of(2025, 2, 17), // seg
                        LocalDate.of(2025, 2, 19), // qua
                        LocalDate.of(2025, 2, 24), // seg
                        LocalDate.of(2025, 2, 26) // qua
                        );
    }

    @Test
    void gerarAulas_cobrancaProporcional_geraSoOPacoteDaCobranca() {
        pagamentoPago.setAulasPacote(5); // #262: 5 das 8 aulas do plano
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas)
                .extracting(Aula::getData)
                .containsExactly(
                        LocalDate.of(2025, 2, 3),
                        LocalDate.of(2025, 2, 5),
                        LocalDate.of(2025, 2, 10),
                        LocalDate.of(2025, 2, 12),
                        LocalDate.of(2025, 2, 17));
    }

    @Test
    void gerarAulas_naoDuplicaAulasExistentes() {
        // Simula que segunda dia 3 já existe
        when(aulaRepository.existsByPacienteAndData(paciente, LocalDate.of(2025, 2, 3)))
                .thenReturn(true);
        when(aulaRepository.existsByPacienteAndData(any(), argThat(d -> !d.equals(LocalDate.of(2025, 2, 3)))))
                .thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas).hasSize(7); // 8 - 1 existente
    }

    @Test
    void gerarAulas_mesComCincoSegundas_geraSoOPacoteDeQuatro() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        pagamentoPago.setPeriodoInicio(LocalDate.of(2026, 3, 1)); // segundas: 2, 9, 16, 23 e 30
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas)
                .extracting(Aula::getData)
                .containsExactly(
                        LocalDate.of(2026, 3, 2),
                        LocalDate.of(2026, 3, 9),
                        LocalDate.of(2026, 3, 16),
                        LocalDate.of(2026, 3, 23));
    }

    @Test
    void gerarAulas_aulaExistenteContaParaOPacote() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        pagamentoPago.setPeriodoInicio(LocalDate.of(2026, 3, 1));
        when(aulaRepository.existsByPacienteAndData(any(), any()))
                .thenAnswer(inv -> inv.getArgument(1).equals(LocalDate.of(2026, 3, 9)));
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        // A do dia 9 já existe e consome uma vaga do pacote: a do dia 30 não é gerada.
        assertThat(aulas)
                .extracting(Aula::getData)
                .containsExactly(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 16), LocalDate.of(2026, 3, 23));
    }

    @Test
    void tamanhoDoPacote_multiplicaAulasPorMesPelosMesesDoTipo() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.TRES_VEZES);
        assertThat(plano.getTamanhoDoPacote()).isEqualTo(12);
        plano.setTipo(TipoPagamento.TRIMESTRAL);
        assertThat(plano.getTamanhoDoPacote()).isEqualTo(36);
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setTipo(TipoPagamento.ANUAL);
        assertThat(plano.getTamanhoDoPacote()).isEqualTo(96);
    }

    @Test
    void datasDoPacote_tresVezesCruzandoAViradaDoAno() {
        plano.setFrequenciaSemanal(FrequenciaSemanal.TRES_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY));

        List<LocalDate> datas = AulaService.datasDoPacote(plano, LocalDate.of(2026, 12, 20));

        assertThat(datas).hasSize(12).isSorted().doesNotHaveDuplicates();
        assertThat(datas.get(0)).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(AulaService.fimDoPacote(plano, LocalDate.of(2026, 12, 20))).isEqualTo(LocalDate.of(2027, 1, 15));
    }

    @Test
    void datasDoPacote_trimestralDuasVezes_geraVinteEQuatro() {
        plano.setTipo(TipoPagamento.TRIMESTRAL);

        assertThat(AulaService.datasDoPacote(plano, LocalDate.of(2025, 2, 1))).hasSize(24);
    }

    @Test
    void datasDoPacote_comTamanhoDaCobranca_geraSoAsPrimeirasDatas() {
        Plano plano = new Plano();
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setFrequenciaSemanal(FrequenciaSemanal.DUAS_VEZES);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY));

        // Mês proporcional (#262): 5 das 8 aulas, as primeiras a partir do início.
        assertThat(AulaService.datasDoPacote(plano, LocalDate.of(2026, 3, 2), 5))
                .containsExactly(
                        LocalDate.of(2026, 3, 2),
                        LocalDate.of(2026, 3, 4),
                        LocalDate.of(2026, 3, 9),
                        LocalDate.of(2026, 3, 11),
                        LocalDate.of(2026, 3, 16));
        assertThat(AulaService.fimDoPacote(plano, LocalDate.of(2026, 3, 2), 5)).isEqualTo(LocalDate.of(2026, 3, 16));
        assertThatThrownBy(() -> AulaService.datasDoPacote(plano, LocalDate.of(2026, 3, 2), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void datasDoPacote_planoSemDias_lancaBusinessException() {
        plano.setDiasSemana(List.of());

        assertThatThrownBy(() -> AulaService.datasDoPacote(plano, LocalDate.of(2025, 2, 1)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void gerarAulas_comPadraoComVaga_nasceComOProfissionalPadrao() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        paciente.setProfissionalPadrao(padrao);
        plano.setHorario(LocalTime.of(8, 0));
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.countConcorrentesDoProfissional(eq(7L), any(), any(), any(), eq(-1L)))
                .thenReturn(2L);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas).hasSize(8).allSatisfy(a -> assertThat(a.getProfissional())
                .isEqualTo(padrao));
    }

    @Test
    void gerarAulas_padraoLotadoNumHorario_aulaNasceSemProfissional() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        paciente.setProfissionalPadrao(padrao);
        plano.setHorario(LocalTime.of(8, 0));
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.countConcorrentesDoProfissional(eq(7L), any(), any(), any(), eq(-1L)))
                .thenAnswer(inv -> inv.getArgument(1).equals(LocalDate.of(2025, 2, 3)) ? 3L : 0L);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas)
                .filteredOn(a -> a.getProfissional() == null)
                .extracting(Aula::getData)
                .containsExactly(LocalDate.of(2025, 2, 3));
    }

    @Test
    void gerarAulas_foraDaDisponibilidadeDoPadrao_aulaNasceSemProfissional() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        paciente.setProfissionalPadrao(padrao);
        plano.setHorario(LocalTime.of(8, 0));
        DisponibilidadeProfissional segunda = new DisponibilidadeProfissional();
        segunda.setDiaSemana(DayOfWeek.MONDAY);
        segunda.setHoraInicio(LocalTime.of(7, 0));
        segunda.setHoraFim(LocalTime.of(12, 0));
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(disponibilidadeRepository.existsByProfissionalId(7L)).thenReturn(true);
        when(disponibilidadeRepository.findByProfissionalIdAndDiaSemana(7L, DayOfWeek.MONDAY))
                .thenReturn(List.of(segunda));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        // Atende só às segundas: as quartas nascem sem profissional.
        assertThat(aulas).allSatisfy(a -> assertThat(a.getProfissional() == null)
                .isEqualTo(a.getData().getDayOfWeek() == DayOfWeek.WEDNESDAY));
    }

    @Test
    void gerarAulas_padraoInativo_naoEhUsado() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        padrao.setAtivo(false);
        paciente.setProfissionalPadrao(padrao);
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.gerarAulas(pagamentoPago))
                .allSatisfy(a -> assertThat(a.getProfissional()).isNull());
    }

    @Test
    void gerarAulas_planoSemHorario_recebeOPadraoSemChecarAgenda() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        paciente.setProfissionalPadrao(padrao);
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.gerarAulas(pagamentoPago))
                .allSatisfy(a -> assertThat(a.getProfissional()).isEqualTo(padrao));
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
    }

    @Test
    void gerarAulas_pagamentoPendente_lancaExcecao() {
        pagamentoPago.setStatus(StatusPagamento.PENDENTE);

        assertThatThrownBy(() -> service.gerarAulas(pagamentoPago))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PAGO");
    }

    @Test
    void gerarAulas_pacienteInativo_lancaExcecao() {
        paciente.setAtivo(false);

        assertThatThrownBy(() -> service.gerarAulas(pagamentoPago))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("inativo");
    }

    @Test
    void realizarAula_marcaComoRealizada() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        var response = service.realizarAula(1L);

        assertThat(response.realizada()).isTrue();
    }

    @Test
    void realizarAula_comProfissional_vinculaProfissional() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));

        Profissional profissional = new Profissional();
        profissional.setId(1L);
        profissional.setNome("Paula Mendes");
        profissional.setEmail("paula@email.com");
        profissional.setCpf("12345678900");
        profissional.setTipoContrato(TipoContrato.PJ);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2024, 1, 15));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissional));

        service.realizarAula(1L, 1L);

        assertThat(aula.getProfissional()).isEqualTo(profissional);
        assertThat(aula.isRealizada()).isTrue();
    }

    @Test
    void realizarAula_profissionalInativo_lancaExcecao() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));

        Profissional profissional = new Profissional();
        profissional.setAtivo(false);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissional));

        assertThatThrownBy(() -> service.realizarAula(1L, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Profissional inativo");
    }

    @Test
    void realizarAula_jaRealizada_lancaExcecao() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));
        aula.setRealizada(true);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        assertThatThrownBy(() -> service.realizarAula(1L))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("já foi marcada");
    }

    @Test
    void realizarAula_pacienteInativo_lancaResourceNotFound() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.realizarAula(1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Aula não encontrada: 1");
    }

    @Test
    void buscarPorId_naoEncontrado_lancaExcecao() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void buscarPorId_pacienteInativo_lancaResourceNotFound() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Aula não encontrada: 1");
    }

    @Test
    void realizarAula_profissionalNaoEncontrado_lancaResourceNotFound() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.realizarAula(1L, 99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Profissional não encontrado: 99");
    }

    @Test
    void realizarAula_semProfissionalId_preservaProfissionalAtribuido() {
        Profissional atribuido = profissionalAtivo(1L, "Paula Mendes");
        Aula aula = aulaPendente();
        aula.setProfissional(atribuido);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        var response = service.realizarAula(1L);

        assertThat(aula.getProfissional()).isEqualTo(atribuido);
        assertThat(response.profissionalId()).isEqualTo(1L);
        assertThat(response.realizada()).isTrue();
        verifyNoInteractions(profissionalRepository);
    }

    @Test
    void realizarAula_comProfissionalId_sobrescreveProfissionalAtribuido() {
        Aula aula = aulaPendente();
        aula.setProfissional(profissionalAtivo(1L, "Paula Mendes"));
        Profissional substituto = profissionalAtivo(2L, "Carla Souza");

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(2L)).thenReturn(Optional.of(substituto));

        var response = service.realizarAula(1L, 2L);

        assertThat(aula.getProfissional()).isEqualTo(substituto);
        assertThat(response.profissionalId()).isEqualTo(2L);
        assertThat(response.realizada()).isTrue();
    }

    @Test
    void atribuirProfissional_vinculaProfissionalSemRealizarAula() {
        Aula aula = aulaPendente();
        Profissional profissional = profissionalAtivo(1L, "Paula Mendes");

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissional));

        var response = service.atribuirProfissional(1L, 1L);

        assertThat(aula.getProfissional()).isEqualTo(profissional);
        assertThat(response.profissionalId()).isEqualTo(1L);
        assertThat(response.profissionalNome()).isEqualTo("Paula Mendes");
        assertThat(response.realizada()).isFalse();
    }

    @Test
    void atribuirProfissional_comIdNulo_desvinculaProfissional() {
        Aula aula = aulaPendente();
        aula.setProfissional(profissionalAtivo(1L, "Paula Mendes"));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        var response = service.atribuirProfissional(1L, null);

        assertThat(aula.getProfissional()).isNull();
        assertThat(response.profissionalId()).isNull();
        assertThat(response.profissionalNome()).isNull();
        verifyNoInteractions(profissionalRepository);
    }

    @Test
    void atribuirProfissional_aulaRealizada_lancaConflictSemAlterarVinculo() {
        Profissional atribuido = profissionalAtivo(1L, "Paula Mendes");
        Aula aula = aulaPendente();
        aula.setProfissional(atribuido);
        aula.setRealizada(true);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 2L))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Aula já realizada");
        assertThat(aula.getProfissional()).isEqualTo(atribuido);
        verifyNoInteractions(profissionalRepository);
    }

    @Test
    void atribuirProfissional_profissionalNaoEncontrado_lancaResourceNotFound() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aulaPendente()));
        when(profissionalRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Profissional não encontrado: 99");
    }

    @Test
    void atribuirProfissional_profissionalInativo_lancaExcecao() {
        Profissional profissional = profissionalAtivo(2L, "Carla Souza");
        profissional.setAtivo(false);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aulaPendente()));
        when(profissionalRepository.findById(2L)).thenReturn(Optional.of(profissional));

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Profissional inativo");
    }

    @Test
    void atribuirProfissional_pacienteInativo_lancaResourceNotFound() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 1L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Aula não encontrada: 1");
    }

    @Test
    void remarcar_alteraDataPreservandoPacienteEPagamento() {
        Aula aula = aulaPendente();
        LocalDate novaData = LocalDate.of(2025, 2, 20);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.existsByPacienteAndData(paciente, novaData)).thenReturn(false);
        when(aulaRepository.saveAndFlush(aula)).thenReturn(aula);

        var response = service.remarcar(1L, novaData, null);

        assertThat(aula.getData()).isEqualTo(novaData);
        assertThat(response.data()).isEqualTo(novaData);
        assertThat(aula.getPagamento()).isEqualTo(pagamentoPago);
        assertThat(aula.getPaciente()).isEqualTo(paciente);
        assertThat(response.realizada()).isFalse();
    }

    @Test
    void remarcar_paraForaDoPeriodoDoPagamento_eAceitoMantendoOPagamento() {
        Aula aula = aulaPendente();
        // pagamentoPago cobre 01/02 a 28/02: a decisão de negócio da #170 é não confrontar a nova data com o período.
        LocalDate foraDoPeriodo = LocalDate.of(2025, 3, 15);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.existsByPacienteAndData(paciente, foraDoPeriodo)).thenReturn(false);
        when(aulaRepository.saveAndFlush(aula)).thenReturn(aula);

        var response = service.remarcar(1L, foraDoPeriodo, null);

        assertThat(response.data()).isEqualTo(foraDoPeriodo);
        assertThat(aula.getPagamento()).isEqualTo(pagamentoPago);
    }

    @Test
    void remarcar_paraDataPassada_eAceito() {
        Aula aula = aulaPendente();
        LocalDate passado = LocalDate.of(2020, 1, 6);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.existsByPacienteAndData(paciente, passado)).thenReturn(false);
        when(aulaRepository.saveAndFlush(aula)).thenReturn(aula);

        assertThat(service.remarcar(1L, passado, null).data()).isEqualTo(passado);
    }

    @Test
    void remarcar_paraAMesmaData_naoChecaColisaoNemPersiste() {
        Aula aula = aulaPendente();

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        var response = service.remarcar(1L, LocalDate.of(2025, 2, 3), null);

        assertThat(response.data()).isEqualTo(LocalDate.of(2025, 2, 3));
        verify(aulaRepository, never()).existsByPacienteAndData(any(), any());
        verify(aulaRepository, never()).saveAndFlush(any());
    }

    @Test
    void remarcar_aulaRealizada_lancaConflictSemAlterarData() {
        Aula aula = aulaPendente();
        aula.setRealizada(true);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        assertThatThrownBy(() -> service.remarcar(1L, LocalDate.of(2025, 2, 20), null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Aula já realizada");
        assertThat(aula.getData()).isEqualTo(LocalDate.of(2025, 2, 3));
        verify(aulaRepository, never()).saveAndFlush(any());
    }

    @Test
    void remarcar_pacienteJaTemAulaNaData_lancaConflictSemAlterarData() {
        Aula aula = aulaPendente();
        LocalDate ocupada = LocalDate.of(2025, 2, 5);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.existsByPacienteAndData(paciente, ocupada)).thenReturn(true);

        assertThatThrownBy(() -> service.remarcar(1L, ocupada, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Paciente já possui aula na data 2025-02-05");
        assertThat(aula.getData()).isEqualTo(LocalDate.of(2025, 2, 3));
        verify(aulaRepository, never()).saveAndFlush(any());
    }

    @Test
    void remarcar_violacaoDeConstraintNoFlush_viraConflictEmVezDeErroDeBanco() {
        Aula aula = aulaPendente();
        LocalDate novaData = LocalDate.of(2025, 2, 5);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        // Concorrência: outra transação gravou a mesma (paciente, data) entre o exists e o flush.
        when(aulaRepository.existsByPacienteAndData(paciente, novaData)).thenReturn(false);
        when(aulaRepository.saveAndFlush(aula)).thenThrow(new DataIntegrityViolationException("violação unique"));

        assertThatThrownBy(() -> service.remarcar(1L, novaData, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Paciente já possui aula na data 2025-02-05");
    }

    @Test
    void remarcar_pacienteInativo_lancaResourceNotFound() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.remarcar(1L, LocalDate.of(2025, 2, 20), null))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Aula não encontrada: 1");
    }

    @Test
    void gerarAulas_copiaOHorarioDoPlanoParaCadaAula() {
        plano.setHorario(LocalTime.of(8, 0));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas).hasSize(8).allSatisfy(aula -> assertThat(aula.getHorario())
                .isEqualTo(LocalTime.of(8, 0)));
        // Aula gerada nasce sem profissional: não há agenda de ninguém para conferir.
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
    }

    @Test
    void gerarAulas_planoSemHorario_geraAulasSemHorario() {
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.gerarAulas(pagamentoPago))
                .allSatisfy(aula -> assertThat(aula.getHorario()).isNull());
    }

    @Test
    void atribuirProfissional_comVaga_contaAsAulasDentroDaDuracaoEVincula() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        Profissional profissional = profissionalAtivo(1L, "Paula Mendes");

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissional));
        when(aulaRepository.countConcorrentesDoProfissional(
                        1L, LocalDate.of(2025, 2, 3), LocalTime.of(7, 0), LocalTime.of(9, 0), -1L))
                .thenReturn(2L);

        service.atribuirProfissional(1L, 1L);

        assertThat(aula.getProfissional()).isEqualTo(profissional);
        verify(profissionalRepository).findByIdForUpdate(1L);
    }

    @Test
    void atribuirProfissional_semVagaNoHorario_lancaConflictSemAlterarVinculo() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));
        when(aulaRepository.countConcorrentesDoProfissional(anyLong(), any(), any(), any(), any()))
                .thenReturn(3L);

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 1L))
                .isInstanceOf(ConflictException.class)
                .hasMessage(
                        "Profissional Paula Mendes já atende 3 aula(s) em 2025-02-03 às 08:00; a capacidade por horário é 3");
        assertThat(aula.getProfissional()).isNull();
    }

    @Test
    void atribuirProfissional_mesmoProfissionalJaAtribuido_naoConfereCapacidade() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        Profissional atribuido = profissionalAtivo(1L, "Paula Mendes");
        aula.setProfissional(atribuido);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));

        var response = service.atribuirProfissional(1L, 1L);

        assertThat(response.profissionalId()).isEqualTo(1L);
        assertThat(aula.getProfissional()).isSameAs(atribuido);
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
        verify(profissionalRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void atribuirProfissional_aulaDeFeriado_atribuiSemConferirCapacidade() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        aula.marcarFeriado(new BloqueioAgenda());

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));

        var response = service.atribuirProfissional(1L, 1L);

        // Sem atendimento, o profissional da aula de feriado só define quem recebe o repasse (#244).
        assertThat(response.profissionalId()).isEqualTo(1L);
        assertThat(aula.isRealizada()).isTrue();
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
    }

    @Test
    void atribuirProfissional_aulaSemHorario_naoConfereCapacidade() {
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aulaPendente()));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));

        service.atribuirProfissional(1L, 1L);

        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
        verify(profissionalRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void atribuirProfissional_pertoDaMeiaNoite_abreAJanelaDoLadoQueDariaAVolta() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(0, 30));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));

        service.atribuirProfissional(1L, 1L);

        // 00:30 - 60min daria 23:30 do dia anterior; o limite inferior vai nulo em vez de excluir a madrugada.
        verify(aulaRepository).countConcorrentesDoProfissional(eq(1L), any(), isNull(), eq(LocalTime.of(1, 30)), any());
    }

    @Test
    void realizarAula_comProfissional_naoConfereCapacidade() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(1L)).thenReturn(Optional.of(profissionalAtivo(1L, "Paula Mendes")));

        service.realizarAula(1L, 1L);

        assertThat(aula.isRealizada()).isTrue();
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
    }

    @Test
    void remarcar_soOHorarioNoMesmoDia_gravaSemConferirColisaoDoPaciente() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.saveAndFlush(aula)).thenReturn(aula);

        var response = service.remarcar(1L, LocalDate.of(2025, 2, 3), LocalTime.of(18, 0));

        assertThat(response.data()).isEqualTo(LocalDate.of(2025, 2, 3));
        assertThat(response.horario()).isEqualTo(LocalTime.of(18, 0));
        verify(aulaRepository, never()).existsByPacienteAndData(any(), any());
    }

    @Test
    void remarcar_semHorario_preservaOHorarioAtual() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        LocalDate novaData = LocalDate.of(2025, 2, 20);

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.existsByPacienteAndData(paciente, novaData)).thenReturn(false);
        when(aulaRepository.saveAndFlush(aula)).thenReturn(aula);

        var response = service.remarcar(1L, novaData, null);

        assertThat(response.data()).isEqualTo(novaData);
        assertThat(response.horario()).isEqualTo(LocalTime.of(8, 0));
    }

    @Test
    void remarcar_paraAMesmaDataEOMesmoHorario_eNoOp() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        service.remarcar(1L, LocalDate.of(2025, 2, 3), LocalTime.of(8, 0));

        verify(aulaRepository, never()).saveAndFlush(any());
        verify(aulaRepository, never()).countConcorrentesDoProfissional(any(), any(), any(), any(), any());
    }

    @Test
    void remarcar_comProfissionalSemVagaNoNovoHorario_lancaConflictSemAlterar() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        aula.setProfissional(profissionalAtivo(1L, "Paula Mendes"));

        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(aulaRepository.countConcorrentesDoProfissional(
                        1L, LocalDate.of(2025, 2, 3), LocalTime.of(17, 0), LocalTime.of(19, 0), -1L))
                .thenReturn(3L);

        assertThatThrownBy(() -> service.remarcar(1L, LocalDate.of(2025, 2, 3), LocalTime.of(18, 0)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("capacidade por horário é 3");
        assertThat(aula.getHorario()).isEqualTo(LocalTime.of(8, 0));
        verify(aulaRepository, never()).saveAndFlush(any());
    }

    // Reserva de horário (#263): plano de R$ 400, 2x/semana; fevereiro/2025 com 8 aulas (seg e qua).

    @Test
    void gerarAulas_comReserva_marcaAsDatasDaAusenciaERateiaOValorPorPeso() {
        plano.setValor(new BigDecimal("400.00"));
        pagamentoPago.setValor(new BigDecimal("355.00"));
        // 17, 19 e 24/02: 3 reservadas; 3, 5, 10, 12 e 26/02: 5 normais.
        pagamentoPago.definirReserva(LocalDate.of(2025, 2, 17), LocalDate.of(2025, 2, 24), new BigDecimal("70.00"));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas).hasSize(8);
        assertThat(aulas.stream().filter(Aula::isReservada).map(Aula::getData))
                .containsExactly(LocalDate.of(2025, 2, 17), LocalDate.of(2025, 2, 19), LocalDate.of(2025, 2, 24));
        assertThat(aulas.stream().filter(Aula::isReservada)).allSatisfy(a -> {
            assertThat(a.isRealizada()).isTrue();
            assertThat(a.isFeriado()).isFalse();
            assertThat(a.getValorBase()).isEqualByComparingTo("35.00");
        });
        assertThat(aulas.stream().filter(a -> !a.isReservada())).allSatisfy(a -> {
            assertThat(a.isRealizada()).isFalse();
            assertThat(a.getValorBase()).isEqualByComparingTo("50.00");
        });
        assertThat(aulas.stream().map(Aula::getValorBase).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("355.00");
    }

    @Test
    void gerarAulas_dataReservadaNumFeriado_continuaReservada() {
        BloqueioAgenda feriado = new BloqueioAgenda();
        feriado.setDataInicio(LocalDate.of(2025, 2, 17));
        feriado.setDataFim(LocalDate.of(2025, 2, 17));
        pagamentoPago.definirReserva(LocalDate.of(2025, 2, 17), LocalDate.of(2025, 2, 17), new BigDecimal("70.00"));
        when(bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(any(), any()))
                .thenReturn(List.of(feriado));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        Aula dia17 = service.gerarAulas(pagamentoPago).stream()
                .filter(a -> a.getData().equals(LocalDate.of(2025, 2, 17)))
                .findFirst()
                .orElseThrow();

        assertThat(dia17.isReservada()).isTrue();
        assertThat(dia17.isFeriado()).isFalse();
    }

    @Test
    void gerarAulas_semReserva_rateiaIgualComOsCentavosNaUltima() {
        pagamentoPago.setValor(new BigDecimal("100.00"));
        pagamentoPago.setAulasPacote(3);
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        assertThat(aulas)
                .extracting(Aula::getValorBase)
                .containsExactly(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34"));
    }

    @Test
    void gerarAulas_reservadaComPadrao_disputaAVagaNoHorario() {
        Profissional padrao = profissionalAtivo(7L, "Camila");
        paciente.setProfissionalPadrao(padrao);
        plano.setHorario(LocalTime.of(8, 0));
        pagamentoPago.definirReserva(LocalDate.of(2025, 2, 3), LocalDate.of(2025, 2, 28), new BigDecimal("70.00"));
        when(profissionalRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(padrao));
        when(aulaRepository.existsByPacienteAndData(any(), any())).thenReturn(false);
        when(aulaRepository.countConcorrentesDoProfissional(eq(7L), any(), any(), any(), eq(-1L)))
                .thenReturn(3L);
        when(aulaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        List<Aula> aulas = service.gerarAulas(pagamentoPago);

        // Diferente da de feriado, a reservada guarda o horário: com o padrão lotado, nasce sem profissional.
        assertThat(aulas).allSatisfy(a -> {
            assertThat(a.isReservada()).isTrue();
            assertThat(a.getProfissional()).isNull();
        });
    }

    @Test
    void converterReserva_voltaAPendenteComONovoValorBase() {
        Aula aula = aulaPendente();
        aula.marcarReservada();
        aula.setValorBase(new BigDecimal("35.00"));

        service.converterReserva(aula, new BigDecimal("50.00"));

        assertThat(aula.isReservada()).isFalse();
        assertThat(aula.isRealizada()).isFalse();
        assertThat(aula.getValorBase()).isEqualByComparingTo("50.00");
    }

    @Test
    void converterReserva_horarioLotado_lancaConflictSemConverter() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        aula.setProfissional(profissionalAtivo(7L, "Camila"));
        aula.marcarReservada();
        when(aulaRepository.countConcorrentesDoProfissional(eq(7L), any(), any(), any(), any()))
                .thenReturn(3L);

        assertThatThrownBy(() -> service.converterReserva(aula, new BigDecimal("50.00")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("capacidade por horário é 3");
        assertThat(aula.isReservada()).isTrue();
    }

    @Test
    void converterReserva_aulaNaoReservada_lancaConflict() {
        assertThatThrownBy(() -> service.converterReserva(aulaPendente(), BigDecimal.TEN))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("reservada");
    }

    @Test
    void realizarERemarcar_aulaReservada_lancamConflictPedindoAConversao() {
        Aula aula = aulaPendente();
        aula.marcarReservada();
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));

        assertThatThrownBy(() -> service.realizarAula(1L, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("converter-reserva");
        assertThatThrownBy(() -> service.remarcar(1L, LocalDate.of(2025, 2, 4), null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("converter-reserva");
    }

    @Test
    void atribuirProfissional_aulaReservada_aceitaATrocaConferindoAVaga() {
        Aula aula = aulaPendente();
        aula.setHorario(LocalTime.of(8, 0));
        aula.marcarReservada();
        Profissional novo = profissionalAtivo(2L, "Bia");
        when(aulaRepository.findByIdAndPacienteAtivoTrue(1L)).thenReturn(Optional.of(aula));
        when(profissionalRepository.findById(2L)).thenReturn(Optional.of(novo));
        when(aulaRepository.countConcorrentesDoProfissional(eq(2L), any(), any(), any(), any()))
                .thenReturn(3L);

        assertThatThrownBy(() -> service.atribuirProfissional(1L, 2L))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("capacidade");

        when(aulaRepository.countConcorrentesDoProfissional(eq(2L), any(), any(), any(), any()))
                .thenReturn(2L);
        service.atribuirProfissional(1L, 2L);
        assertThat(aula.getProfissional()).isEqualTo(novo);
    }

    @Test
    void contarDatasReservadas_contaAsDatasDoPacoteNoPeriodo() {
        assertThat(AulaService.contarDatasReservadas(pagamentoPago)).isZero();
        pagamentoPago.definirReserva(LocalDate.of(2025, 2, 17), LocalDate.of(2025, 3, 31), new BigDecimal("70.00"));
        // 17, 19, 24 e 26/02: o pacote termina em 26/02.
        assertThat(AulaService.contarDatasReservadas(pagamentoPago)).isEqualTo(4);
    }

    private Aula aulaPendente() {
        Aula aula = new Aula();
        aula.setPaciente(paciente);
        aula.setPagamento(pagamentoPago);
        aula.setData(LocalDate.of(2025, 2, 3));
        return aula;
    }

    private Profissional profissionalAtivo(Long id, String nome) {
        Profissional profissional = new Profissional();
        profissional.setId(id);
        profissional.setNome(nome);
        profissional.setTipoContrato(TipoContrato.PJ);
        profissional.setPercentualPagamentoAula(new BigDecimal("45.00"));
        profissional.setDataInicio(LocalDate.of(2024, 1, 15));
        return profissional;
    }

    private void assertReadOnly(String methodName, Class<?>... parameterTypes) throws Exception {
        Method method = AulaService.class.getMethod(methodName, parameterTypes);
        Transactional transactional = method.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.readOnly()).isTrue();
    }
}
