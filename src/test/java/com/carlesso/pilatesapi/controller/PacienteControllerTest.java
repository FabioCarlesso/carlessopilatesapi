package com.carlesso.pilatesapi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carlesso.pilatesapi.dto.EnderecoDTO;
import com.carlesso.pilatesapi.dto.PacienteRequestDTO;
import com.carlesso.pilatesapi.dto.PacienteResponseDTO;
import com.carlesso.pilatesapi.dto.PacienteUpdateDTO;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.exception.TipoProblema;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.PacienteService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(PacienteController.class)
@AutoConfigureMockMvc(addFilters = false)
class PacienteControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PacienteService service;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Autowired
    private ObjectMapper mapper;

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private PacienteResponseDTO responseDTO() {
        return new PacienteResponseDTO(
                1L,
                "Maria Souza",
                "maria@email.com",
                "12345678900",
                "11912345678",
                LocalDate.of(1990, 5, 20),
                new EnderecoDTO("Rua das Flores", "42", "Centro", "São Paulo", "SP", "01001000", null),
                true,
                null,
                false,
                null,
                null,
                null,
                null,
                null);
    }

    private PacienteRequestDTO requestDTO() {
        return new PacienteRequestDTO(
                "Maria Souza",
                "maria@email.com",
                "12345678900",
                "11912345678",
                LocalDate.of(1990, 5, 20),
                new EnderecoDTO("Rua das Flores", "42", "Centro", "São Paulo", "SP", "01001000", null),
                null,
                null,
                null);
    }

    // -------------------------------------------------------------------------
    // POST /pacientes
    // -------------------------------------------------------------------------

    @Test
    void cadastrar_comDadosValidos_deveRetornar201ComHeaderLocation() throws Exception {
        when(service.cadastrar(any())).thenReturn(responseDTO());

        mvc.perform(post("/pacientes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(requestDTO())))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.nome").value("Maria Souza"))
                .andExpect(jsonPath("$.email").value("maria@email.com"))
                .andExpect(jsonPath("$.ativo").value(true));
    }

    @Test
    void cadastrar_semNome_deveRetornar400() throws Exception {
        var dto = new PacienteRequestDTO(null, "maria@email.com", "12345678900", null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cadastrar_semCpfEsemEmail_deveCadastrar() throws Exception {
        when(service.cadastrar(any())).thenReturn(responseDTO());
        var dto = new PacienteRequestDTO("Maria", null, null, null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isCreated());
    }

    @Test
    void cadastrar_emailInvalido_deveRetornar400() throws Exception {
        var dto = new PacienteRequestDTO("Maria", "nao-e-email", "12345678900", null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cadastrar_bodyVazio_deveRetornar400() throws Exception {
        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cadastrar_semNome_deveRetornar400ComDetalheDoCampo() throws Exception {
        var dto = new PacienteRequestDTO(null, "maria@email.com", null, null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value(TipoProblema.VALIDACAO.uri().toString()))
                .andExpect(jsonPath("$.title").value("Dados inválidos"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Dados inválidos"))
                .andExpect(jsonPath("$.instance").value("/pacientes"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.campos[?(@.campo == 'nome')].mensagem").isNotEmpty());
    }

    @Test
    void cadastrar_emailInvalido_deveRetornar400ComDetalheDoCampo() throws Exception {
        var dto = new PacienteRequestDTO("Maria", "nao-e-email", null, null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Dados inválidos"))
                .andExpect(jsonPath("$.campos[?(@.campo == 'email')].mensagem").isNotEmpty());
    }

    @Test
    void cadastrar_jsonMalformado_deveRetornar400ComMensagemNeutra() throws Exception {
        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content("{\"nome\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Corpo da requisição inválido ou malformado"));
    }

    @Test
    void buscar_idNaoNumerico_deveRetornar400() throws Exception {
        mvc.perform(get("/pacientes/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void metodoNaoSuportado_deveRetornar405ComHeaderAllow() throws Exception {
        mvc.perform(delete("/pacientes/1"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void cadastrar_erroInesperado_deveRetornar500SemVazarDetalhes() throws Exception {
        when(service.cadastrar(any())).thenThrow(new RuntimeException("falha interna do banco"));
        var dto = new PacienteRequestDTO("Maria", "maria@email.com", null, null, null, null, null, null, null);

        mvc.perform(post("/pacientes").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(dto)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Erro interno do servidor"));
    }

    // -------------------------------------------------------------------------
    // GET /pacientes
    // -------------------------------------------------------------------------

    @Test
    void listar_deveRetornar200ComPaginaDeResultados() throws Exception {
        var page = new PageImpl<>(List.of(responseDTO()), PageRequest.of(0, 10), 1);
        when(service.listar(any(), any(), any(), any(), any(), any(), any())).thenReturn(page);

        mvc.perform(get("/pacientes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].nome").value("Maria Souza"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void listar_semPacientes_deveRetornar200ComPaginaVazia() throws Exception {
        when(service.listar(any(), any(), any(), any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/pacientes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0))
                .andExpect(jsonPath("$.content").isEmpty());
    }

    @Test
    void listar_comFiltros_deveEncaminharParametrosParaService() throws Exception {
        var page = new PageImpl<>(List.of(responseDTO()), PageRequest.of(0, 10), 1);
        when(service.listar(any(), any(), any(), any(), any(), any(), any())).thenReturn(page);

        mvc.perform(get("/pacientes")
                        .param("nome", "Maria")
                        .param("email", "maria@email.com")
                        .param("cpf", "123")
                        .param("telefone", "119")
                        .param("ativo", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].nome").value("Maria Souza"));

        verify(service).listar(eq("Maria"), eq("maria@email.com"), eq("123"), eq("119"), eq(false), any(), any());
    }

    // -------------------------------------------------------------------------
    // GET /pacientes/{id}
    // -------------------------------------------------------------------------

    @Test
    void buscar_quandoExistente_deveRetornar200ComDados() throws Exception {
        when(service.buscarPorId(1L)).thenReturn(responseDTO());

        mvc.perform(get("/pacientes/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.cpf").value("12345678900"));
    }

    @Test
    void buscar_quandoNaoExistente_deveRetornar404() throws Exception {
        when(service.buscarPorId(99L)).thenThrow(new ResourceNotFoundException("Paciente não encontrado: 99"));

        mvc.perform(get("/pacientes/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value(TipoProblema.NAO_ENCONTRADO.uri().toString()))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Paciente não encontrado: 99"));
    }

    // -------------------------------------------------------------------------
    // PUT /pacientes/{id}
    // -------------------------------------------------------------------------

    @Test
    void atualizar_deveRetornar200ComDadosAtualizados() throws Exception {
        var update = new PacienteUpdateDTO("Novo Nome", null, null, null, null, null, null, null, null);
        var updated = new PacienteResponseDTO(
                1L,
                "Novo Nome",
                "maria@email.com",
                "12345678900",
                "11912345678",
                LocalDate.of(1990, 5, 20),
                null,
                true,
                null,
                false,
                null,
                null,
                null,
                null,
                null);
        when(service.atualizar(eq(1L), any())).thenReturn(updated);

        mvc.perform(put("/pacientes/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Novo Nome"))
                .andExpect(jsonPath("$.email").value("maria@email.com"));
    }

    @Test
    void atualizar_quandoNaoExistente_deveRetornar404() throws Exception {
        when(service.atualizar(eq(99L), any())).thenThrow(new ResourceNotFoundException("Paciente não encontrado: 99"));

        mvc.perform(put("/pacientes/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                new PacienteUpdateDTO("Nome", null, null, null, null, null, null, null, null))))
                .andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------------------
    // PATCH /pacientes/{id}/inativar e /ativar
    // -------------------------------------------------------------------------

    @Test
    void inativar_deveRetornar204SemCorpo() throws Exception {
        doNothing().when(service).inativar(1L);

        mvc.perform(patch("/pacientes/1/inativar"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void inativar_quandoNaoExistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Paciente não encontrado: 99"))
                .when(service)
                .inativar(99L);

        mvc.perform(patch("/pacientes/99/inativar")).andExpect(status().isNotFound());
    }

    @Test
    void ativar_deveRetornar204SemCorpo() throws Exception {
        doNothing().when(service).ativar(1L);

        mvc.perform(patch("/pacientes/1/ativar"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void ativar_quandoNaoExistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Paciente não encontrado: 99"))
                .when(service)
                .ativar(99L);

        mvc.perform(patch("/pacientes/99/ativar")).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------------------
    // PATCH /pacientes/{id}/tomador (#229)
    // -------------------------------------------------------------------------

    @Test
    void vincularTomador_comId_deveRepassarAoServico() throws Exception {
        when(service.vincularTomador(1L, 3L)).thenReturn(responseDTO());

        mvc.perform(patch("/pacientes/1/tomador")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tomadorId\":3}"))
                .andExpect(status().isOk());
        verify(service).vincularTomador(1L, 3L);
    }

    @Test
    void vincularTomador_comNull_deveDesvincular() throws Exception {
        when(service.vincularTomador(1L, null)).thenReturn(responseDTO());

        mvc.perform(patch("/pacientes/1/tomador")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tomadorId\":null}"))
                .andExpect(status().isOk());
        verify(service).vincularTomador(1L, null);
    }

    @Test
    void vincularTomador_semOCampo_deveRetornar400() throws Exception {
        mvc.perform(patch("/pacientes/1/tomador")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    // -------------------------------------------------------------------------
    // PATCH /pacientes/{id}/profissional-padrao e filtro profissionalId (#245)
    // -------------------------------------------------------------------------

    @Test
    void definirProfissionalPadrao_comIdENull_repassaAoServico() throws Exception {
        when(service.definirProfissionalPadrao(eq(1L), any())).thenReturn(responseDTO());

        mvc.perform(patch("/pacientes/1/profissional-padrao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profissionalId\":7}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/pacientes/1/profissional-padrao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"profissionalId\":null}"))
                .andExpect(status().isOk());

        verify(service).definirProfissionalPadrao(1L, 7L);
        verify(service).definirProfissionalPadrao(1L, null);
    }

    @Test
    void definirProfissionalPadrao_semOCampo_deveRetornar400() throws Exception {
        mvc.perform(patch("/pacientes/1/profissional-padrao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listar_comProfissionalId_repassaOFiltro() throws Exception {
        when(service.listar(any(), any(), any(), any(), any(), eq(7L), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());

        mvc.perform(get("/pacientes").param("profissionalId", "7")).andExpect(status().isOk());

        verify(service).listar(any(), any(), any(), any(), any(), eq(7L), any());
    }
}
