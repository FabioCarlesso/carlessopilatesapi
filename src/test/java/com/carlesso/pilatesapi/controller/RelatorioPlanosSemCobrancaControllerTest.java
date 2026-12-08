package com.carlesso.pilatesapi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.RelatorioPlanosSemCobrancaExporterService;
import com.carlesso.pilatesapi.service.RelatorioPlanosSemCobrancaService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(RelatorioPlanosSemCobrancaController.class)
@AutoConfigureMockMvc(addFilters = false)
class RelatorioPlanosSemCobrancaControllerTest {

    private static final String ROTA = "/api/relatorios/planos-sem-cobranca";

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    RelatorioPlanosSemCobrancaService service;

    @MockitoBean
    RelatorioPlanosSemCobrancaExporterService exporter;

    @MockitoBean
    JwtService jwtService;

    @MockitoBean
    CustomUserDetailsService customUserDetailsService;

    @Test
    void gerar_semParametro_usa15Dias() throws Exception {
        when(service.gerar(15)).thenReturn(relatorio(15));

        mockMvc.perform(get(ROTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dias").value(15))
                .andExpect(jsonPath("$.totais.valorNaoLancado").value(0))
                .andExpect(jsonPath("$.planos").isEmpty());
    }

    @Test
    void gerar_diasInvalido_retorna400() throws Exception {
        mockMvc.perform(get(ROTA).param("dias", "abc")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);

        when(service.gerar(61)).thenThrow(new IllegalArgumentException("dias deve estar entre 0 e 60"));
        mockMvc.perform(get(ROTA).param("dias", "61"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("dias deve estar entre 0 e 60"));
    }

    @Test
    void exportarXlsx_retornaAnexoComOMesmoParametro() throws Exception {
        when(service.gerar(30)).thenReturn(relatorio(30));
        when(exporter.exportarXlsx(any())).thenReturn(new byte[] {1, 2});
        when(exporter.nomeArquivo(LocalDate.of(2026, 12, 8))).thenReturn("relatorio.xlsx");

        mockMvc.perform(get(ROTA + "/xlsx").param("dias", "30"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"relatorio.xlsx\""))
                .andExpect(content().bytes(new byte[] {1, 2}));
        verify(service).gerar(30);
    }

    private static RelatorioPlanosSemCobrancaDTO relatorio(int dias) {
        return new RelatorioPlanosSemCobrancaDTO(
                dias,
                new RelatorioPlanosSemCobrancaDTO.TotaisSemCobranca(0, 0, 0, 0, BigDecimal.ZERO),
                List.of(),
                LocalDate.of(2026, 12, 8).atTime(10, 0));
    }
}
