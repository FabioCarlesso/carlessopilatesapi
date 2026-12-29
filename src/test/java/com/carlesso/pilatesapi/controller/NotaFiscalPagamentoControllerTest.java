package com.carlesso.pilatesapi.controller;

import static com.carlesso.pilatesapi.support.NotaFiscalFixture.campos;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.dados;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.json;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResponseDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPendenciaDTO;
import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import com.carlesso.pilatesapi.exception.CamposInvalidosException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.NotaFiscalPagamentoService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(NotaFiscalPagamentoController.class)
@AutoConfigureMockMvc(addFilters = false)
class NotaFiscalPagamentoControllerTest {

    private static final String ROTA = "/api/nfse/pagamentos";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NotaFiscalPagamentoService service;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void listar_repassaOsFiltros() throws Exception {
        when(service.listar("04/2026", SituacaoNotaFiscal.PENDENTE))
                .thenReturn(List.of(NotaFiscalPagamentoResumoDTO.from(nota())));

        mvc.perform(get(ROTA).param("mesPagamento", "04/2026").param("situacao", "PENDENTE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].pagamentoId").value(1))
                .andExpect(jsonPath("$[0].pendencias[0].campo").value("dados.valor"));
    }

    @Test
    void listar_semMesOuComSituacaoInvalida_deveRetornar400() throws Exception {
        mvc.perform(get(ROTA)).andExpect(status().isBadRequest());
        mvc.perform(get(ROTA).param("mesPagamento", "04/2026").param("situacao", "X"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void buscar_devolveANota() throws Exception {
        when(service.buscar(1L)).thenReturn(nota());

        mvc.perform(get(ROTA + "/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.situacao").value("PENDENTE"))
                .andExpect(jsonPath("$.dados.codigoTributacaoNacional").value("000000"))
                .andExpect(jsonPath("$.version").isEmpty());
    }

    @Test
    void rascunho_aceitaCampoInvalidoPeloLeiaute_masNaoMaiorQueAColuna() throws Exception {
        String rota = ROTA + "/1/rascunho";
        mvc.perform(put(rota)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dados", campos(Map.of("codigoNbs", "1"))))))
                .andExpect(status().isOk());

        mvc.perform(put(rota)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dados", campos(Map.of("codigoNbs", "1234567890"))))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[0].campo").value("dados.codigoNbs"));

        mvc.perform(put(rota).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[0].campo").value("dados"));
    }

    @Test
    void descartar_repassaAVersao() throws Exception {
        mvc.perform(delete(ROTA + "/1/rascunho").param("version", "2")).andExpect(status().isNoContent());
        verify(service).descartarRascunho(1L, 2L);
    }

    @Test
    void emitir_comPendencias_deveRetornar422ComTodosOsCampos() throws Exception {
        when(service.emitir(eq(1L), any()))
                .thenThrow(new CamposInvalidosException(
                        "Pendências",
                        List.of(
                                new CampoInvalido("numeroNota", "é obrigatório"),
                                new CampoInvalido("dados.valor", "é obrigatório"))));

        mvc.perform(post(ROTA + "/1/emitir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dados", campos(Map.of())))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("https://carlessopilates.com.br/problemas/business-rule"))
                .andExpect(jsonPath("$.campos.length()").value(2))
                .andExpect(jsonPath("$.campos[1].campo").value("dados.valor"));
    }

    @Test
    void emitir_notaJaEmitida_deveRetornar409() throws Exception {
        when(service.emitir(eq(1L), any())).thenThrow(new ConflictException("já emitida"));

        mvc.perform(post(ROTA + "/1/emitir")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("dados", campos(Map.of())))))
                .andExpect(status().isConflict());
    }

    @ParameterizedTest
    @CsvSource({"javascript:alert(1), 400", "https://exemplo.com/n.pdf, 200"})
    void corrigirEmissao_validaOLink(String link, int esperado) throws Exception {
        mvc.perform(put(ROTA + "/1/emissao")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "numeroNota", "1", "dataEmissao", "2026-04-15", "linkArquivo", link, "version", 0))))
                .andExpect(status().is(esperado));
    }

    private static NotaFiscalPagamentoResponseDTO nota() {
        return new NotaFiscalPagamentoResponseDTO(
                1L,
                2L,
                "Ana",
                LocalDate.of(2026, 4, 5),
                new BigDecimal("250.00"),
                SituacaoNotaFiscal.PENDENTE,
                dados(Map.of()),
                null,
                null,
                null,
                null,
                List.of(new NotaFiscalPendenciaDTO("dados.valor", "é obrigatório")),
                List.of(),
                null);
    }
}
