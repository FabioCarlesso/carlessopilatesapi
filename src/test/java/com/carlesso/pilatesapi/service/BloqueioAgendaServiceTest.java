package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.carlesso.pilatesapi.dto.BloqueioAgendaRequestDTO;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.UserRepository;
import com.carlesso.pilatesapi.util.PeriodoGuard;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

@ExtendWith(MockitoExtension.class)
class BloqueioAgendaServiceTest {

    private static final LocalDate FERIADO = LocalDate.of(2026, 9, 7);

    private static final Authentication ADMIN = autenticacao("admin@carlesso.com", Role.ADMIN);

    @Mock
    BloqueioAgendaRepository repository;

    @Mock
    AulaService aulaService;

    @Mock
    ProfissionalRepository profissionalRepository;

    @Mock
    UserRepository userRepository;

    @InjectMocks
    BloqueioAgendaService service;

    @Test
    void criar_diaInteiro_persisteBloqueioEMarcaComoDiaInteiro() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(request(FERIADO, FERIADO, null, null, "Feriado da Independência"), ADMIN);

        ArgumentCaptor<BloqueioAgenda> salvo = ArgumentCaptor.forClass(BloqueioAgenda.class);
        verify(repository).save(salvo.capture());
        assertThat(salvo.getValue().getDataInicio()).isEqualTo(FERIADO);
        assertThat(salvo.getValue().getDataFim()).isEqualTo(FERIADO);
        assertThat(salvo.getValue().getHoraInicio()).isNull();
        assertThat(salvo.getValue().getHoraFim()).isNull();
        assertThat(response.diaInteiro()).isTrue();
        assertThat(response.motivo()).isEqualTo("Feriado da Independência");
    }

    @Test
    void criar_comFaixaDeHorario_naoEhDiaInteiro() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(
                request(FERIADO, FERIADO, LocalTime.of(8, 0), LocalTime.of(12, 0), "Manutenção dos aparelhos"), ADMIN);

        assertThat(response.diaInteiro()).isFalse();
        assertThat(response.horaInicio()).isEqualTo(LocalTime.of(8, 0));
        assertThat(response.horaFim()).isEqualTo(LocalTime.of(12, 0));
    }

    @Test
    void criar_motivoComEspacosAoRedor_persisteMotivoAparado() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(request(FERIADO, FERIADO, null, null, "  Feriado  "), ADMIN);

        assertThat(response.motivo()).isEqualTo("Feriado");
    }

    @Test
    void criar_dataFimAnteriorADataInicio_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO.minusDays(1), null, null, "Feriado");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("dataFim não pode ser anterior a dataInicio");
        verify(repository, never()).save(any());
    }

    @Test
    void criar_dataFimIgualADataInicio_ehValido() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(request(FERIADO, FERIADO, null, null, "Feriado"), ADMIN);

        assertThat(response.dataInicio()).isEqualTo(response.dataFim());
    }

    @Test
    void criar_apenasHoraInicio_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO, LocalTime.of(8, 0), null, "Manutenção");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("horaInicio e horaFim devem ser informadas juntas");
        verify(repository, never()).save(any());
    }

    @Test
    void criar_apenasHoraFim_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO, null, LocalTime.of(12, 0), "Manutenção");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("horaInicio e horaFim devem ser informadas juntas");
    }

    @Test
    void criar_horaFimAnteriorAHoraInicio_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO, LocalTime.of(12, 0), LocalTime.of(8, 0), "Manutenção");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("horaFim deve ser posterior a horaInicio");
    }

    @Test
    void criar_horaFimIgualAHoraInicio_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO, LocalTime.of(8, 0), LocalTime.of(8, 0), "Manutenção");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("horaFim deve ser posterior a horaInicio");
    }

    @Test
    void listarPorPeriodo_delegaAConsultaDeIntersecao() {
        var bloqueio = bloqueio(FERIADO, FERIADO, "Feriado");
        when(repository.findQueIntersectamPeriodo(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), null))
                .thenReturn(List.of(bloqueio));

        var bloqueios = service.listarPorPeriodo(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), null);

        assertThat(bloqueios).singleElement().satisfies(item -> {
            assertThat(item.dataInicio()).isEqualTo(FERIADO);
            assertThat(item.motivo()).isEqualTo("Feriado");
        });
    }

    @Test
    void listarPorPeriodo_semBloqueios_retornaListaVazia() {
        when(repository.findQueIntersectamPeriodo(any(), any(), any())).thenReturn(List.of());

        assertThat(service.listarPorPeriodo(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), null))
                .isEmpty();
    }

    @Test
    void listarPorPeriodo_periodoInvertido_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listarPorPeriodo(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 9, 1), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Período inicial não pode ser maior que o período final");
        verifyNoInteractions(repository);
    }

    @Test
    void listarPorPeriodo_periodoAusente_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listarPorPeriodo(null, LocalDate.of(2026, 9, 30), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Período inicial e final são obrigatórios");
    }

    @Test
    void listarPorPeriodo_acimaDoLimiteDeDias_lancaIllegalArgument() {
        LocalDate inicio = LocalDate.of(2026, 1, 1);
        LocalDate fim = inicio.plusDays(PeriodoGuard.LIMITE_DIAS_BLOQUEIOS);

        assertThatThrownBy(() -> service.listarPorPeriodo(inicio, fim, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("limitada a " + PeriodoGuard.LIMITE_DIAS_BLOQUEIOS + " dias");
        verifyNoInteractions(repository);
    }

    /**
     * O teto da agenda (92 dias) obrigaria a tela de cadastro de feriados a paginar o ano em quatro requisições; o
     * volume que justifica aquele limite não existe aqui.
     */
    @Test
    void listarPorPeriodo_anoInteiro_ehPermitido() {
        LocalDate inicio = LocalDate.of(2026, 1, 1);
        LocalDate fim = LocalDate.of(2026, 12, 31);
        when(repository.findQueIntersectamPeriodo(inicio, fim, null))
                .thenReturn(List.of(bloqueio(FERIADO, FERIADO, "Feriado")));

        assertThat(service.listarPorPeriodo(inicio, fim, null)).hasSize(1);
    }

    @Test
    void buscarPorId_inexistente_lancaResourceNotFound() {
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(9L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bloqueio de agenda não encontrado: 9");
    }

    @Test
    void atualizar_substituiTodosOsCampos() {
        var existente = bloqueio(FERIADO, FERIADO, "Feriado");
        existente.setHoraInicio(LocalTime.of(8, 0));
        existente.setHoraFim(LocalTime.of(12, 0));
        when(repository.findById(1L)).thenReturn(Optional.of(existente));

        var response =
                service.atualizar(1L, request(FERIADO, FERIADO.plusDays(2), null, null, "Férias coletivas"), ADMIN);

        assertThat(response.dataFim()).isEqualTo(FERIADO.plusDays(2));
        assertThat(response.motivo()).isEqualTo("Férias coletivas");
        // PUT é substituição completa: a faixa de horário some quando o corpo novo não a traz.
        assertThat(response.diaInteiro()).isTrue();
        assertThat(existente.getHoraInicio()).isNull();
        assertThat(existente.getHoraFim()).isNull();
    }

    @Test
    void atualizar_inexistente_lancaResourceNotFound() {
        when(repository.findById(9L)).thenReturn(Optional.empty());
        var dto = request(FERIADO, FERIADO, null, null, "Feriado");

        assertThatThrownBy(() -> service.atualizar(9L, dto, ADMIN))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Bloqueio de agenda não encontrado: 9");
    }

    @Test
    void atualizar_periodoInvalido_naoBuscaOBloqueio() {
        var dto = request(FERIADO, FERIADO.minusDays(1), null, null, "Feriado");

        assertThatThrownBy(() -> service.atualizar(1L, dto, ADMIN)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void excluir_removeOBloqueio() {
        var existente = bloqueio(FERIADO, FERIADO, "Feriado");
        when(repository.findById(1L)).thenReturn(Optional.of(existente));

        service.excluir(1L, ADMIN);

        verify(repository).delete(existente);
    }

    @Test
    void excluir_inexistente_lancaResourceNotFound() {
        when(repository.findById(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.excluir(9L, ADMIN)).isInstanceOf(ResourceNotFoundException.class);
        verify(repository, never()).delete(any());
    }

    private BloqueioAgendaRequestDTO request(
            LocalDate dataInicio, LocalDate dataFim, LocalTime horaInicio, LocalTime horaFim, String motivo) {
        return new BloqueioAgendaRequestDTO(dataInicio, dataFim, horaInicio, horaFim, motivo, null, null, null);
    }

    private BloqueioAgenda bloqueio(LocalDate dataInicio, LocalDate dataFim, String motivo) {
        BloqueioAgenda bloqueio = new BloqueioAgenda();
        bloqueio.setDataInicio(dataInicio);
        bloqueio.setDataFim(dataFim);
        bloqueio.setMotivo(motivo);
        return bloqueio;
    }

    @Test
    void criar_semTipo_gravaOutroESincronizaAsAulas() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(request(FERIADO, FERIADO, null, null, "Feriado"), ADMIN);

        assertThat(response.tipo()).isEqualTo(TipoBloqueio.OUTRO);
        verify(aulaService).sincronizarFeriado(isNull(), any(BloqueioAgenda.class));
    }

    @Test
    void criar_feriado_gravaOTipo() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(
                new BloqueioAgendaRequestDTO(FERIADO, FERIADO, null, null, "Feriado", TipoBloqueio.FERIADO, null, null),
                ADMIN);

        assertThat(response.tipo()).isEqualTo(TipoBloqueio.FERIADO);
    }

    @Test
    void excluir_desfazAMarcacaoAntesDeApagar() {
        BloqueioAgenda bloqueio = new BloqueioAgenda();
        when(repository.findById(9L)).thenReturn(java.util.Optional.of(bloqueio));

        service.excluir(9L, ADMIN);

        var ordem = inOrder(aulaService, repository);
        ordem.verify(aulaService).sincronizarFeriado(9L, null);
        ordem.verify(repository).delete(bloqueio);
    }

    private static Authentication autenticacao(String email, Role... papeis) {
        return new UsernamePasswordAuthenticationToken(
                email,
                null,
                java.util.Arrays.stream(papeis)
                        .map(p -> new SimpleGrantedAuthority("ROLE_" + p.name()))
                        .toList());
    }

    // ---- #274: bloqueio da agenda do profissional, recorrência e permissões ----

    private static final LocalDate TERCA = LocalDate.of(2026, 12, 1);
    private static final Authentication RECEPCAO = autenticacao("recepcao@carlesso.com", Role.RECEPCAO);
    private static final Authentication CAMILA = autenticacao("camila@carlesso.com", Role.PROFISSIONAL);

    private BloqueioAgendaRequestDTO doProfissional(
            Long profissionalId, LocalDate inicio, LocalDate fim, java.util.Set<DayOfWeek> dias) {
        return new BloqueioAgendaRequestDTO(
                inicio, fim, LocalTime.of(18, 0), LocalTime.of(19, 0), null, null, profissionalId, dias);
    }

    private Profissional profissional(long id, String nome) {
        Profissional profissional = new Profissional();
        org.springframework.test.util.ReflectionTestUtils.setField(profissional, "id", id);
        profissional.setNome(nome);
        return profissional;
    }

    private void usuarioVinculado(String email, Profissional profissional) {
        User user = new User();
        user.setEmail(email);
        user.setProfissional(profissional);
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
    }

    @Test
    void criar_profissionalNaPropriaAgenda_semMotivoESemFim_gravaRecorrente() {
        Profissional camila = profissional(3L, "Camila");
        usuarioVinculado("camila@carlesso.com", camila);
        when(profissionalRepository.findById(3L)).thenReturn(Optional.of(camila));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(doProfissional(3L, TERCA, null, java.util.Set.of(DayOfWeek.TUESDAY)), CAMILA);

        assertThat(response.profissionalId()).isEqualTo(3L);
        assertThat(response.profissionalNome()).isEqualTo("Camila");
        assertThat(response.motivo()).isNull();
        assertThat(response.dataFim()).isNull();
        assertThat(response.recorrente()).isTrue();
        assertThat(response.diasSemana()).containsExactly(DayOfWeek.TUESDAY);
    }

    @Test
    void criar_profissionalNaAgendaDeOutro_lancaAccessDenied() {
        usuarioVinculado("camila@carlesso.com", profissional(3L, "Camila"));
        var dto = doProfissional(4L, TERCA, TERCA, null);

        assertThatThrownBy(() -> service.criar(dto, CAMILA)).isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void criar_profissionalSemVinculo_lancaAccessDenied() {
        when(userRepository.findByEmail("camila@carlesso.com")).thenReturn(Optional.empty());
        var dto = doProfissional(3L, TERCA, TERCA, null);

        assertThatThrownBy(() -> service.criar(dto, CAMILA)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void criar_bloqueioDoEstudio_semAdmin_lancaAccessDenied() {
        var dto = request(FERIADO, FERIADO, null, null, "Manutenção");

        assertThatThrownBy(() -> service.criar(dto, RECEPCAO)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.criar(dto, CAMILA)).isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void criar_recepcaoBloqueiaQualquerProfissional() {
        when(profissionalRepository.findById(4L)).thenReturn(Optional.of(profissional(4L, "Claudia")));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var response = service.criar(doProfissional(4L, TERCA, TERCA, null), RECEPCAO);

        assertThat(response.profissionalNome()).isEqualTo("Claudia");
        verifyNoInteractions(userRepository);
    }

    @Test
    void criar_profissionalInexistente_lancaResourceNotFound() {
        when(profissionalRepository.findById(99L)).thenReturn(Optional.empty());
        var dto = doProfissional(99L, TERCA, TERCA, null);

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Profissional não encontrado: 99");
    }

    @Test
    void criar_avulsoSemDataFim_lancaIllegalArgument() {
        var dto = doProfissional(3L, TERCA, null, null);

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dataFim é obrigatória");
    }

    @Test
    void criar_estudioSemMotivo_lancaIllegalArgument() {
        var dto = request(FERIADO, FERIADO, null, null, "  ");

        assertThatThrownBy(() -> service.criar(dto, ADMIN))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("motivo é obrigatório no bloqueio do estúdio");
    }

    @Test
    void criar_feriadoDeProfissionalOuRecorrente_lancaIllegalArgument() {
        var deProfissional =
                new BloqueioAgendaRequestDTO(FERIADO, FERIADO, null, null, "Feriado", TipoBloqueio.FERIADO, 3L, null);
        var recorrente = new BloqueioAgendaRequestDTO(
                FERIADO, null, null, null, "Feriado", TipoBloqueio.FERIADO, null, java.util.Set.of(DayOfWeek.MONDAY));

        assertThatThrownBy(() -> service.criar(deProfissional, ADMIN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.criar(recorrente, ADMIN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void atualizar_profissionalNaoMoveBloqueioDeOutroParaSi() {
        usuarioVinculado("camila@carlesso.com", profissional(3L, "Camila"));
        BloqueioAgenda daClaudia = bloqueio(TERCA, TERCA, null);
        daClaudia.setProfissional(profissional(4L, "Claudia"));
        when(repository.findById(1L)).thenReturn(Optional.of(daClaudia));
        var dto = doProfissional(3L, TERCA, TERCA, null);

        assertThatThrownBy(() -> service.atualizar(1L, dto, CAMILA)).isInstanceOf(AccessDeniedException.class);
        assertThat(daClaudia.getProfissional().getId()).isEqualTo(4L);
    }

    @Test
    void atualizar_recepcaoNaoTransformaBloqueioDoEstudioEmDeProfissional() {
        when(repository.findById(1L)).thenReturn(Optional.of(bloqueio(FERIADO, FERIADO, "Manutenção")));
        var dto = doProfissional(3L, FERIADO, FERIADO, null);

        assertThatThrownBy(() -> service.atualizar(1L, dto, RECEPCAO)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void atualizar_encerrarRecorrencia_preencheDataFim() {
        Profissional camila = profissional(3L, "Camila");
        usuarioVinculado("camila@carlesso.com", camila);
        BloqueioAgenda recorrente = bloqueio(TERCA, null, null);
        recorrente.setProfissional(camila);
        recorrente.setDiasSemana(java.util.Set.of(DayOfWeek.TUESDAY));
        when(repository.findById(1L)).thenReturn(Optional.of(recorrente));
        when(profissionalRepository.findById(3L)).thenReturn(Optional.of(camila));
        LocalDate fim = LocalDate.of(2026, 12, 31);

        var response =
                service.atualizar(1L, doProfissional(3L, TERCA, fim, java.util.Set.of(DayOfWeek.TUESDAY)), CAMILA);

        assertThat(response.dataFim()).isEqualTo(fim);
        assertThat(recorrente.ocorreEm(LocalDate.of(2026, 12, 29))).isTrue();
        assertThat(recorrente.ocorreEm(LocalDate.of(2027, 1, 5))).isFalse();
    }

    @Test
    void excluir_profissionalSoExcluiOProprio() {
        usuarioVinculado("camila@carlesso.com", profissional(3L, "Camila"));
        BloqueioAgenda daClaudia = bloqueio(TERCA, TERCA, null);
        daClaudia.setProfissional(profissional(4L, "Claudia"));
        when(repository.findById(1L)).thenReturn(Optional.of(daClaudia));

        assertThatThrownBy(() -> service.excluir(1L, CAMILA)).isInstanceOf(AccessDeniedException.class);
        verify(repository, never()).delete(any());
    }

    @Test
    void listarOcorrencias_recorrenteSemFim_trazSoOsDiasDaSemanaDentroDoPeriodo() {
        BloqueioAgenda recorrente = bloqueio(TERCA, null, null);
        recorrente.setProfissional(profissional(3L, "Camila"));
        recorrente.setDiasSemana(java.util.Set.of(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY));
        recorrente.setHoraInicio(LocalTime.of(18, 0));
        recorrente.setHoraFim(LocalTime.of(19, 0));
        LocalDate inicio = LocalDate.of(2026, 11, 30);
        LocalDate fim = LocalDate.of(2026, 12, 13);
        when(repository.findQueAfetamAgenda(inicio, fim, 3L)).thenReturn(List.of(recorrente));

        var ocorrencias = service.listarOcorrencias(inicio, fim, 3L);

        assertThat(ocorrencias)
                .extracting(o -> o.data().toString())
                .containsExactly("2026-12-01", "2026-12-03", "2026-12-08", "2026-12-10");
        assertThat(ocorrencias).allSatisfy(o -> {
            assertThat(o.recorrente()).isTrue();
            assertThat(o.profissionalNome()).isEqualTo("Camila");
            assertThat(o.diaInteiro()).isFalse();
        });
    }

    @Test
    void listarOcorrencias_recorrenteComFim_paraNaDataFim() {
        BloqueioAgenda recorrente = bloqueio(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 2), null);
        recorrente.setProfissional(profissional(3L, "Camila"));
        recorrente.setDiasSemana(java.util.Set.of(DayOfWeek.TUESDAY));
        LocalDate inicio = LocalDate.of(2026, 11, 30);
        LocalDate fim = LocalDate.of(2026, 12, 31);
        when(repository.findQueAfetamAgenda(inicio, fim, null)).thenReturn(List.of(recorrente));

        assertThat(service.listarOcorrencias(inicio, fim, null))
                .extracting(o -> o.data().toString())
                .containsExactly("2026-12-01");
    }

    @Test
    void listarOcorrencias_avulsoDeVariosDias_cortaNasPontasDoPeriodo_eOrdenaPorDataEHora() {
        BloqueioAgenda ferias = bloqueio(LocalDate.of(2026, 12, 20), LocalDate.of(2027, 1, 5), "Férias coletivas");
        BloqueioAgenda manha = bloqueio(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 21), "Manutenção");
        manha.setHoraInicio(LocalTime.of(8, 0));
        manha.setHoraFim(LocalTime.of(10, 0));
        LocalDate inicio = LocalDate.of(2026, 12, 21);
        LocalDate fim = LocalDate.of(2026, 12, 22);
        when(repository.findQueAfetamAgenda(inicio, fim, null)).thenReturn(List.of(ferias, manha));

        var ocorrencias = service.listarOcorrencias(inicio, fim, null);

        assertThat(ocorrencias)
                .extracting(o -> o.data() + " " + o.motivo())
                .containsExactly("2026-12-21 Férias coletivas", "2026-12-21 Manutenção", "2026-12-22 Férias coletivas");
    }

    @Test
    void listarOcorrencias_periodoInvertido_lancaIllegalArgument() {
        assertThatThrownBy(() -> service.listarOcorrencias(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 9, 1), null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void cobre_respeitaAFaixaFechadaNoInicioEAbertaNoFim() {
        BloqueioAgenda bloqueio = bloqueio(TERCA, null, null);
        bloqueio.setDiasSemana(java.util.Set.of(DayOfWeek.TUESDAY));
        bloqueio.setHoraInicio(LocalTime.of(18, 0));
        bloqueio.setHoraFim(LocalTime.of(19, 0));

        assertThat(bloqueio.cobre(TERCA, LocalTime.of(18, 0))).isTrue();
        assertThat(bloqueio.cobre(TERCA, LocalTime.of(19, 0))).isFalse();
        assertThat(bloqueio.cobre(TERCA.plusDays(1), LocalTime.of(18, 0))).isFalse();
        assertThat(bloqueio.cobre(TERCA.minusWeeks(1), LocalTime.of(18, 0))).isFalse();
        assertThat(bloqueio.cobre(TERCA, null)).isFalse();
    }

    @Test
    void marcaAulasComoFeriado_soNoFeriadoDoEstudioAvulsoDeDiaInteiro() {
        BloqueioAgenda feriado = bloqueio(FERIADO, FERIADO, "Feriado");
        feriado.setTipo(TipoBloqueio.FERIADO);
        assertThat(feriado.marcaAulasComoFeriado()).isTrue();

        feriado.setProfissional(profissional(3L, "Camila"));
        assertThat(feriado.marcaAulasComoFeriado()).isFalse();
    }
}
