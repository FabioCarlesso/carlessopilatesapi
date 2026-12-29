package com.carlesso.pilatesapi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.dto.NotaFiscalEmitidaResponseDTO;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.NotaFiscalEmitidaService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(NotaFiscalEmitidaController.class)
@AutoConfigureMockMvc(addFilters = false)
class NotaFiscalEmitidaControllerTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    ObjectMapper objectMapper;

    @MockitoBean
    NotaFiscalEmitidaService service;

    @MockitoBean
    JwtService jwtService;

    @MockitoBean
    CustomUserDetailsService customUserDetailsService;

    @Test
    void registrar_deveRetornarNota() throws Exception {
        when(service.registrar(any())).thenReturn(item());

        var body = Map.of(
                "pacienteId", 1,
                "competencia", "04/2026",
                "numeroNota", "NF-123",
                "dataEmissao", "2026-04-15",
                "valor", 250.00);

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.pacienteId").value(1))
                .andExpect(jsonPath("$.competencia").value("04/2026"))
                .andExpect(jsonPath("$.numeroNota").value("NF-123"))
                .andExpect(jsonPath("$.linkArquivo").value("https://drive.example.com/nota.pdf"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "https://drive.example.com/file/d/abc/view?usp=sharing",
                "http://exemplo.com/nota.pdf",
                "HTTPS://EXEMPLO.COM/NOTA.PDF",
                "  https://exemplo.com/nota.pdf  ",
                "",
                "   "
            })
    void registrar_linkAceito_deveRetornar200(String link) throws Exception {
        when(service.registrar(any())).thenReturn(item());

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(corpoComLink(link))))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "javascript:alert(1)",
                "ftp://exemplo.com/nota.pdf",
                "drive.google.com/nota.pdf",
                "texto solto",
                "https://",
                "https://exemplo.com/nota com espaco.pdf",
                "data:text/html,<script>alert(1)</script>"
            })
    void registrar_linkComEsquemaRecusado_deveRetornar400(String link) throws Exception {
        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(corpoComLink(link))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[0].campo").value("linkArquivo"))
                .andExpect(jsonPath("$.campos[0].mensagem")
                        .value("linkArquivo deve ser um endereço começando com http:// ou https://"));
        verifyNoInteractions(service);
    }

    @Test
    void registrar_linkNoLimiteDe2048_deveRetornar200() throws Exception {
        when(service.registrar(any())).thenReturn(item());
        String link = "https://exemplo.com/" + "a".repeat(2048 - "https://exemplo.com/".length());

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(corpoComLink(link))))
                .andExpect(status().isOk());
    }

    @Test
    void registrar_linkAcimaDe2048_deveRetornar400() throws Exception {
        String link = "https://exemplo.com/" + "a".repeat(2049 - "https://exemplo.com/".length());

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(corpoComLink(link))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.campos[0].campo").value("linkArquivo"))
                .andExpect(jsonPath("$.campos[0].mensagem").value("linkArquivo deve ter no máximo 2048 caracteres"));
        verifyNoInteractions(service);
    }

    private Map<String, Object> corpoComLink(String link) {
        Map<String, Object> corpo = new HashMap<>();
        corpo.put("pacienteId", 1);
        corpo.put("competencia", "04/2026");
        corpo.put("dataEmissao", "2026-04-15");
        corpo.put("linkArquivo", link);
        return corpo;
    }

    @Test
    void registrar_competenciaInvalida_deveRetornar400() throws Exception {
        var body = Map.of(
                "pacienteId", 1,
                "competencia", "13/2026",
                "dataEmissao", "2026-04-15");

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void registrar_semPacienteId_deveRetornar400() throws Exception {
        var body = Map.of(
                "competencia", "04/2026",
                "dataEmissao", "2026-04-15");

        mockMvc.perform(post("/api/nfse-emitidas")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listarPorPaciente_deveRetornarLista() throws Exception {
        when(service.listarPorPaciente(eq(1L), any())).thenReturn(new PageImpl<>(List.of(item())));

        mockMvc.perform(get("/api/nfse-emitidas/paciente/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].competencia").value("04/2026"));
    }

    private NotaFiscalEmitidaResponseDTO item() {
        return new NotaFiscalEmitidaResponseDTO(
                5L,
                1L,
                "Ana Souza",
                "04/2026",
                "NF-123",
                LocalDate.of(2026, 4, 15),
                new BigDecimal("250.00"),
                "ok",
                "https://drive.example.com/nota.pdf",
                null,
                LocalDateTime.of(2026, 4, 15, 10, 0),
                null);
    }
}
