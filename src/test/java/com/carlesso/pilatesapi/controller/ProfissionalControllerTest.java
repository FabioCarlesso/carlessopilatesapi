package com.carlesso.pilatesapi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carlesso.pilatesapi.dto.PagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.PeriodoDTO;
import com.carlesso.pilatesapi.dto.ProfissionalPagamentoAulaDTO;
import com.carlesso.pilatesapi.dto.ProfissionalPagamentoRelatorioDTO;
import com.carlesso.pilatesapi.dto.ProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.ProfissionalResponseDTO;
import com.carlesso.pilatesapi.dto.ProfissionalResumoDTO;
import com.carlesso.pilatesapi.dto.ProfissionalUpdateDTO;
import com.carlesso.pilatesapi.dto.ResumoFinanceiroDTO;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.ProfissionalService;
import com.carlesso.pilatesapi.service.RelatorioPagamentoExporterService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import tools.jackson.databind.node.ObjectNode;

@WebMvcTest(ProfissionalController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProfissionalControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ProfissionalService service;

    @MockitoBean
    private RelatorioPagamentoExporterService exporter;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Autowired
    private ObjectMapper mapper;

    private ProfissionalResponseDTO response() {
        return new ProfissionalResponseDTO(
                1L,
                "Paula Mendes",
                "paula@email.com",
                "12345678900",
                "11999999999",
                TipoContrato.PJ,
                new BigDecimal("45.00"),
                LocalDate.of(2024, 1, 15),
                true,
                "350544-F",
                null);
    }

    private ProfissionalRequestDTO request(String numeroRegistro) {
        return new ProfissionalRequestDTO(
                "Paula Mendes",
                "paula@email.com",
                "12345678900",
                "11999999999",
                TipoContrato.PJ,
                new BigDecimal("45.00"),
                LocalDate.of(2024, 1, 15),
                numeroRegistro);
    }

    @Test
    void cadastrar_deveRetornar201() throws Exception {
        var request = request("350544-F");
        when(service.cadastrar(any())).thenReturn(response());

        mvc.perform(post("/profissionais")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.nome").value("Paula Mendes"))
                .andExpect(jsonPath("$.tipoContrato").value("PJ"))
                .andExpect(jsonPath("$.numeroRegistro").value("350544-F"));
    }

    @Test
    void cadastrar_semNumeroRegistro_deveRetornar400ComDetailDoCrefito() throws Exception {
        when(service.cadastrar(any()))
                .thenThrow(new IllegalArgumentException("Número de registro no CREFITO é obrigatório"));

        mvc.perform(post("/profissionais")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request(null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Número de registro no CREFITO é obrigatório"));
    }

    @Test
    void atualizar_ativoSemNumeroRegistro_deveRetornar400ComDetailDoCrefito() throws Exception {
        when(service.atualizar(eq(1L), any()))
                .thenThrow(new IllegalArgumentException("Número de registro no CREFITO é obrigatório"));

        mvc.perform(put("/profissionais/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                new ProfissionalUpdateDTO(null, null, null, null, null, null, " ", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Número de registro no CREFITO é obrigatório"));
    }

    @Test
    void cadastrar_corForaDoFormato_deveRetornar400() throws Exception {
        for (String cor : List.of("rosa", "#FFF", "#GGGGGG", "E91E63", "#E91E630")) {
            var corpo = mapper.valueToTree(request("350544-F"));
            ((ObjectNode) corpo).put("cor", cor);
            mvc.perform(post("/profissionais")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(corpo.toString()))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void atualizar_corForaDoFormato_deveRetornar400_eVaziaPassa() throws Exception {
        mvc.perform(put("/profissionais/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cor\":\"azul\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);

        when(service.atualizar(eq(1L), any())).thenReturn(response());
        mvc.perform(put("/profissionais/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cor\":\"\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void ativar_semNumeroRegistro_deveRetornar422() throws Exception {
        doThrow(new BusinessException("Número de registro no CREFITO é obrigatório"))
                .when(service)
                .ativar(1L);

        mvc.perform(patch("/profissionais/1/ativar"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Número de registro no CREFITO é obrigatório"));
    }

    @Test
    void cadastrar_numeroRegistroAcimaDoLimite_deveRetornar400() throws Exception {
        var request = request("X".repeat(31));

        mvc.perform(post("/profissionais")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());

        verify(service, never()).cadastrar(any());
    }

    @Test
    void cadastrar_emailDuplicado_deveRetornar409() throws Exception {
        var request = request("350544-F");
        when(service.cadastrar(any())).thenThrow(new ConflictException("E-mail já cadastrado: paula@email.com"));

        mvc.perform(post("/profissionais")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("E-mail já cadastrado: paula@email.com"));
    }

    @Test
    void listar_deveRetornar200() throws Exception {
        when(service.listar(any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response()), PageRequest.of(0, 10), 1));

        mvc.perform(get("/profissionais"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].tipoContrato").value("PJ"))
                .andExpect(jsonPath("$.page.totalElements").value(1));
    }

    @Test
    void listar_comFiltros_deveRepassarParametrosParaService() throws Exception {
        when(service.listar(any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response()), PageRequest.of(0, 10), 1));

        mvc.perform(get("/profissionais")
                        .param("nome", "paula")
                        .param("email", "email.com")
                        .param("tipoContrato", "PJ")
                        .param("percentualPagamentoAula", "45.00")
                        .param("ativo", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].nome").value("Paula Mendes"));

        verify(service)
                .listar(
                        eq("paula"),
                        eq("email.com"),
                        eq(TipoContrato.PJ),
                        eq(new BigDecimal("45.00")),
                        eq(false),
                        any());
    }

    @Test
    void buscar_quandoExistente_deveRetornar200() throws Exception {
        when(service.buscarPorId(1L)).thenReturn(response());

        mvc.perform(get("/profissionais/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.cpf").value("12345678900"));
    }

    @Test
    void buscar_quandoNaoExistente_deveRetornar404() throws Exception {
        when(service.buscarPorId(eq(99L))).thenThrow(new ResourceNotFoundException("Profissional não encontrado: 99"));

        mvc.perform(get("/profissionais/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Profissional não encontrado: 99"));
    }

    @Test
    void atualizar_deveRetornar200() throws Exception {
        var update = new ProfissionalUpdateDTO("Novo Nome", null, null, null, null, null, "123456-TO", null);
        when(service.atualizar(eq(1L), any()))
                .thenReturn(new ProfissionalResponseDTO(
                        1L,
                        "Novo Nome",
                        "paula@email.com",
                        "12345678900",
                        "11999999999",
                        TipoContrato.PJ,
                        new BigDecimal("45.00"),
                        LocalDate.of(2024, 1, 15),
                        true,
                        "123456-TO",
                        null));

        mvc.perform(put("/profissionais/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(update)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Novo Nome"))
                .andExpect(jsonPath("$.numeroRegistro").value("123456-TO"));
    }

    @Test
    void atualizar_numeroRegistroAcimaDoLimite_deveRetornar400() throws Exception {
        var update = new ProfissionalUpdateDTO(null, null, null, null, null, null, "X".repeat(31), null);

        mvc.perform(put("/profissionais/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(update)))
                .andExpect(status().isBadRequest());

        verify(service, never()).atualizar(any(), any());
    }

    @Test
    void atualizar_quandoNaoExistente_deveRetornar404() throws Exception {
        when(service.atualizar(eq(99L), any()))
                .thenThrow(new ResourceNotFoundException("Profissional não encontrado: 99"));

        mvc.perform(put("/profissionais/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                new ProfissionalUpdateDTO("Nome", null, null, null, null, null, null, null))))
                .andExpect(status().isNotFound());
    }

    @Test
    void ativar_deveRetornar204SemCorpo() throws Exception {
        doNothing().when(service).ativar(1L);

        mvc.perform(patch("/profissionais/1/ativar"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void ativar_quandoNaoExistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Profissional não encontrado: 99"))
                .when(service)
                .ativar(99L);

        mvc.perform(patch("/profissionais/99/ativar")).andExpect(status().isNotFound());
    }

    @Test
    void inativar_deveRetornar204SemCorpo() throws Exception {
        doNothing().when(service).inativar(1L);

        mvc.perform(patch("/profissionais/1/inativar"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void inativar_quandoNaoExistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Profissional não encontrado: 99"))
                .when(service)
                .inativar(99L);

        mvc.perform(patch("/profissionais/99/inativar")).andExpect(status().isNotFound());
    }

    private ProfissionalPagamentoRelatorioDTO relatorio() {
        var profissional = new ProfissionalResumoDTO(
                1L, "Paula Mendes", "12345678900", TipoContrato.PJ, new BigDecimal("45.00"), "350544-F");
        var periodo = new PeriodoDTO(LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28));
        var resumo = new ResumoFinanceiroDTO(2L, 1L, new BigDecimal("200.00"), new BigDecimal("22.50"));
        var pagamento = new PagamentoResumoDTO(
                5L, new BigDecimal("200.00"), 8L, 2L, new BigDecimal("25.00"), new BigDecimal("22.50"));
        var aula = new ProfissionalPagamentoAulaDTO(
                10L,
                LocalDate.of(2025, 2, 3),
                2L,
                "Ana",
                5L,
                new BigDecimal("200.00"),
                8L,
                new BigDecimal("25.00"),
                new BigDecimal("45.00"),
                new BigDecimal("11.25"));
        return new ProfissionalPagamentoRelatorioDTO(
                profissional, periodo, resumo, List.of(pagamento), List.of(aula), LocalDateTime.of(2025, 3, 1, 10, 0));
    }

    @Test
    void gerarRelatorioPagamento_deveRetornar200() throws Exception {
        when(service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(relatorio());

        mvc.perform(get("/profissionais/1/relatorio-pagamento")
                        .param("inicio", "2025-02-01")
                        .param("fim", "2025-02-28"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profissional.id").value(1))
                .andExpect(jsonPath("$.profissional.nome").value("Paula Mendes"))
                .andExpect(jsonPath("$.profissional.tipoContrato").value("PJ"))
                .andExpect(jsonPath("$.profissional.numeroRegistro").value("350544-F"))
                .andExpect(jsonPath("$.periodo.inicio").value("2025-02-01"))
                .andExpect(jsonPath("$.periodo.fim").value("2025-02-28"))
                .andExpect(jsonPath("$.resumo.totalAulas").value(2))
                .andExpect(jsonPath("$.resumo.quantidadePagamentos").value(1))
                .andExpect(jsonPath("$.resumo.totalProfissional").value(22.50))
                .andExpect(jsonPath("$.resumo.totalPagamentosBruto").value(200.00))
                .andExpect(jsonPath("$.pagamentos[0].pagamentoId").value(5))
                .andExpect(jsonPath("$.aulas[0].aulaId").value(10))
                .andExpect(jsonPath("$.geradoEm").exists());
    }

    @Test
    void gerarRelatorioPagamento_periodoInvalido_deveRetornar400() throws Exception {
        when(service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 3, 1), LocalDate.of(2025, 2, 28)))
                .thenThrow(new IllegalArgumentException("Período inicial não pode ser maior que o período final"));

        mvc.perform(get("/profissionais/1/relatorio-pagamento")
                        .param("inicio", "2025-03-01")
                        .param("fim", "2025-02-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void exportarRelatorioPagamentoPdf_deveRetornar200ComContentDisposition() throws Exception {
        byte[] pdfBytes = "PDF-FAKE".getBytes();
        when(service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(relatorio());
        when(exporter.exportarPdf(any())).thenReturn(pdfBytes);

        mvc.perform(get("/profissionais/1/relatorio-pagamento/pdf")
                        .param("inicio", "2025-02-01")
                        .param("fim", "2025-02-28"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PDF_VALUE))
                .andExpect(
                        header().string(
                                        "Content-Disposition",
                                        "attachment; filename=\"relatorio-pagamento-profissional-1-2025-02-01-2025-02-28.pdf\""))
                .andExpect(content().bytes(pdfBytes));
    }

    @Test
    void exportarRelatorioPagamentoXlsx_deveRetornar200ComContentDisposition() throws Exception {
        byte[] xlsxBytes = "XLSX-FAKE".getBytes();
        when(service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(relatorio());
        when(exporter.exportarXlsx(any())).thenReturn(xlsxBytes);

        mvc.perform(get("/profissionais/1/relatorio-pagamento/xlsx")
                        .param("inicio", "2025-02-01")
                        .param("fim", "2025-02-28"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                                "Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(
                        header().string(
                                        "Content-Disposition",
                                        "attachment; filename=\"relatorio-pagamento-profissional-1-2025-02-01-2025-02-28.xlsx\""))
                .andExpect(content().bytes(xlsxBytes));
    }

    @Test
    void exportarRelatorioPagamentoPdf_periodoInvalido_deveRetornar400() throws Exception {
        when(service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 3, 1), LocalDate.of(2025, 2, 28)))
                .thenThrow(new IllegalArgumentException("Período inicial não pode ser maior que o período final"));

        mvc.perform(get("/profissionais/1/relatorio-pagamento/pdf")
                        .param("inicio", "2025-03-01")
                        .param("fim", "2025-02-28"))
                .andExpect(status().isBadRequest());
    }
}
