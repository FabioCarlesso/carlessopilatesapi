package com.carlesso.pilatesapi.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carlesso.pilatesapi.dto.AtendimentoEvolucaoDTO;
import com.carlesso.pilatesapi.dto.AtendimentoRequestDTO;
import com.carlesso.pilatesapi.dto.AtendimentoResponseDTO;
import com.carlesso.pilatesapi.dto.AulaProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.dto.ConfirmacaoAulaRequestDTO;
import com.carlesso.pilatesapi.dto.ConversaoReservaResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.dto.SessaoPilatesResponseDTO;
import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusSessao;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoSessao;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.service.AtendimentoService;
import com.carlesso.pilatesapi.service.AulaService;
import com.carlesso.pilatesapi.service.ConfirmacaoAulaService;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.PagamentoService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(AulaController.class)
@AutoConfigureMockMvc(addFilters = false)
class AulaControllerTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    AulaService aulaService;

    @MockitoBean
    AtendimentoService atendimentoService;

    @MockitoBean
    PagamentoService pagamentoService;

    @MockitoBean
    ConfirmacaoAulaService confirmacaoService;

    @MockitoBean
    JwtService jwtService;

    @MockitoBean
    CustomUserDetailsService customUserDetailsService;

    private AulaResponseDTO aulaResponse(boolean realizada) {
        return new AulaResponseDTO(
                1L, 1L, "Ana", 7L, "Paula", 1L, LocalDate.of(2025, 2, 3), null, realizada, false, null, false);
    }

    @Test
    void converterReserva_semCorpo_retorna200ComAulaEComplemento() throws Exception {
        var complemento = new PagamentoResponseDTO(
                9L,
                1L,
                "Ana",
                1L,
                new BigDecimal("15.00"),
                StatusPagamento.PENDENTE,
                null,
                null,
                LocalDate.of(2025, 2, 13),
                LocalDate.of(2025, 2, 3),
                LocalDate.of(2025, 2, 3),
                1,
                new BigDecimal("15.00"),
                0,
                0,
                TipoCobranca.COMPLEMENTO,
                null,
                null,
                0,
                new BigDecimal("70.00"),
                1L);
        when(pagamentoService.converterReserva(1L, null))
                .thenReturn(new ConversaoReservaResponseDTO(aulaResponse(false), complemento));

        mockMvc.perform(patch("/aulas/1/converter-reserva"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aula.realizada").value(false))
                .andExpect(jsonPath("$.aula.reservada").value(false))
                .andExpect(jsonPath("$.complemento.tipo").value("COMPLEMENTO"))
                .andExpect(jsonPath("$.complemento.valor").value(15.00));
    }

    @Test
    void converterReserva_comValorInformado_repassaOValor() throws Exception {
        when(pagamentoService.converterReserva(eq(1L), any())).thenReturn(null);

        mockMvc.perform(patch("/aulas/1/converter-reserva")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valorComplemento\":12.00}"))
                .andExpect(status().isOk());
        org.mockito.Mockito.verify(pagamentoService).converterReserva(1L, new BigDecimal("12.00"));
    }

    @Test
    void converterReserva_valorZero_retorna400SemChamarOServico() throws Exception {
        mockMvc.perform(patch("/aulas/1/converter-reserva")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valorComplemento\":0}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(pagamentoService);
    }

    @Test
    void converterReserva_aulaNaoReservada_retorna409() throws Exception {
        when(pagamentoService.converterReserva(1L, null))
                .thenThrow(new ConflictException("Só aula reservada pode ser convertida em aula normal"));

        mockMvc.perform(patch("/aulas/1/converter-reserva"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("reservada")));
    }

    @Test
    void listarPorPeriodo_retorna200ComProfissionalNoPayload() throws Exception {
        when(aulaService.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), null, null, null))
                .thenReturn(List.of(aulaResponse(true)));

        mockMvc.perform(get("/aulas").param("inicio", "2025-02-01").param("fim", "2025-02-28"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].profissionalId").value(7))
                .andExpect(jsonPath("$[0].profissionalNome").value("Paula"));
    }

    @Test
    void listarPorPeriodo_comFiltrosOpcionais_repassaTodosAoService() throws Exception {
        when(aulaService.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), 7L, 1L, true))
                .thenReturn(List.of(aulaResponse(true)));

        mockMvc.perform(get("/aulas")
                        .param("inicio", "2025-02-01")
                        .param("fim", "2025-02-28")
                        .param("profissionalId", "7")
                        .param("pacienteId", "1")
                        .param("realizada", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void listarPorPeriodo_semRegistros_retorna200ComListaVazia() throws Exception {
        when(aulaService.listarPorPeriodo(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28), null, null, null))
                .thenReturn(List.of());

        mockMvc.perform(get("/aulas").param("inicio", "2025-02-01").param("fim", "2025-02-28"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void listarPorPeriodo_semPeriodo_retorna400() throws Exception {
        mockMvc.perform(get("/aulas").param("inicio", "2025-02-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void listarPorPeriodo_inicioPosteriorAoFim_retorna400() throws Exception {
        when(aulaService.listarPorPeriodo(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 2, 1), null, null, null))
                .thenThrow(new IllegalArgumentException("Período inicial não pode ser maior que o período final"));

        mockMvc.perform(get("/aulas").param("inicio", "2025-03-01").param("fim", "2025-02-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Período inicial não pode ser maior que o período final"));
    }

    @Test
    void listarPorPeriodo_acimaDoLimiteDeDias_retorna400() throws Exception {
        when(aulaService.listarPorPeriodo(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), null, null, null))
                .thenThrow(new IllegalArgumentException("Consulta por período limitada a 92 dias"));

        mockMvc.perform(get("/aulas").param("inicio", "2025-01-01").param("fim", "2025-12-31"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Consulta por período limitada a 92 dias"));
    }

    @Test
    void buscar_encontrada_retorna200() throws Exception {
        when(aulaService.buscarPorId(1L)).thenReturn(aulaResponse(false));

        mockMvc.perform(get("/aulas/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.realizada").value(false))
                .andExpect(jsonPath("$.data").value("2025-02-03"));
    }

    @Test
    void buscar_naoEncontrada_retorna404() throws Exception {
        when(aulaService.buscarPorId(99L)).thenThrow(new ResourceNotFoundException("Aula não encontrada: 99"));

        mockMvc.perform(get("/aulas/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Aula não encontrada: 99"));
    }

    @Test
    void listarPorPaciente_retorna200() throws Exception {
        when(aulaService.buscarPorPaciente(eq(1L), any()))
                .thenReturn(new PageImpl<>(List.of(aulaResponse(false), aulaResponse(true))));

        mockMvc.perform(get("/aulas/paciente/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void listarPorPagamento_retorna200() throws Exception {
        when(aulaService.buscarPorPagamento(1L)).thenReturn(List.of(aulaResponse(false)));

        mockMvc.perform(get("/aulas/pagamento/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void realizar_retorna200ComRealizadaTrue() throws Exception {
        when(aulaService.realizarAula(eq(1L), isNull())).thenReturn(aulaResponse(true));

        mockMvc.perform(patch("/aulas/1/realizar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.realizada").value(true));
    }

    @Test
    void realizar_comProfissional_retorna200ComRealizadaTrue() throws Exception {
        when(aulaService.realizarAula(1L, 2L)).thenReturn(aulaResponse(true));

        mockMvc.perform(patch("/aulas/1/realizar").param("profissionalId", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.realizada").value(true));
    }

    @Test
    void realizar_comProfissionalInexistente_retorna404() throws Exception {
        when(aulaService.realizarAula(eq(1L), eq(99L)))
                .thenThrow(new ResourceNotFoundException("Profissional não encontrado: 99"));

        mockMvc.perform(patch("/aulas/1/realizar").param("profissionalId", "99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void realizar_aaulaJaRealizada_retorna409() throws Exception {
        when(aulaService.realizarAula(eq(1L), isNull()))
                .thenThrow(new ConflictException("Aula já foi marcada como realizada"));

        mockMvc.perform(patch("/aulas/1/realizar"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void realizar_profissionalInativo_retorna422() throws Exception {
        when(aulaService.realizarAula(eq(1L), eq(2L)))
                .thenThrow(new BusinessException("Profissional inativo não pode ser vinculado à aula"));

        mockMvc.perform(patch("/aulas/1/realizar").param("profissionalId", "2"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void realizar_naoEncontrada_retorna404() throws Exception {
        when(aulaService.realizarAula(eq(99L), isNull()))
                .thenThrow(new ResourceNotFoundException("Aula não encontrada: 99"));

        mockMvc.perform(patch("/aulas/99/realizar")).andExpect(status().isNotFound());
    }

    @Test
    void atribuirProfissional_retorna200ComVinculo() throws Exception {
        when(aulaService.atribuirProfissional(1L, 7L)).thenReturn(aulaResponse(false));

        mockMvc.perform(patchProfissional("/aulas/1/profissional", 7L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").value(7))
                .andExpect(jsonPath("$.profissionalNome").value("Paula"))
                .andExpect(jsonPath("$.realizada").value(false));
    }

    @Test
    void atribuirProfissional_comProfissionalIdNulo_retorna200SemVinculo() throws Exception {
        when(aulaService.atribuirProfissional(eq(1L), isNull()))
                .thenReturn(new AulaResponseDTO(
                        1L, 1L, "Ana", null, null, 1L, LocalDate.of(2025, 2, 3), null, false, false, null, false));

        mockMvc.perform(patchProfissional("/aulas/1/profissional", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissionalId").doesNotExist())
                .andExpect(jsonPath("$.profissionalNome").doesNotExist());
    }

    @Test
    void atribuirProfissional_semOCampoNoCorpo_retorna400SemChamarService() throws Exception {
        mockMvc.perform(patch("/aulas/1/profissional")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());

        verifyNoInteractions(aulaService);
    }

    @Test
    void atribuirProfissional_semCorpo_retorna400() throws Exception {
        mockMvc.perform(patch("/aulas/1/profissional").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(aulaService);
    }

    @Test
    void atribuirProfissional_aulaNaoEncontrada_retorna404() throws Exception {
        when(aulaService.atribuirProfissional(99L, 7L))
                .thenThrow(new ResourceNotFoundException("Aula não encontrada: 99"));

        mockMvc.perform(patchProfissional("/aulas/99/profissional", 7L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Aula não encontrada: 99"));
    }

    @Test
    void atribuirProfissional_profissionalInexistente_retorna404() throws Exception {
        when(aulaService.atribuirProfissional(1L, 99L))
                .thenThrow(new ResourceNotFoundException("Profissional não encontrado: 99"));

        mockMvc.perform(patchProfissional("/aulas/1/profissional", 99L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Profissional não encontrado: 99"));
    }

    @Test
    void atribuirProfissional_aulaJaRealizada_retorna409() throws Exception {
        when(aulaService.atribuirProfissional(1L, 7L))
                .thenThrow(new ConflictException("Aula já realizada não pode ter o profissional alterado"));

        mockMvc.perform(patchProfissional("/aulas/1/profissional", 7L))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void atribuirProfissional_profissionalInativo_retorna422() throws Exception {
        when(aulaService.atribuirProfissional(1L, 7L))
                .thenThrow(new BusinessException("Profissional inativo não pode ser vinculado à aula"));

        mockMvc.perform(patchProfissional("/aulas/1/profissional", 7L))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void remarcar_retorna200ComNovaData() throws Exception {
        when(aulaService.remarcar(1L, LocalDate.of(2025, 2, 20), null))
                .thenReturn(new AulaResponseDTO(
                        1L, 1L, "Ana", 7L, "Paula", 1L, LocalDate.of(2025, 2, 20), null, false, false, null, false));

        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"2025-02-20\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value("2025-02-20"))
                .andExpect(jsonPath("$.pagamentoId").value(1))
                .andExpect(jsonPath("$.realizada").value(false));
    }

    @Test
    void remarcar_semData_retorna400ComDetalheDoCampo() throws Exception {
        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[?(@.campo == 'data')].mensagem").exists());

        verifyNoInteractions(aulaService);
    }

    @Test
    void remarcar_comDataInvalida_retorna400SemDetalheDeCampo() throws Exception {
        // Formato não-ISO quebra na desserialização, antes da Bean Validation: cai no contrato genérico de corpo
        // malformado, sem `campos`. Diferente de `data` ausente, que chega à validação e aponta o campo.
        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"20/02/2025\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Corpo da requisição inválido ou malformado"))
                .andExpect(jsonPath("$.campos").doesNotExist());

        verifyNoInteractions(aulaService);
    }

    @Test
    void remarcar_comHorario_repassaOHorarioAoService() throws Exception {
        when(aulaService.remarcar(1L, LocalDate.of(2025, 2, 20), LocalTime.of(8, 0)))
                .thenReturn(new AulaResponseDTO(
                        1L,
                        1L,
                        "Ana",
                        7L,
                        "Paula",
                        1L,
                        LocalDate.of(2025, 2, 20),
                        LocalTime.of(8, 0),
                        false,
                        false,
                        null,
                        false));

        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"2025-02-20\",\"horario\":\"08:00\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.horario").value("08:00:00"));
    }

    @Test
    void remarcar_semVagaNoHorario_retorna409() throws Exception {
        when(aulaService.remarcar(1L, LocalDate.of(2025, 2, 20), LocalTime.of(8, 0)))
                .thenThrow(new ConflictException(
                        "Profissional Paula já atende 3 aula(s) em 2025-02-20 às 08:00; a capacidade por horário é 3"));

        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"2025-02-20\",\"horario\":\"08:00\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("capacidade por horário")));
    }

    @Test
    void remarcar_aulaJaRealizada_retorna409() throws Exception {
        when(aulaService.remarcar(1L, LocalDate.of(2025, 2, 20), null))
                .thenThrow(new ConflictException("Aula já realizada não pode ser remarcada"));

        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"2025-02-20\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Aula já realizada não pode ser remarcada"));
    }

    @Test
    void remarcar_dataOcupada_retorna409ComMensagemExplicita() throws Exception {
        when(aulaService.remarcar(1L, LocalDate.of(2025, 2, 20), null))
                .thenThrow(new ConflictException("Paciente já possui aula na data 2025-02-20"));

        mockMvc.perform(patchRemarcar("/aulas/1/remarcar", "{\"data\":\"2025-02-20\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Paciente já possui aula na data 2025-02-20"));
    }

    @Test
    void remarcar_aulaNaoEncontrada_retorna404() throws Exception {
        when(aulaService.remarcar(99L, LocalDate.of(2025, 2, 20), null))
                .thenThrow(new ResourceNotFoundException("Aula não encontrada: 99"));

        mockMvc.perform(patchRemarcar("/aulas/99/remarcar", "{\"data\":\"2025-02-20\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Aula não encontrada: 99"));
    }

    @Test
    void detalhes_valido_repassaAoService() throws Exception {
        when(aulaService.atualizarDetalhes(1L, ModalidadeAula.ONLINE, "09/12 apenas"))
                .thenReturn(aulaResponse(false));

        mockMvc.perform(patchRemarcar(
                        "/aulas/1/detalhes", "{\"modalidade\":\"ONLINE\",\"observacao\":\"09/12 apenas\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void detalhes_observacaoAcimaDe200_retorna400() throws Exception {
        String longa = "x".repeat(201);

        mockMvc.perform(patchRemarcar(
                        "/aulas/1/detalhes", "{\"modalidade\":\"ONLINE\",\"observacao\":\"" + longa + "\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(aulaService);
    }

    @Test
    void detalhes_modalidadeInvalidaOuAusente_retorna400() throws Exception {
        mockMvc.perform(patchRemarcar("/aulas/1/detalhes", "{\"modalidade\":\"HIBRIDA\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patchRemarcar("/aulas/1/detalhes", "{\"observacao\":\"sem modalidade\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(aulaService);
    }

    private MockHttpServletRequestBuilder patchRemarcar(String url, String corpo) {
        return patch(url).contentType(MediaType.APPLICATION_JSON).content(corpo);
    }

    private MockHttpServletRequestBuilder patchProfissional(String url, Long profissionalId) throws Exception {
        return patch(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AulaProfissionalRequestDTO(profissionalId)));
    }

    private AtendimentoResponseDTO atendimento() {
        AulaResponseDTO aula = new AulaResponseDTO(
                1L, 1L, "Ana", 7L, "Paula", 1L, LocalDate.of(2025, 2, 3), null, true, false, 30L, false);
        SessaoPilatesResponseDTO sessao = new SessaoPilatesResponseDTO(
                30L,
                1L,
                "Ana",
                7L,
                "Paula",
                null,
                1L,
                TipoSessao.PILATES,
                StatusSessao.REALIZADA,
                LocalDate.of(2025, 2, 3),
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                0L);
        return new AtendimentoResponseDTO(aula, sessao, null);
    }

    @Test
    void registrarAtendimento_retorna200ComAulaESessaoVinculadas() throws Exception {
        when(atendimentoService.registrar(eq(1L), any())).thenReturn(atendimento());

        mockMvc.perform(post("/aulas/1/atendimento")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profissionalId\":7,\"tipo\":\"PILATES\",\"evolucao\":{\"dorAntes\":3}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aula.sessaoId").value(30))
                .andExpect(jsonPath("$.aula.temEvolucao").value(false))
                .andExpect(jsonPath("$.sessao.aulaId").value(1))
                .andExpect(jsonPath("$.evolucao").doesNotExist());
    }

    @Test
    void registrarAtendimento_semCorpo_repassaNuloAoService() throws Exception {
        when(atendimentoService.registrar(1L, null)).thenReturn(atendimento());

        mockMvc.perform(post("/aulas/1/atendimento")).andExpect(status().isOk());
    }

    @Test
    void registrarAtendimento_dorAntesAcimaDe10_retorna400SemChamarOService() throws Exception {
        mockMvc.perform(post("/aulas/1/atendimento")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new AtendimentoRequestDTO(
                                null,
                                null,
                                new AtendimentoEvolucaoDTO(
                                        null, null, null, null, 11, null, null, null, null, null, null)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[0].campo").value(containsString("dorAntes")));

        verifyNoInteractions(atendimentoService);
    }

    @Test
    void registrarAtendimento_aulaDeFeriado_retorna422() throws Exception {
        when(atendimentoService.registrar(eq(1L), any()))
                .thenThrow(new BusinessException("Aula de feriado não aceita atendimento"));

        mockMvc.perform(post("/aulas/1/atendimento")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Aula de feriado não aceita atendimento"));
    }

    @Test
    void registrarAtendimento_evolucaoJaRegistrada_retorna409() throws Exception {
        when(atendimentoService.registrar(eq(1L), any()))
                .thenThrow(new ConflictException("A sessão da aula já possui evolução registrada"));

        mockMvc.perform(post("/aulas/1/atendimento")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"evolucao\":{}}"))
                .andExpect(status().isConflict());
    }

    @Test
    void buscarAtendimento_retorna200() throws Exception {
        when(atendimentoService.buscar(1L)).thenReturn(atendimento());

        mockMvc.perform(get("/aulas/1/atendimento"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessao.id").value(30));
    }

    @Test
    void buscarAtendimento_aulaSemAtendimento_retorna404() throws Exception {
        when(atendimentoService.buscar(1L))
                .thenThrow(new ResourceNotFoundException("Aula sem atendimento registrado: 1"));

        mockMvc.perform(get("/aulas/1/atendimento")).andExpect(status().isNotFound());
    }

    private static final Authentication RECEPCAO =
            new UsernamePasswordAuthenticationToken("recepcao@carlessopilates.com", null, List.of());

    @Test
    void confirmar_naoVemComDesfecho_repassaPedidoEAutorAoService() throws Exception {
        var pedido =
                new ConfirmacaoAulaRequestDTO(StatusConfirmacao.NAO_VEM, DesfechoAusencia.REPOSICAO, "Filho doente");
        when(confirmacaoService.confirmar(1L, pedido, "recepcao@carlessopilates.com"))
                .thenReturn(aulaResponse(false));

        mockMvc.perform(patch("/aulas/1/confirmacao")
                        .principal(RECEPCAO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"NAO_VEM\",\"desfecho\":\"REPOSICAO\",\"observacao\":\"Filho doente\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.statusConfirmacao").value("PENDENTE"));
    }

    @Test
    void confirmar_semStatus_retorna400SemChamarService() throws Exception {
        mockMvc.perform(patch("/aulas/1/confirmacao")
                        .principal(RECEPCAO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"desfecho\":\"REALIZADA\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(confirmacaoService);
    }

    @Test
    void confirmar_observacaoLonga_retorna400() throws Exception {
        mockMvc.perform(patch("/aulas/1/confirmacao")
                        .principal(RECEPCAO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMADA\",\"observacao\":\"" + "x".repeat(201) + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(confirmacaoService);
    }

    @Test
    void confirmar_regraCruzadaRecusada_retorna400() throws Exception {
        when(confirmacaoService.confirmar(eq(1L), any(), any()))
                .thenThrow(new IllegalArgumentException("desfecho é obrigatório quando o paciente não vem"));

        mockMvc.perform(patch("/aulas/1/confirmacao")
                        .principal(RECEPCAO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"NAO_VEM\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("desfecho")));
    }

    @Test
    void confirmar_aulaDeFeriado_retorna409() throws Exception {
        when(confirmacaoService.confirmar(eq(1L), any(), any()))
                .thenThrow(new ConflictException("Aula de feriado não tem confirmação"));

        mockMvc.perform(patch("/aulas/1/confirmacao")
                        .principal(RECEPCAO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMADA\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void reposicoesPendentes_repassaFiltroDePaciente() throws Exception {
        when(confirmacaoService.reposicoesPendentes(5L)).thenReturn(List.of(aulaResponse(false)));

        mockMvc.perform(get("/aulas/reposicoes-pendentes").param("pacienteId", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1));
    }

    @Test
    void reposicoesPendentes_semFiltro_repassaNulo() throws Exception {
        when(confirmacaoService.reposicoesPendentes(null)).thenReturn(List.of());

        mockMvc.perform(get("/aulas/reposicoes-pendentes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }
}
