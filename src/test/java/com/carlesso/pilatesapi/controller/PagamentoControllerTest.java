package com.carlesso.pilatesapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.carlesso.pilatesapi.dto.ContatoCobrancaResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoCorrecaoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.service.ContatoCobrancaService;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.PagamentoCobrancaExporterService;
import com.carlesso.pilatesapi.service.PagamentoCorrecaoService;
import com.carlesso.pilatesapi.service.PagamentoExclusaoService;
import com.carlesso.pilatesapi.service.PagamentoService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(PagamentoController.class)
@AutoConfigureMockMvc(addFilters = false)
class PagamentoControllerTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    PagamentoService pagamentoService;

    @MockitoBean
    ContatoCobrancaService contatoCobrancaService;

    @MockitoBean
    PagamentoCobrancaExporterService pagamentoCobrancaExporterService;

    @MockitoBean
    PagamentoCorrecaoService pagamentoCorrecaoService;

    @MockitoBean
    PagamentoExclusaoService pagamentoExclusaoService;

    @MockitoBean
    JwtService jwtService;

    @MockitoBean
    CustomUserDetailsService customUserDetailsService;

    private PagamentoResponseDTO pagamentoPendente() {
        return new PagamentoResponseDTO(
                1L,
                1L,
                "Ana",
                1L,
                new BigDecimal("200.00"),
                StatusPagamento.PENDENTE,
                null,
                null,
                LocalDate.now().plusDays(10),
                LocalDate.now(),
                LocalDate.now().plusMonths(1).minusDays(1),
                8,
                new BigDecimal("25.00"),
                0,
                0);
    }

    private PagamentoResponseDTO pagamentoPago() {
        return new PagamentoResponseDTO(
                1L,
                1L,
                "Ana",
                1L,
                new BigDecimal("200.00"),
                StatusPagamento.PAGO,
                LocalDate.now(),
                FormaPagamento.PIX,
                LocalDate.now().plusDays(10),
                LocalDate.now(),
                LocalDate.now().plusMonths(1).minusDays(1),
                8,
                new BigDecimal("25.00"),
                2,
                1);
    }

    @Test
    void criar_retorna201() throws Exception {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pagamentoService.criar(any())).thenReturn(pagamentoPendente());

        mockMvc.perform(post("/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDENTE"));
    }

    @Test
    void criar_semPacienteId_retorna400() throws Exception {
        var dto = new PagamentoRequestDTO(
                null, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        mockMvc.perform(post("/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criar_pacienteInativo_retorna422() throws Exception {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pagamentoService.criar(any()))
                .thenThrow(new BusinessException("Paciente inativo não pode receber novas cobranças"));

        mockMvc.perform(post("/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void criar_pagamentoDuplicado_retorna409() throws Exception {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("200.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pagamentoService.criar(any()))
                .thenThrow(new ConflictException("Já existe um pagamento para este plano no período"));

        mockMvc.perform(post("/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void criar_valorMenorQuePlano_retorna400() throws Exception {
        var dto = new PagamentoRequestDTO(
                1L, 1L, new BigDecimal("100.00"), LocalDate.now().plusDays(10), LocalDate.now());

        when(pagamentoService.criar(any())).thenThrow(new IllegalArgumentException("menor que o valor do plano"));

        mockMvc.perform(post("/pagamentos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void criar_aulasPacoteZero_retorna400SemChamarOServico() throws Exception {
        mockMvc.perform(
                        post("/pagamentos")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"pacienteId":1,"planoId":1,"dataVencimento":"2026-03-12",
                                 "periodoInicio":"2026-03-02","aulasPacote":0}"""))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(pagamentoService);
    }

    @Test
    void criar_semValor_repassaNuloParaOServicoCalcularOProporcional() throws Exception {
        when(pagamentoService.criar(any())).thenReturn(pagamentoPendente());

        mockMvc.perform(
                        post("/pagamentos")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"pacienteId":1,"planoId":1,"dataVencimento":"2026-03-12",
                                 "periodoInicio":"2026-03-02","aulasPacote":5}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.valorPorAula").value(25.00));
        verify(pagamentoService)
                .criar(eq(
                        new PagamentoRequestDTO(1L, 1L, null, LocalDate.of(2026, 3, 12), LocalDate.of(2026, 3, 2), 5)));
    }

    @Test
    void ajustarPacote_retorna200() throws Exception {
        when(pagamentoService.ajustarPacote(eq(1L), any())).thenReturn(pagamentoPendente());

        mockMvc.perform(patch("/pagamentos/1/pacote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aulasPacote\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aulasPacote").value(8));
        verify(pagamentoService).ajustarPacote(1L, new PagamentoPacoteRequestDTO(5, null));
    }

    @Test
    void ajustarPacote_semAulasPacote_retorna400() throws Exception {
        mockMvc.perform(patch("/pagamentos/1/pacote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valor\":100.00}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(pagamentoService);
    }

    @Test
    void ajustarPacote_pagamentoPago_retorna409() throws Exception {
        when(pagamentoService.ajustarPacote(eq(1L), any())).thenThrow(new ConflictException("Pagamento já confirmado"));

        mockMvc.perform(patch("/pagamentos/1/pacote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aulasPacote\":5}"))
                .andExpect(status().isConflict());
    }

    @Test
    void ajustarPacote_naoEhAMaisRecente_retorna422() throws Exception {
        when(pagamentoService.ajustarPacote(eq(1L), any()))
                .thenThrow(new BusinessException("Só a cobrança mais recente do plano pode ter o pacote ajustado"));

        mockMvc.perform(patch("/pagamentos/1/pacote")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aulasPacote\":5}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void buscar_encontrado_retorna200() throws Exception {
        when(pagamentoService.buscarPorId(1L)).thenReturn(pagamentoPendente());

        mockMvc.perform(get("/pagamentos/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valor").value(200.00));
    }

    @Test
    void buscar_naoEncontrado_retorna404() throws Exception {
        when(pagamentoService.buscarPorId(99L))
                .thenThrow(new ResourceNotFoundException("Pagamento não encontrado: 99"));

        mockMvc.perform(get("/pagamentos/99")).andExpect(status().isNotFound());
    }

    @Test
    void listarPorPaciente_retorna200() throws Exception {
        when(pagamentoService.listarPorPaciente(eq(1L), any()))
                .thenReturn(new PageImpl<>(List.of(pagamentoPendente())));

        mockMvc.perform(get("/pagamentos/paciente/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void pagar_retorna200ComStatusPago() throws Exception {
        when(pagamentoService.pagar(eq(1L), isNull(), isNull())).thenReturn(pagamentoPago());

        mockMvc.perform(patch("/pagamentos/1/pagar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAGO"));

        verify(pagamentoService).pagar(1L, null, null);
    }

    @Test
    void pagar_comDataPagamentoNoBody_repassaDataParaService() throws Exception {
        LocalDate dataPagamento = LocalDate.of(2025, 2, 10);
        when(pagamentoService.pagar(eq(1L), eq(dataPagamento), isNull())).thenReturn(pagamentoPago());

        mockMvc.perform(
                        patch("/pagamentos/1/pagar")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataPagamento":"2025-02-10"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAGO"));

        verify(pagamentoService).pagar(1L, dataPagamento, null);
    }

    @Test
    void pagar_comFormaPagamento_repassaFormaEDevolveNaResposta() throws Exception {
        LocalDate dataPagamento = LocalDate.of(2025, 2, 10);
        when(pagamentoService.pagar(1L, dataPagamento, FormaPagamento.PIX)).thenReturn(pagamentoPago());

        mockMvc.perform(
                        patch("/pagamentos/1/pagar")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataPagamento":"2025-02-10","formaPagamento":"PIX"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formaPagamento").value("PIX"));

        verify(pagamentoService).pagar(1L, dataPagamento, FormaPagamento.PIX);
    }

    @Test
    void pagar_semFormaPagamento_respondeComCampoNulo() throws Exception {
        // Contrato do cliente atual (FE #21): só `dataPagamento` no corpo. Tem que continuar 200, com a forma nula.
        when(pagamentoService.pagar(1L, LocalDate.of(2025, 2, 10), null)).thenReturn(pagamentoPendente());

        mockMvc.perform(
                        patch("/pagamentos/1/pagar")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataPagamento":"2025-02-10"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.formaPagamento").value(nullValue()));
    }

    @Test
    void pagar_formaPagamentoForaDoEnum_retorna400ProblemDetail() throws Exception {
        mockMvc.perform(
                        patch("/pagamentos/1/pagar")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataPagamento":"2025-02-10","formaPagamento":"BOLETO"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Corpo da requisição inválido ou malformado"));

        verifyNoInteractions(pagamentoService);
    }

    @Test
    void listar_formaPagamentoInvalida_retorna400() throws Exception {
        mockMvc.perform(get("/pagamentos").param("formaPagamento", "BOLETO"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").exists());

        verifyNoInteractions(pagamentoService);
    }

    @Test
    void pagar_jaConfirmado_retorna409() throws Exception {
        when(pagamentoService.pagar(eq(1L), isNull(), isNull()))
                .thenThrow(new ConflictException("Pagamento já foi confirmado"));

        mockMvc.perform(patch("/pagamentos/1/pagar"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void listar_semParametros_usaOrdenacaoPadraoPorVencimento() throws Exception {
        when(pagamentoService.listar(isNull(), isNull(), isNull(), isNull(), isNull(), any()))
                .thenReturn(new PageImpl<>(List.of(pagamentoPendente()), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/pagamentos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].pacienteNome").value("Ana"))
                .andExpect(jsonPath("$.page.totalElements").value(1));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pagamentoService).listar(isNull(), isNull(), isNull(), isNull(), isNull(), captor.capture());
        assertSort(captor.getValue(), Sort.by("dataVencimento"));
    }

    @Test
    void listar_comFiltros_repassaStatusRepetidosEDatas() throws Exception {
        when(pagamentoService.listar(any(), any(), any(), any(), any(), any())).thenReturn(new PageImpl<>(List.of()));

        mockMvc.perform(get("/pagamentos")
                        .param("status", "PENDENTE", "VENCIDO")
                        .param("vencimentoDe", "2026-01-01")
                        .param("vencimentoAte", "2026-01-31")
                        .param("pacienteId", "7")
                        .param("formaPagamento", "DINHEIRO")
                        .param("page", "1")
                        .param("size", "20")
                        .param("sort", "valor,desc"))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pagamentoService)
                .listar(
                        eq(List.of(StatusPagamento.PENDENTE, StatusPagamento.VENCIDO)),
                        eq(LocalDate.of(2026, 1, 1)),
                        eq(LocalDate.of(2026, 1, 31)),
                        eq(7L),
                        eq(FormaPagamento.DINHEIRO),
                        captor.capture());
        assertSort(captor.getValue(), Sort.by(Sort.Direction.DESC, "valor"));
    }

    @Test
    void listar_statusInvalido_retorna400() throws Exception {
        mockMvc.perform(get("/pagamentos").param("status", "ATRASADO"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void listar_faixaInvertida_retorna400() throws Exception {
        when(pagamentoService.listar(any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("vencimentoDe não pode ser posterior a vencimentoAte"));

        mockMvc.perform(get("/pagamentos").param("vencimentoDe", "2026-02-01").param("vencimentoAte", "2026-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("vencimentoDe não pode ser posterior a vencimentoAte"));
    }

    @Test
    void exportarXlsx_retornaPlanilhaComoAnexoERepassaFiltrosEOrdenacaoPadrao() throws Exception {
        byte[] planilha = {1, 2, 3};
        when(pagamentoService.listarParaExportacao(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(pagamentoCobrancaExporterService.exportarXlsx(List.of())).thenReturn(planilha);
        when(pagamentoCobrancaExporterService.nomeArquivo()).thenReturn("cobrancas-2026-11-25.xlsx");

        mockMvc.perform(get("/pagamentos/xlsx")
                        .param("status", "PENDENTE", "VENCIDO")
                        .param("vencimentoDe", "2026-11-25")
                        .param("vencimentoAte", "2026-12-02")
                        .param("pacienteId", "7")
                        .param("formaPagamento", "PIX"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"cobrancas-2026-11-25.xlsx\""))
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(content().bytes(planilha));

        verify(pagamentoService)
                .listarParaExportacao(
                        List.of(StatusPagamento.PENDENTE, StatusPagamento.VENCIDO),
                        LocalDate.of(2026, 11, 25),
                        LocalDate.of(2026, 12, 2),
                        7L,
                        FormaPagamento.PIX,
                        Sort.by("dataVencimento"));
    }

    @Test
    void exportarXlsx_naoCaiNaBuscaPorId_eRepassaOrdenacaoInformada() throws Exception {
        when(pagamentoService.listarParaExportacao(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(pagamentoCobrancaExporterService.exportarXlsx(any())).thenReturn(new byte[0]);
        when(pagamentoCobrancaExporterService.nomeArquivo()).thenReturn("cobrancas.xlsx");

        mockMvc.perform(get("/pagamentos/xlsx").param("sort", "paciente.nome,desc"))
                .andExpect(status().isOk());

        verify(pagamentoService)
                .listarParaExportacao(
                        isNull(),
                        isNull(),
                        isNull(),
                        isNull(),
                        isNull(),
                        eq(Sort.by(Sort.Direction.DESC, "paciente.nome")));
        verifyNoInteractions(contatoCobrancaService);
    }

    @Test
    void exportarXlsx_faixaInvertidaOuAcimaDoTeto_retorna400() throws Exception {
        when(pagamentoService.listarParaExportacao(any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalArgumentException("vencimentoDe não pode ser posterior a vencimentoAte"));

        mockMvc.perform(get("/pagamentos/xlsx")
                        .param("vencimentoDe", "2026-02-01")
                        .param("vencimentoAte", "2026-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("vencimentoDe não pode ser posterior a vencimentoAte"));
    }

    @Test
    void exportarXlsx_statusInvalido_retorna400() throws Exception {
        mockMvc.perform(get("/pagamentos/xlsx").param("status", "QUITADO")).andExpect(status().isBadRequest());
    }

    @Test
    void corrigir_repassaOAutorAutenticadoERetorna200() throws Exception {
        when(pagamentoCorrecaoService.corrigir(eq(1L), any(), eq("admin@email.com")))
                .thenReturn(pagamentoPago().comCorrigido(true));

        mockMvc.perform(patch("/pagamentos/1/correcao")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valor\": 800.00, \"aulasPacote\": 4, \"motivo\": \"Importado com 5 aulas\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.corrigido").value(true));
        verify(pagamentoCorrecaoService)
                .corrigir(
                        1L,
                        new PagamentoCorrecaoRequestDTO(new BigDecimal("800.00"), 4, "Importado com 5 aulas"),
                        "admin@email.com");
    }

    @Test
    void corrigir_semMotivoOuValor_retorna400SemChamarOServico() throws Exception {
        mockMvc.perform(patch("/pagamentos/1/correcao")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valor\": 800.00, \"motivo\": \"  \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/pagamentos/1/correcao")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\": \"Correção\", \"aulasPacote\": 0}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/pagamentos/1/correcao")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valor\": 800.005, \"motivo\": \"Correção\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(pagamentoCorrecaoService);
    }

    @Test
    void corrigir_aulaNaoRemovivel_retorna409() throws Exception {
        when(pagamentoCorrecaoService.corrigir(eq(1L), any(), any()))
                .thenThrow(new ConflictException(
                        "A aula de 2026-12-30 não pode ser removida do pacote: já foi realizada"));

        mockMvc.perform(patch("/pagamentos/1/correcao")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valor\": 800.00, \"aulasPacote\": 4, \"motivo\": \"Correção\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void listarCorrecoes_retorna200() throws Exception {
        when(pagamentoCorrecaoService.listar(1L)).thenReturn(List.of());

        mockMvc.perform(get("/pagamentos/1/correcoes")).andExpect(status().isOk());
    }

    @Test
    void registrarCobranca_retorna201ComLocationEAutorAutenticado() throws Exception {
        when(contatoCobrancaService.registrar(eq(1L), any(), eq("admin@email.com")))
                .thenReturn(contato());

        mockMvc.perform(
                        post("/pagamentos/1/cobrancas")
                                .principal(adminAuth())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataContato": "2026-02-15", "observacao": "Ligação",
                                 "registradoPor": "forjado@email.com"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/pagamentos/1/cobrancas/5"))
                .andExpect(jsonPath("$.registradoPor").value("admin@email.com"));

        verify(contatoCobrancaService).registrar(eq(1L), any(), eq("admin@email.com"));
    }

    @Test
    void registrarCobranca_dataFutura_retorna400() throws Exception {
        mockMvc.perform(post("/pagamentos/1/cobrancas")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"dataContato": "%s", "observacao": "Ligação"}
                                """
                                        .formatted(LocalDate.now().plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[?(@.campo == 'dataContato')].mensagem")
                        .value("dataContato não pode ser uma data futura"));
    }

    @Test
    void registrarCobranca_observacaoVaziaOuLonga_retorna400() throws Exception {
        mockMvc.perform(
                        post("/pagamentos/1/cobrancas")
                                .principal(adminAuth())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataContato": "2026-02-15", "observacao": "   "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[?(@.campo == 'observacao')].mensagem")
                        .exists());

        mockMvc.perform(post("/pagamentos/1/cobrancas")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"dataContato": "2026-02-15", "observacao": "%s"}
                                """
                                        .formatted("x".repeat(501))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[?(@.campo == 'observacao')].mensagem")
                        .value("observacao deve ter no máximo 500 caracteres"));
    }

    @Test
    void registrarCobranca_pagamentoPago_retorna422() throws Exception {
        when(contatoCobrancaService.registrar(eq(1L), any(), any()))
                .thenThrow(new BusinessException("Pagamento já confirmado não aceita novos contatos de cobrança"));

        mockMvc.perform(
                        post("/pagamentos/1/cobrancas")
                                .principal(adminAuth())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                {"dataContato": "2026-02-15", "observacao": "Ligação"}
                                """))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").exists());
    }

    @Test
    void listarCobrancas_retorna200() throws Exception {
        when(contatoCobrancaService.listar(1L)).thenReturn(List.of(contato()));

        mockMvc.perform(get("/pagamentos/1/cobrancas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(5))
                .andExpect(jsonPath("$[0].dataContato").value("2026-02-15"));
    }

    @Test
    void listarCobrancas_pagamentoInexistente_retorna404() throws Exception {
        when(contatoCobrancaService.listar(99L))
                .thenThrow(new ResourceNotFoundException("Pagamento não encontrado: 99"));

        mockMvc.perform(get("/pagamentos/99/cobrancas")).andExpect(status().isNotFound());
    }

    @Test
    void buscarCobranca_retorna200() throws Exception {
        when(contatoCobrancaService.buscarPorId(1L, 5L)).thenReturn(contato());

        mockMvc.perform(get("/pagamentos/1/cobrancas/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagamentoId").value(1));
    }

    private ContatoCobrancaResponseDTO contato() {
        return new ContatoCobrancaResponseDTO(
                5L, 1L, LocalDate.of(2026, 2, 15), "Ligação", "admin@email.com", LocalDateTime.of(2026, 2, 15, 10, 0));
    }

    private UsernamePasswordAuthenticationToken adminAuth() {
        return new UsernamePasswordAuthenticationToken(
                "admin@email.com", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    @Test
    void excluir_repassaOAutorAutenticadoERetorna204() throws Exception {
        mockMvc.perform(delete("/pagamentos/1").principal(adminAuth())).andExpect(status().isNoContent());
        verify(pagamentoExclusaoService).excluir(1L, "admin@email.com");
    }

    @Test
    void excluir_pagamentoPago_retorna409() throws Exception {
        doThrow(new ConflictException("Pagamento já confirmado não pode ser excluído"))
                .when(pagamentoExclusaoService)
                .excluir(eq(1L), any());

        mockMvc.perform(delete("/pagamentos/1").principal(adminAuth()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Pagamento já confirmado não pode ser excluído"));
    }

    @Test
    void excluir_complemento_retorna422() throws Exception {
        doThrow(new BusinessException("Cobrança complementar de aula convertida não pode ser excluída"))
                .when(pagamentoExclusaoService)
                .excluir(eq(1L), any());

        mockMvc.perform(delete("/pagamentos/1").principal(adminAuth())).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void excluir_inexistente_retorna404() throws Exception {
        doThrow(new ResourceNotFoundException("Pagamento não encontrado: 1"))
                .when(pagamentoExclusaoService)
                .excluir(eq(1L), any());

        mockMvc.perform(delete("/pagamentos/1").principal(adminAuth())).andExpect(status().isNotFound());
    }

    private void assertSort(Pageable pageable, Sort esperado) {
        assertThat(pageable.getSort()).isEqualTo(esperado);
    }
}
