package com.carlesso.pilatesapi.controller;

import static com.carlesso.pilatesapi.support.ConfiguracaoFiscalFixture.json;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalResponseDTO;
import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.exception.RequisicaoInvalidaException;
import com.carlesso.pilatesapi.service.ConfiguracaoFiscalService;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@WebMvcTest(ConfiguracaoFiscalController.class)
@AutoConfigureMockMvc(addFilters = false)
class ConfiguracaoFiscalControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ConfiguracaoFiscalService service;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void buscar_semConfiguracao_deveRetornar204SemCorpo() throws Exception {
        when(service.buscar()).thenReturn(Optional.empty());

        mvc.perform(get("/api/configuracao-fiscal"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void buscar_comConfiguracao_deveRetornar200() throws Exception {
        ConfiguracaoFiscal configuracao = new ConfiguracaoFiscal();
        configuracao.setCodigoTributacaoNacional("000001");
        when(service.buscar()).thenReturn(Optional.of(ConfiguracaoFiscalResponseDTO.from(configuracao)));

        mvc.perform(get("/api/configuracao-fiscal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigoTributacaoNacional").value("000001"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"11222333000181", "12.ABC.345/01DE-35"})
    void salvar_cnpjNumericoOuAlfanumerico_deveSerAceito(String cnpj) throws Exception {
        salvar(Map.of("cnpj", cnpj)).andExpect(status().isOk());
        verify(service).salvar(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "6.5", "99.99"})
    void salvar_aliquotaNosLimites_deveSerAceita(String aliquota) throws Exception {
        salvar(Map.of("aliquotaSimplesNacional", new java.math.BigDecimal(aliquota)))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({
        "cnpj, 11222333000182",
        "cnpj, 12ABC34501DE36",
        "cnpj, 123",
        "cnpj, ''",
        "razaoSocial, ' '",
        "inscricaoMunicipal, 1234567890123456",
        "municipioNome, ''",
        "municipioUf, XX",
        "municipioCodigoIbge, 355030",
        "opcaoSimplesNacional, 4",
        "regimeApuracaoSimplesNacional, 0",
        "regimeEspecialTributacao, 7",
        "codigoTributacaoNacional, 00000",
        "codigoTributacaoMunicipal, 0001",
        "codigoNbs, 00000000A",
        "tributacaoIssqn, 5",
        "retencaoIssqn, 0",
        "cstPisCofins, 10",
        "retencaoPisCofins, 10",
        "cstIbsCbs, 00",
        "classificacaoTributariaIbsCbs, 0000001",
        "indicadorOperacaoIbsCbs, 00001",
        "indicadorDestinatario, 2",
        "aliquotaSimplesNacional, -0.01",
        "aliquotaSimplesNacional, 100.01",
        "aliquotaSimplesNacional, 6.555",
        "modeloDescricaoServico, Sem marcador"
    })
    void salvar_campoInvalido_deveRetornar400IdentificandoOCampo(String campo, String valor) throws Exception {
        salvar(Map.of(campo, valor))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://carlessopilates.com.br/problemas/validation"))
                .andExpect(jsonPath("$.campos.length()").value(1))
                .andExpect(jsonPath("$.campos[0].campo").value(campo));
        verifyNoInteractions(service);
    }

    @Test
    void salvar_recusadoPeloServico_deveRetornar400ComOsCampos() throws Exception {
        when(service.salvar(any()))
                .thenThrow(new RequisicaoInvalidaException(
                        List.of(new CampoInvalido("cstIbsCbs", "é obrigatório ao informar IBS/CBS"))));

        salvar(Map.of("informarIbsCbs", true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("https://carlessopilates.com.br/problemas/validation"))
                .andExpect(jsonPath("$.detail").value("Dados inválidos"))
                .andExpect(jsonPath("$.campos[0].campo").value("cstIbsCbs"))
                .andExpect(jsonPath("$.campos[0].mensagem").value("é obrigatório ao informar IBS/CBS"));
    }

    @Test
    void salvar_versaoDesatualizada_deveRetornar409() throws Exception {
        when(service.salvar(any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(ConfiguracaoFiscal.class, (Object) 1L));

        salvar(Map.of("version", 0))
                .andExpect(status().isConflict())
                .andExpect(
                        jsonPath("$.type").value("https://carlessopilates.com.br/problemas/concurrent-modification"));
    }

    private ResultActions salvar(Map<String, ?> alteracoes) throws Exception {
        return mvc.perform(put("/api/configuracao-fiscal")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(alteracoes)));
    }
}
