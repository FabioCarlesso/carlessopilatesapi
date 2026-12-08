package com.carlesso.pilatesapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carlesso.pilatesapi.dto.EvolucaoSessaoRequestDTO;
import com.carlesso.pilatesapi.dto.EvolucaoSessaoResponseDTO;
import com.carlesso.pilatesapi.dto.EvolucaoSessaoUpdateDTO;
import com.carlesso.pilatesapi.entity.EvolucaoSessao;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.EvolucaoSessaoService;
import com.carlesso.pilatesapi.service.JwtService;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(EvolucaoSessaoController.class)
@AutoConfigureMockMvc(addFilters = false)
class EvolucaoSessaoControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private EvolucaoSessaoService service;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Autowired
    private ObjectMapper mapper;

    private EvolucaoSessaoResponseDTO responseDTO() {
        return new EvolucaoSessaoResponseDTO(
                1L,
                1L,
                7L,
                "Paula Mendes",
                "350544-F",
                LocalDateTime.of(2026, 5, 10, 10, 30),
                "Reformer, Cadillac",
                "Reformer",
                null,
                5,
                2,
                "Dor lombar ao acordar",
                "Boa evolução",
                null,
                "Manter exercícios",
                null,
                LocalDateTime.of(2026, 5, 10, 10, 30),
                null,
                "admin@carlessopilates.com",
                null,
                null);
    }

    private EvolucaoSessaoRequestDTO requestDTO() {
        return new EvolucaoSessaoRequestDTO(
                1L,
                LocalDateTime.of(2026, 5, 10, 10, 30),
                "Reformer, Cadillac",
                "Reformer",
                null,
                5,
                2,
                "Dor lombar ao acordar",
                "Boa evolução",
                null,
                "Manter exercícios",
                null);
    }

    @Test
    void criar_comDadosValidos_deveRetornar201ComHeaderLocation() throws Exception {
        when(service.criar(any())).thenReturn(responseDTO());

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(requestDTO())))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.sessaoId").value(1))
                .andExpect(jsonPath("$.dorAntes").value(5))
                .andExpect(jsonPath("$.dorDepois").value(2))
                .andExpect(jsonPath("$.relatosQueixasPaciente").value("Dor lombar ao acordar"))
                .andExpect(jsonPath("$.respostaPaciente").value("Boa evolução"))
                .andExpect(jsonPath("$.profissionalId").value(7))
                .andExpect(jsonPath("$.profissionalNome").value("Paula Mendes"))
                .andExpect(jsonPath("$.profissionalNumeroRegistro").value("350544-F"));
    }

    @Test
    void criar_semSessaoId_deveRetornar400() throws Exception {
        var dto = new EvolucaoSessaoRequestDTO(
                null, LocalDateTime.now(), null, null, null, null, null, null, null, null, null, null);

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criar_semDataHoraRegistro_deveRetornar400() throws Exception {
        var dto = new EvolucaoSessaoRequestDTO(1L, null, null, null, null, null, null, null, null, null, null, null);

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criar_comDorForaDaEscala_deveRetornar400() throws Exception {
        var dto = new EvolucaoSessaoRequestDTO(
                1L, LocalDateTime.now(), null, null, null, 11, null, null, null, null, null, null);

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criar_comSessaoInexistente_deveRetornar404() throws Exception {
        when(service.criar(any())).thenThrow(new ResourceNotFoundException("Sessão não encontrada: 99"));

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(requestDTO())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Sessão não encontrada: 99"));
    }

    @Test
    void criar_comPacienteInativo_deveRetornar422() throws Exception {
        when(service.criar(any()))
                .thenThrow(new BusinessException("Paciente inativo não aceita novos registros clínicos: 1"));

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(requestDTO())))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Paciente inativo não aceita novos registros clínicos: 1"));
    }

    @Test
    void criar_comSessaoJaComEvolucao_deveRetornar409() throws Exception {
        when(service.criar(any())).thenThrow(new ConflictException("Sessão já possui evolução registrada: 1"));

        mvc.perform(post("/evolucoes-sessao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(requestDTO())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Sessão já possui evolução registrada: 1"));
    }

    @Test
    void buscarPorId_quandoExistente_deveRetornar200() throws Exception {
        when(service.buscarPorId(1L)).thenReturn(responseDTO());

        mvc.perform(get("/evolucoes-sessao/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.exerciciosRealizados").value("Reformer, Cadillac"));
    }

    @Test
    void buscarPorId_quandoNaoExistente_deveRetornar404() throws Exception {
        when(service.buscarPorId(99L)).thenThrow(new ResourceNotFoundException("Evolução não encontrada: 99"));

        mvc.perform(get("/evolucoes-sessao/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Evolução não encontrada: 99"));
    }

    @Test
    void buscarPorSessao_quandoExistente_deveRetornar200() throws Exception {
        when(service.buscarPorSessao(1L)).thenReturn(responseDTO());

        mvc.perform(get("/evolucoes-sessao/sessao/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sessaoId").value(1))
                .andExpect(jsonPath("$.dorAntes").value(5))
                .andExpect(jsonPath("$.profissionalNome").value("Paula Mendes"))
                .andExpect(jsonPath("$.profissionalNumeroRegistro").value("350544-F"));
    }

    @Test
    void buscarPorSessao_comSessaoSemEvolucao_deveRetornar404() throws Exception {
        when(service.buscarPorSessao(99L))
                .thenThrow(new ResourceNotFoundException("Evolução não encontrada para a sessão: 99"));

        mvc.perform(get("/evolucoes-sessao/sessao/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Evolução não encontrada para a sessão: 99"));
    }

    @Test
    void listarPorPaciente_quandoExistemEvolucoes_deveRetornar200() throws Exception {
        var anterior = new EvolucaoSessaoResponseDTO(
                2L,
                2L,
                null,
                null,
                null,
                LocalDateTime.of(2026, 4, 20, 9, 0),
                "Mat Pilates",
                null,
                null,
                7,
                4,
                null,
                "Relatou cansaço",
                null,
                null,
                null,
                LocalDateTime.of(2026, 4, 20, 9, 0),
                null,
                "admin@carlessopilates.com",
                null,
                null);
        when(service.listarPorPaciente(1L)).thenReturn(List.of(responseDTO(), anterior));

        mvc.perform(get("/evolucoes-sessao/paciente/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].sessaoId").value(1))
                .andExpect(jsonPath("$[0].exerciciosRealizados").value("Reformer, Cadillac"))
                .andExpect(jsonPath("$[0].profissionalId").value(7))
                .andExpect(jsonPath("$[0].profissionalNome").value("Paula Mendes"))
                .andExpect(jsonPath("$[0].profissionalNumeroRegistro").value("350544-F"))
                .andExpect(jsonPath("$[1].sessaoId").value(2))
                .andExpect(jsonPath("$[1].profissionalId").isEmpty())
                .andExpect(jsonPath("$[1].profissionalNumeroRegistro").isEmpty());
    }

    @Test
    void listarPorPaciente_semEvolucoes_deveRetornar200ComListaVazia() throws Exception {
        when(service.listarPorPaciente(1L)).thenReturn(List.of());

        mvc.perform(get("/evolucoes-sessao/paciente/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void listarPorPaciente_comPacienteInexistente_deveRetornar404() throws Exception {
        when(service.listarPorPaciente(99L)).thenThrow(new ResourceNotFoundException("Paciente não encontrado: 99"));

        mvc.perform(get("/evolucoes-sessao/paciente/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Paciente não encontrado: 99"));
    }

    @Test
    void atualizar_deveRetornar200ComDadosAtualizados() throws Exception {
        var updated = new EvolucaoSessaoResponseDTO(
                1L,
                1L,
                7L,
                "Paula Mendes",
                "350544-F",
                LocalDateTime.of(2026, 5, 10, 10, 30),
                "Reformer, Chair",
                "Reformer",
                "Mola 3",
                3,
                1,
                null,
                "Melhorou muito",
                null,
                "Manter exercícios",
                null,
                LocalDateTime.of(2026, 5, 10, 10, 30),
                LocalDateTime.of(2026, 5, 10, 11, 0),
                "admin@carlessopilates.com",
                "admin@carlessopilates.com",
                null);
        when(service.atualizar(eq(1L), any())).thenReturn(updated);

        var dto = new EvolucaoSessaoUpdateDTO();
        dto.setExerciciosRealizados("Reformer, Chair");

        mvc.perform(put("/evolucoes-sessao/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exerciciosRealizados").value("Reformer, Chair"))
                .andExpect(jsonPath("$.cargasMolas").value("Mola 3"))
                .andExpect(jsonPath("$.dorAntes").value(3))
                .andExpect(jsonPath("$.dataAtualizacao").isNotEmpty());
    }

    @Test
    void atualizar_comDorForaDaEscala_deveRetornar400() throws Exception {
        var dto = new EvolucaoSessaoUpdateDTO();
        dto.setDorAntes(-1);

        mvc.perform(put("/evolucoes-sessao/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void atualizar_comEvolucaoInexistente_deveRetornar404() throws Exception {
        when(service.atualizar(eq(99L), any())).thenThrow(new ResourceNotFoundException("Evolução não encontrada: 99"));

        var dto = new EvolucaoSessaoUpdateDTO();
        dto.setExerciciosRealizados("Novo exercício");

        mvc.perform(put("/evolucoes-sessao/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Evolução não encontrada: 99"));
    }

    /** JSON bruto: montar o DTO em Java não distingue o campo ausente do {@code null}. */
    @Test
    void atualizar_distingueCampoAusenteDeNuloNoCorpo() throws Exception {
        when(service.atualizar(eq(1L), any())).thenReturn(responseDTO());

        mvc.perform(
                        put("/evolucoes-sessao/1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataHoraRegistro": null, "dorAntes": null, "relatosQueixasPaciente": null,
                                 "respostaPaciente": "  ", "intercorrencias": "Cãibra", "version": 3}
                                """))
                .andExpect(status().isOk());

        ArgumentCaptor<EvolucaoSessaoUpdateDTO> dto = ArgumentCaptor.forClass(EvolucaoSessaoUpdateDTO.class);
        verify(service).atualizar(eq(1L), dto.capture());
        assertThat(dto.getValue().getVersion()).isEqualTo(3L);

        EvolucaoSessao evolucao = evolucaoPreenchida();
        dto.getValue().aplicarEm(evolucao);

        assertThat(evolucao.getDorAntes()).isNull();
        assertThat(evolucao.getRelatosQueixasPaciente()).isNull();
        assertThat(evolucao.getRespostaPaciente()).isNull();
        assertThat(evolucao.getIntercorrencias()).isEqualTo("Cãibra");
        assertThat(evolucao.getDataHoraRegistro()).isEqualTo(LocalDateTime.of(2026, 5, 10, 10, 30));
        assertThat(evolucao.getDorDepois()).isEqualTo(2);
        assertThat(evolucao.getExerciciosRealizados()).isEqualTo("exercícios");
        assertThat(evolucao.getEquipamentosUtilizados()).isEqualTo("equipamentos");
        assertThat(evolucao.getCargasMolas()).isEqualTo("cargas");
        assertThat(evolucao.getOrientacoes()).isEqualTo("orientações");
        assertThat(evolucao.getObservacoesFisioterapeuta()).isEqualTo("observações");
    }

    @Test
    void atualizar_todosOsOpcionaisNulos_apagaTodos() throws Exception {
        EvolucaoSessao evolucao = evolucaoPreenchida();
        mapper.readValue(
                        """
                        {"exerciciosRealizados": null, "equipamentosUtilizados": null, "cargasMolas": null,
                         "dorAntes": null, "dorDepois": null, "relatosQueixasPaciente": null,
                         "respostaPaciente": null, "intercorrencias": null, "orientacoes": null,
                         "observacoesFisioterapeuta": null}
                        """,
                        EvolucaoSessaoUpdateDTO.class)
                .aplicarEm(evolucao);

        assertThat(evolucao)
                .extracting(
                        EvolucaoSessao::getExerciciosRealizados,
                        EvolucaoSessao::getEquipamentosUtilizados,
                        EvolucaoSessao::getCargasMolas,
                        EvolucaoSessao::getDorAntes,
                        EvolucaoSessao::getDorDepois,
                        EvolucaoSessao::getRelatosQueixasPaciente,
                        EvolucaoSessao::getRespostaPaciente,
                        EvolucaoSessao::getIntercorrencias,
                        EvolucaoSessao::getOrientacoes,
                        EvolucaoSessao::getObservacoesFisioterapeuta)
                .containsOnlyNulls();
    }

    private EvolucaoSessao evolucaoPreenchida() {
        EvolucaoSessao evolucao = new EvolucaoSessao();
        evolucao.setDataHoraRegistro(LocalDateTime.of(2026, 5, 10, 10, 30));
        evolucao.setExerciciosRealizados("exercícios");
        evolucao.setEquipamentosUtilizados("equipamentos");
        evolucao.setCargasMolas("cargas");
        evolucao.setDorAntes(5);
        evolucao.setDorDepois(2);
        evolucao.setRelatosQueixasPaciente("relatos");
        evolucao.setRespostaPaciente("resposta");
        evolucao.setIntercorrencias("intercorrências");
        evolucao.setOrientacoes("orientações");
        evolucao.setObservacoesFisioterapeuta("observações");
        return evolucao;
    }
}
