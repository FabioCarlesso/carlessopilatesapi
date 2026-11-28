package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.carlesso.pilatesapi.dto.AvaliacaoPosturalRequestDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalUpdateDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalVinculoDTO;
import com.carlesso.pilatesapi.dto.LandmarkDTO;
import com.carlesso.pilatesapi.entity.AvaliacaoFisioterapeutica;
import com.carlesso.pilatesapi.entity.AvaliacaoPostural;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Reavaliacao;
import com.carlesso.pilatesapi.entity.enums.CodigoLandmark;
import com.carlesso.pilatesapi.entity.enums.StatusAvaliacaoPostural;
import com.carlesso.pilatesapi.entity.enums.VistaPostural;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AvaliacaoFisioterapeuticaRepository;
import com.carlesso.pilatesapi.repository.AvaliacaoPosturalRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.ReavaliacaoRepository;
import com.carlesso.pilatesapi.storage.FotoArmazenada;
import com.carlesso.pilatesapi.storage.FotoStorage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class AvaliacaoPosturalServiceTest {

    @Mock
    private AvaliacaoPosturalRepository avaliacaoPosturalRepository;

    @Mock
    private AvaliacaoFisioterapeuticaRepository avaliacaoFisioterapeuticaRepository;

    @Mock
    private ReavaliacaoRepository reavaliacaoRepository;

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private FotoStorage fotoStorage;

    private AvaliacaoPosturalService service;

    @BeforeEach
    void setUp() {
        service = new AvaliacaoPosturalService(
                avaliacaoPosturalRepository,
                avaliacaoFisioterapeuticaRepository,
                reavaliacaoRepository,
                pacienteRepository,
                new ObjectMapper(),
                fotoStorage);
        // apontamos o "self" para a própria instância para que enviarFoto() delegue ao substituirFoto().
        service.setSelf(service);
    }

    private Paciente paciente(Long id) {
        Paciente paciente = new Paciente();
        paciente.setNome("Maria Souza");
        setId(Paciente.class, paciente, id);
        return paciente;
    }

    private AvaliacaoFisioterapeutica avaliacaoFisioterapeutica() {
        return avaliacaoFisioterapeutica(paciente(1L));
    }

    private AvaliacaoFisioterapeutica avaliacaoFisioterapeutica(Paciente paciente) {
        AvaliacaoFisioterapeutica a = new AvaliacaoFisioterapeutica();
        a.setPaciente(paciente);
        a.setDataAvaliacao(LocalDate.of(2026, 4, 20));
        setId(AvaliacaoFisioterapeutica.class, a, 1L);
        return a;
    }

    private Reavaliacao reavaliacao(Paciente paciente, Long id) {
        Reavaliacao r = new Reavaliacao();
        r.setPaciente(paciente);
        r.setDataReavaliacao(LocalDate.of(2026, 10, 1));
        setId(Reavaliacao.class, r, id);
        return r;
    }

    private AvaliacaoPostural analise(VistaPostural vista, StatusAvaliacaoPostural status) {
        AvaliacaoPostural analise = new AvaliacaoPostural();
        AvaliacaoFisioterapeutica avaliacao = avaliacaoFisioterapeutica();
        analise.setPaciente(avaliacao.getPaciente());
        analise.setAvaliacaoFisioterapeutica(avaliacao);
        analise.setVista(vista);
        analise.setStatus(status);
        analise.setDataCriacao(LocalDateTime.of(2026, 4, 20, 10, 0));
        setId(AvaliacaoPostural.class, analise, 10L);
        return analise;
    }

    private LandmarkDTO landmark(CodigoLandmark codigo, String x, String y) {
        return new LandmarkDTO(codigo, new BigDecimal(x), new BigDecimal(y));
    }

    private AvaliacaoPosturalUpdateDTO updateComLandmarks(List<LandmarkDTO> landmarks) {
        return new AvaliacaoPosturalUpdateDTO(null, null, null, null, landmarks);
    }

    private void devolverAnaliseSalva() {
        when(avaliacaoPosturalRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    // atualizar/concluir/cancelar usam saveAndFlush: o listener de auditoria precisa rodar antes de montar a resposta.
    private void devolverAnaliseAtualizada() {
        when(avaliacaoPosturalRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private void setId(Class<?> tipo, Object alvo, Long id) {
        try {
            var field = tipo.getDeclaredField("id");
            field.setAccessible(true);
            field.set(alvo, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void criar_comAvaliacaoValida_deveNascerEmRascunho() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L))
                .thenReturn(Optional.of(avaliacaoFisioterapeutica()));
        when(avaliacaoPosturalRepository.existsByAvaliacaoFisioterapeuticaIdAndVistaAndAtivoTrue(
                        1L, VistaPostural.FRENTE))
                .thenReturn(false);
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(1L, 1L, null, VistaPostural.FRENTE));

        assertThat(response.status()).isEqualTo(StatusAvaliacaoPostural.RASCUNHO);
        assertThat(response.vista()).isEqualTo(VistaPostural.FRENTE);
        assertThat(response.pacienteId()).isEqualTo(1L);
        assertThat(response.avaliacaoFisioterapeuticaId()).isEqualTo(1L);
        assertThat(response.reavaliacaoId()).isNull();
        assertThat(response.temFoto()).isFalse();
        assertThat(response.landmarks()).isEmpty();
    }

    @Test
    void criar_semPacienteIdComAvaliacao_usaOPacienteDaAvaliacao() {
        // FE anterior à #247: cria a análise só com a avaliação.
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L))
                .thenReturn(Optional.of(avaliacaoFisioterapeutica()));
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(null, 1L, null, VistaPostural.FRENTE));

        assertThat(response.pacienteId()).isEqualTo(1L);
        assertThat(response.avaliacaoFisioterapeuticaId()).isEqualTo(1L);
    }

    @Test
    void criar_semPacienteIdESemVinculo_deveLancarIllegalArgument() {
        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(null, null, null, VistaPostural.FRENTE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pacienteId");
        verifyNoInteractions(pacienteRepository);
    }

    @Test
    void criar_soComPaciente_deveNascerSolta() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(1L, null, null, VistaPostural.COSTAS));

        assertThat(response.pacienteId()).isEqualTo(1L);
        assertThat(response.avaliacaoFisioterapeuticaId()).isNull();
        assertThat(response.reavaliacaoId()).isNull();
        verifyNoInteractions(avaliacaoFisioterapeuticaRepository, reavaliacaoRepository);
        verify(avaliacaoPosturalRepository, never())
                .existsByAvaliacaoFisioterapeuticaIdAndVistaAndAtivoTrue(any(), any());
    }

    @Test
    void criar_comReavaliacaoDoPaciente_deveVincularAReavaliacao() {
        Paciente paciente = paciente(1L);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(reavaliacaoRepository.findByIdComPaciente(3L)).thenReturn(Optional.of(reavaliacao(paciente, 3L)));
        when(avaliacaoPosturalRepository.existsByReavaliacaoIdAndVistaAndAtivoTrue(3L, VistaPostural.FRENTE))
                .thenReturn(false);
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(1L, null, 3L, VistaPostural.FRENTE));

        assertThat(response.reavaliacaoId()).isEqualTo(3L);
        assertThat(response.avaliacaoFisioterapeuticaId()).isNull();
    }

    @Test
    void criar_comAvaliacaoEReavaliacao_deveLancarIllegalArgumentSemConsultarNada() {
        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, 1L, 3L, VistaPostural.FRENTE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não as duas");

        verifyNoInteractions(pacienteRepository, avaliacaoFisioterapeuticaRepository, reavaliacaoRepository);
        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_comAvaliacaoDeOutroPaciente_deveLancarBusinessException() {
        when(pacienteRepository.findById(2L)).thenReturn(Optional.of(paciente(2L)));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L))
                .thenReturn(Optional.of(avaliacaoFisioterapeutica()));

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(2L, 1L, null, VistaPostural.FRENTE)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("não pertence ao paciente");

        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_comReavaliacaoDeOutroPaciente_deveLancarBusinessException() {
        when(pacienteRepository.findById(2L)).thenReturn(Optional.of(paciente(2L)));
        when(reavaliacaoRepository.findByIdComPaciente(3L)).thenReturn(Optional.of(reavaliacao(paciente(1L), 3L)));

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(2L, null, 3L, VistaPostural.FRENTE)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Reavaliação não pertence ao paciente");
    }

    @Test
    void criar_comReavaliacaoInexistente_deveLancarResourceNotFound() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        when(reavaliacaoRepository.findByIdComPaciente(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, null, 99L, VistaPostural.FRENTE)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Reavaliação não encontrada: 99");
    }

    @Test
    void criar_comPacienteInexistente_deveLancarResourceNotFound() {
        when(pacienteRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(99L, null, null, VistaPostural.FRENTE)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente não encontrado: 99");
    }

    @Test
    void criar_comPacienteInativo_deveLancarBusinessException() {
        Paciente inativo = paciente(1L);
        inativo.setAtivo(false);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(inativo));

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, 1L, null, VistaPostural.FRENTE)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Paciente inativo não aceita novos registros clínicos");

        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_comAvaliacaoInexistente_deveLancarResourceNotFound() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, 99L, null, VistaPostural.FRENTE)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Avaliação fisioterapêutica não encontrada: 99");

        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_comVistaJaAtivaNaAvaliacao_deveLancarConflict() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L))
                .thenReturn(Optional.of(avaliacaoFisioterapeutica()));
        when(avaliacaoPosturalRepository.existsByAvaliacaoFisioterapeuticaIdAndVistaAndAtivoTrue(
                        1L, VistaPostural.FRENTE))
                .thenReturn(true);

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, 1L, null, VistaPostural.FRENTE)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("FRENTE");

        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_comVistaJaAtivaNaReavaliacao_deveLancarConflict() {
        Paciente paciente = paciente(1L);
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente));
        when(reavaliacaoRepository.findByIdComPaciente(3L)).thenReturn(Optional.of(reavaliacao(paciente, 3L)));
        when(avaliacaoPosturalRepository.existsByReavaliacaoIdAndVistaAndAtivoTrue(3L, VistaPostural.FRENTE))
                .thenReturn(true);

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(1L, null, 3L, VistaPostural.FRENTE)))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Reavaliação já possui");
    }

    @Test
    void listarPorPaciente_comPacienteInexistente_deveLancarResourceNotFound() {
        when(pacienteRepository.existsById(99L)).thenReturn(false);

        assertThatThrownBy(() -> service.listarPorPaciente(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente não encontrado: 99");
    }

    @Test
    void listarPorPaciente_deveDevolverAsAnalisesDoRepositorio() {
        AvaliacaoPostural solta = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        solta.setAvaliacaoFisioterapeutica(null);
        when(pacienteRepository.existsById(1L)).thenReturn(true);
        when(avaliacaoPosturalRepository.findAtivasByPaciente(1L)).thenReturn(List.of(solta));

        assertThat(service.listarPorPaciente(1L)).singleElement().satisfies(r -> {
            assertThat(r.pacienteId()).isEqualTo(1L);
            assertThat(r.avaliacaoFisioterapeuticaId()).isNull();
        });
    }

    @Test
    void alterarVinculo_comOsDoisNulos_deveDeixarAAnaliseSolta() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseAtualizada();

        var response = service.alterarVinculo(10L, new AvaliacaoPosturalVinculoDTO(null, null));

        assertThat(response.avaliacaoFisioterapeuticaId()).isNull();
        assertThat(response.reavaliacaoId()).isNull();
        assertThat(analise.getAvaliacaoFisioterapeutica()).isNull();
    }

    @Test
    void alterarVinculo_daAvaliacaoParaAReavaliacao_deveTrocarOVinculo() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        when(reavaliacaoRepository.findByIdComPaciente(3L))
                .thenReturn(Optional.of(reavaliacao(analise.getPaciente(), 3L)));
        when(avaliacaoPosturalRepository.existsByReavaliacaoIdAndVistaAndAtivoTrue(3L, VistaPostural.FRENTE))
                .thenReturn(false);
        devolverAnaliseAtualizada();

        var response = service.alterarVinculo(10L, new AvaliacaoPosturalVinculoDTO(null, 3L));

        assertThat(response.reavaliacaoId()).isEqualTo(3L);
        assertThat(response.avaliacaoFisioterapeuticaId()).isNull();
    }

    @Test
    void alterarVinculo_mantendoAMesmaAvaliacao_naoContaComoDuplicata() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L))
                .thenReturn(Optional.of(analise.getAvaliacaoFisioterapeutica()));
        devolverAnaliseAtualizada();

        var response = service.alterarVinculo(10L, new AvaliacaoPosturalVinculoDTO(1L, null));

        assertThat(response.avaliacaoFisioterapeuticaId()).isEqualTo(1L);
        verify(avaliacaoPosturalRepository, never())
                .existsByAvaliacaoFisioterapeuticaIdAndVistaAndAtivoTrue(any(), any());
    }

    @Test
    void alterarVinculo_comAvaliacaoDeOutroPaciente_deveLancarBusinessExceptionSemAlterar() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        analise.setAvaliacaoFisioterapeutica(null);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        AvaliacaoFisioterapeutica deOutro = avaliacaoFisioterapeutica(paciente(2L));
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(1L)).thenReturn(Optional.of(deOutro));

        assertThatThrownBy(() -> service.alterarVinculo(10L, new AvaliacaoPosturalVinculoDTO(1L, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("não pertence ao paciente");

        verify(avaliacaoPosturalRepository, never()).saveAndFlush(any());
    }

    @Test
    void alterarVinculo_comOsDoisPreenchidos_deveLancarIllegalArgument() {
        assertThatThrownBy(() -> service.alterarVinculo(10L, new AvaliacaoPosturalVinculoDTO(1L, 3L)))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(avaliacaoPosturalRepository);
    }

    @Test
    void alterarVinculo_comAnaliseInexistente_deveLancarResourceNotFound() {
        when(avaliacaoPosturalRepository.findAtivaById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.alterarVinculo(99L, new AvaliacaoPosturalVinculoDTO(null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void buscarPorId_quandoInexistenteOuCancelada_deveLancarResourceNotFound() {
        when(avaliacaoPosturalRepository.findAtivaById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Análise postural não encontrada: 99");
    }

    @Test
    void listarPorAvaliacaoFisioterapeutica_comAvaliacaoInexistente_deveLancarResourceNotFound() {
        when(avaliacaoFisioterapeuticaRepository.findByIdComPaciente(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.listarPorAvaliacaoFisioterapeutica(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void atualizar_comLandmarksValidos_devePersistirECalcularMetricas() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));
        devolverAnaliseAtualizada();

        // Ombros com Δx = 0.2 e Δy = 0.2 → reta a 45°.
        var dto = new AvaliacaoPosturalUpdateDTO(
                new BigDecimal("0.480"),
                null,
                null,
                "Elevação de ombro D",
                List.of(
                        landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2"),
                        landmark(CodigoLandmark.OMBRO_DIR, "0.6", "0.4")));

        var response = service.atualizar(10L, dto);

        assertThat(response.metricas().desnivelOmbrosGraus()).isEqualByComparingTo("45.00");
        assertThat(response.metricas().inclinacaoCabecaGraus()).isNull();
        assertThat(response.metricas().desnivelQuadrilGraus()).isNull();
        assertThat(response.landmarks()).hasSize(2);
        assertThat(response.observacoes()).isEqualTo("Elevação de ombro D");
    }

    @Test
    void atualizar_comPontosNivelados_deveCalcularZeroGraus() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));
        devolverAnaliseAtualizada();

        var response = service.atualizar(
                10L,
                updateComLandmarks(List.of(
                        landmark(CodigoLandmark.OLHO_ESQ, "0.45", "0.12"),
                        landmark(CodigoLandmark.OLHO_DIR, "0.55", "0.12"))));

        assertThat(response.metricas().inclinacaoCabecaGraus()).isEqualByComparingTo("0.00");
    }

    @Test
    void atualizar_comProporcaoImagem_deveCorrigirOAnguloPelaRazaoDaFoto() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));
        devolverAnaliseAtualizada();

        // Δx normalizado 0.2 * proporção 0.5 = 0.1 efetivo; Δy = 0.2 → atan2(0.2, 0.1).
        var dto = new AvaliacaoPosturalUpdateDTO(
                null,
                null,
                new BigDecimal("0.5"),
                null,
                List.of(
                        landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2"),
                        landmark(CodigoLandmark.OMBRO_DIR, "0.6", "0.4")));

        var response = service.atualizar(10L, dto);

        assertThat(response.metricas().desnivelOmbrosGraus()).isEqualByComparingTo("63.43");
        assertThat(response.proporcaoImagem()).isEqualByComparingTo("0.5");
    }

    @Test
    void atualizar_semCalibracao_deveTrazerDesvioApenasNormalizado() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));
        devolverAnaliseAtualizada();

        // Ponto médio dos ombros = 0.5; prumo em 0.48 → desvio 0.02.
        var dto = new AvaliacaoPosturalUpdateDTO(
                new BigDecimal("0.48"),
                null,
                null,
                null,
                List.of(
                        landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2"),
                        landmark(CodigoLandmark.OMBRO_DIR, "0.6", "0.2")));

        var response = service.atualizar(10L, dto);

        assertThat(response.metricas().desvioPrumoNormalizado()).isEqualByComparingTo("0.0200");
        assertThat(response.metricas().desvioPrumoCm()).isNull();
    }

    @Test
    void atualizar_comCalibracao_deveConverterDesvioParaCentimetros() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));
        devolverAnaliseAtualizada();

        var dto = new AvaliacaoPosturalUpdateDTO(
                new BigDecimal("0.48"),
                new BigDecimal("50"),
                null,
                null,
                List.of(
                        landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2"),
                        landmark(CodigoLandmark.OMBRO_DIR, "0.6", "0.2")));

        var response = service.atualizar(10L, dto);

        assertThat(response.metricas().desvioPrumoCm()).isEqualByComparingTo("1.00");
    }

    @Test
    void atualizar_comLandmarkDeOutraVista_deveLancarBusinessException() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));

        assertThatThrownBy(() -> service.atualizar(
                        10L, updateComLandmarks(List.of(landmark(CodigoLandmark.ORELHA, "0.4", "0.2")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("ORELHA");

        verify(avaliacaoPosturalRepository, never()).saveAndFlush(any());
    }

    @Test
    void atualizar_comLandmarkDuplicado_deveLancarBusinessException() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO)));

        assertThatThrownBy(() -> service.atualizar(
                        10L,
                        updateComLandmarks(List.of(
                                landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2"),
                                landmark(CodigoLandmark.OMBRO_ESQ, "0.41", "0.21")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("duplicidade");
    }

    @Test
    void atualizar_emAnaliseConcluida_deveLancarBusinessException() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA)));

        assertThatThrownBy(() -> service.atualizar(
                        10L, updateComLandmarks(List.of(landmark(CodigoLandmark.OMBRO_ESQ, "0.4", "0.2")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("concluída");

        verify(avaliacaoPosturalRepository, never()).saveAndFlush(any());
    }

    @Test
    void concluir_comPontosIncompletos_deveLancarBusinessException() {
        AvaliacaoPostural analise = analise(VistaPostural.LADO_DIREITO, StatusAvaliacaoPostural.RASCUNHO);
        analise.setFotoContentType("image/jpeg");
        analise.setLandmarks("[{\"codigo\":\"ORELHA\",\"x\":0.5,\"y\":0.1}]");
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.concluir(10L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("Pontos obrigatórios não marcados");
    }

    @Test
    void concluir_semFoto_deveLancarBusinessException() {
        AvaliacaoPostural analise = analise(VistaPostural.LADO_DIREITO, StatusAvaliacaoPostural.RASCUNHO);
        analise.setLandmarks(landmarksCompletosLaterais());
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.concluir(10L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("sem foto");
    }

    @Test
    void concluir_comPontosCompletosEFoto_deveMarcarComoConcluida() {
        AvaliacaoPostural analise = analise(VistaPostural.LADO_DIREITO, StatusAvaliacaoPostural.RASCUNHO);
        analise.setLandmarks(landmarksCompletosLaterais());
        analise.setFotoContentType("image/jpeg");
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseAtualizada();

        var response = service.concluir(10L);

        assertThat(response.status()).isEqualTo(StatusAvaliacaoPostural.CONCLUIDA);
        assertThat(response.temFoto()).isTrue();
    }

    @Test
    void concluir_emAnaliseJaConcluida_deveLancarBusinessException() {
        when(avaliacaoPosturalRepository.findAtivaById(10L))
                .thenReturn(Optional.of(analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA)));

        assertThatThrownBy(() -> service.concluir(10L)).isInstanceOf(BusinessException.class);
    }

    @Test
    void cancelar_deveFazerExclusaoLogica() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseAtualizada();

        service.cancelar(10L);

        assertThat(analise.isAtivo()).isFalse();
        verify(avaliacaoPosturalRepository).saveAndFlush(analise);
    }

    @Test
    void enviarFoto_comJpegEmRascunho_devePersistirEAtualizarMarcador() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseSalva();
        byte[] conteudo = imagem("jpg", 1080, 1440);
        when(fotoStorage.salvar(eq(10L), any(), eq("image/jpeg"), eq(1080), eq(1440)))
                .thenReturn(new FotoArmazenada(
                        conteudo, "image/jpeg", conteudo.length, 1080, 1440, LocalDateTime.of(2026, 7, 20, 10, 5)));

        var response = service.enviarFoto(10L, multipart(conteudo));

        assertThat(response.avaliacaoPosturalId()).isEqualTo(10L);
        assertThat(response.contentType()).isEqualTo("image/jpeg");
        assertThat(response.tamanhoBytes()).isEqualTo(conteudo.length);
        assertThat(response.larguraPx()).isEqualTo(1080);
        assertThat(response.alturaPx()).isEqualTo(1440);
        assertThat(response.dataCriacao()).isNotNull();
        assertThat(analise.getFotoContentType()).isEqualTo("image/jpeg");
        assertThat(analise.getDataAtualizacao()).isNotNull();
        verify(avaliacaoPosturalRepository).save(analise);
    }

    @Test
    void enviarFoto_detectaFormatoPeloConteudoENaoPelaExtensao() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseSalva();
        byte[] conteudo = imagem("png", 800, 600);
        when(fotoStorage.salvar(eq(10L), any(), eq("image/png"), eq(800), eq(600)))
                .thenReturn(new FotoArmazenada(
                        conteudo, "image/png", conteudo.length, 800, 600, LocalDateTime.of(2026, 7, 20, 10, 5)));

        // PNG enviado com nome .jpg e Content-Type de JPEG: valem os magic bytes
        var response = service.enviarFoto(10L, multipart(conteudo));

        assertThat(response.contentType()).isEqualTo("image/png");
        assertThat(analise.getFotoContentType()).isEqualTo("image/png");
    }

    @Test
    void enviarFoto_emAnaliseConcluida_deveLancarBusinessException() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart(imagem("jpg", 100, 100))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("não pode ser substituída");
        verifyNoInteractions(fotoStorage);
    }

    @Test
    void enviarFoto_comAnaliseInexistenteOuCancelada_deveLancarResourceNotFound() {
        when(avaliacaoPosturalRepository.findAtivaById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.enviarFoto(99L, multipart(imagem("jpg", 100, 100))))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void enviarFoto_comArquivoQueNaoEImagem_deveLancarIllegalArgument() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart("isto não é uma imagem".getBytes())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JPEG ou PNG");
        verifyNoInteractions(fotoStorage);
    }

    @Test
    void enviarFoto_comConteudoCorrompido_deveLancarIllegalArgument() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        byte[] soMagicBytes = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00, 0x01, 0x02};

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart(soMagicBytes)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inválido ou corrompido");
        verifyNoInteractions(fotoStorage);
    }

    @Test
    void enviarFoto_acimaDoTamanhoMaximo_deveLancarBusinessException() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        byte[] excedente = new byte[(int) AvaliacaoPosturalService.TAMANHO_MAXIMO_FOTO_BYTES + 1];

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart(excedente)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("2 MB");
        verifyNoInteractions(fotoStorage);
    }

    @Test
    void enviarFoto_acimaDaDimensaoMaxima_deveLancarIllegalArgumentSemDecodificar() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        // 10001x1: header declara largura acima do teto com um arquivo minúsculo
        byte[] conteudo = imagem("png", AvaliacaoPosturalService.DIMENSAO_MAXIMA_PX + 1, 1);

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart(conteudo)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dimensão máxima");
        verifyNoInteractions(fotoStorage);
    }

    @Test
    void enviarFoto_comColisaoDeUploadsConcorrentes_deveRepetirComoSubstituicao() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseSalva();
        byte[] conteudo = imagem("jpg", 1080, 1440);
        when(fotoStorage.salvar(eq(10L), any(), eq("image/jpeg"), eq(1080), eq(1440)))
                .thenThrow(new DataIntegrityViolationException("constraint única violada"))
                .thenReturn(new FotoArmazenada(
                        conteudo, "image/jpeg", conteudo.length, 1080, 1440, LocalDateTime.of(2026, 7, 20, 10, 5)));

        var response = service.enviarFoto(10L, multipart(conteudo));

        assertThat(response.contentType()).isEqualTo("image/jpeg");
        verify(fotoStorage, times(2)).salvar(eq(10L), any(), eq("image/jpeg"), eq(1080), eq(1440));
    }

    @Test
    void enviarFoto_semArquivo_deveLancarIllegalArgument() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.enviarFoto(10L, multipart(new byte[0])))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("obrigatória");
    }

    @Test
    void buscarFoto_comFotoPresente_deveDevolverBinarioEMetadados() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        FotoArmazenada foto = new FotoArmazenada(
                new byte[] {1, 2, 3}, "image/jpeg", 3, 1080, 1440, LocalDateTime.of(2026, 7, 20, 10, 5));
        when(fotoStorage.recuperar(10L)).thenReturn(Optional.of(foto));

        assertThat(service.buscarFoto(10L)).isEqualTo(foto);
    }

    @Test
    void buscarFoto_semFoto_deveLancarResourceNotFound() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        when(fotoStorage.recuperar(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarFoto(10L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("sem foto");
    }

    private byte[] imagem(String formato, int largura, int altura) {
        try {
            BufferedImage imagem = new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream saida = new ByteArrayOutputStream();
            ImageIO.write(imagem, formato, saida);
            return saida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private MockMultipartFile multipart(byte[] conteudo) {
        return new MockMultipartFile("foto", "foto.jpg", "image/jpeg", conteudo);
    }

    private String landmarksCompletosLaterais() {
        return """
                [
                  {"codigo":"ORELHA","x":0.50,"y":0.10},
                  {"codigo":"OMBRO","x":0.49,"y":0.25},
                  {"codigo":"QUADRIL","x":0.50,"y":0.50},
                  {"codigo":"JOELHO","x":0.51,"y":0.75},
                  {"codigo":"TORNOZELO","x":0.50,"y":0.95}
                ]
                """;
    }

    // --- Achados por vista (#256) ---

    @Test
    void criar_comAchadosDaVista_gravaSemRepetidosNaOrdemRecebida() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(
                1L, null, null, VistaPostural.FRENTE, List.of("GENO_VALGO", "ROTACAO_CERVICAL", "GENO_VALGO")));

        assertThat(response.achados()).containsExactly("GENO_VALGO", "ROTACAO_CERVICAL");
    }

    @Test
    void criar_comAchadoDeOutraVista_deveLancarIllegalArgumentSemGravar() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));

        assertThatThrownBy(() -> service.criar(new AvaliacaoPosturalRequestDTO(
                        1L, null, null, VistaPostural.FRENTE, List.of("ESCOLIOSE_LOMBAR"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ESCOLIOSE_LOMBAR")
                .hasMessageContaining("FRENTE");
        verify(avaliacaoPosturalRepository, never()).save(any());
    }

    @Test
    void criar_semAchados_nasceComListaVazia() {
        when(pacienteRepository.findById(1L)).thenReturn(Optional.of(paciente(1L)));
        devolverAnaliseSalva();

        var response = service.criar(new AvaliacaoPosturalRequestDTO(1L, null, null, VistaPostural.COSTAS));

        assertThat(response.achados()).isEmpty();
    }

    @Test
    void atualizar_comAchados_substituiEListaVaziaLimpa() {
        AvaliacaoPostural analise = analise(VistaPostural.LADO_DIREITO, StatusAvaliacaoPostural.RASCUNHO);
        analise.setAchados(List.of("PE_PLANO"));
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseAtualizada();

        var trocados = service.atualizar(
                10L, new AvaliacaoPosturalUpdateDTO(null, null, null, null, null, List.of("GENO_FLEXO", "PE_CAVO")));
        assertThat(trocados.achados()).containsExactly("GENO_FLEXO", "PE_CAVO");

        var limpos = service.atualizar(10L, new AvaliacaoPosturalUpdateDTO(null, null, null, null, null, List.of()));
        assertThat(limpos.achados()).isEmpty();
    }

    @Test
    void atualizar_semAchados_mantemOsGravados() {
        AvaliacaoPostural analise = analise(VistaPostural.COSTAS, StatusAvaliacaoPostural.RASCUNHO);
        analise.setAchados(List.of("PE_VARO"));
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));
        devolverAnaliseAtualizada();

        var response = service.atualizar(10L, new AvaliacaoPosturalUpdateDTO(null, null, null, "Obs", null));

        assertThat(response.achados()).containsExactly("PE_VARO");
    }

    @Test
    void atualizar_comAchadoDeOutraVistaOuInvalido_deveLancarIllegalArgument() {
        AvaliacaoPostural analise = analise(VistaPostural.LADO_ESQUERDO, StatusAvaliacaoPostural.RASCUNHO);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.atualizar(
                        10L, new AvaliacaoPosturalUpdateDTO(null, null, null, null, null, List.of("PE_ADUTO"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("LADO_ESQUERDO");
        assertThatThrownBy(() -> service.atualizar(
                        10L, new AvaliacaoPosturalUpdateDTO(null, null, null, null, null, List.of("INEXISTENTE"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("INEXISTENTE");
        verify(avaliacaoPosturalRepository, never()).saveAndFlush(any());
    }

    @Test
    void atualizar_achadosEmAnaliseConcluida_deveLancarBusinessException() {
        AvaliacaoPostural analise = analise(VistaPostural.FRENTE, StatusAvaliacaoPostural.CONCLUIDA);
        when(avaliacaoPosturalRepository.findAtivaById(10L)).thenReturn(Optional.of(analise));

        assertThatThrownBy(() -> service.atualizar(
                        10L, new AvaliacaoPosturalUpdateDTO(null, null, null, null, null, List.of("GENO_VARO"))))
                .isInstanceOf(BusinessException.class);
    }
}
