package com.carlesso.pilatesapi.support;

import com.carlesso.pilatesapi.dto.NotaFiscalDadosDTO;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Dados de nota válidos para emissão, com valores fictícios. */
public final class NotaFiscalFixture {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private NotaFiscalFixture() {}

    /** Nota mínima, sem tomador, com os campos de {@code alteracoes} por cima; valor nulo apaga o campo. */
    public static Map<String, Object> campos(Map<String, ?> alteracoes) {
        Map<String, Object> campos = new HashMap<>();
        campos.put("dataCompetencia", "2026-04-01");
        campos.put("prestadorCnpj", "11222333000181");
        campos.put("opcaoSimplesNacional", "1");
        campos.put("regimeEspecialTributacao", "0");
        campos.put("municipioPrestacaoCodigoIbge", "3550308");
        campos.put("codigoTributacaoNacional", "000000");
        campos.put("descricaoServico", "Serviço de exemplo");
        campos.put("valor", "250.00");
        campos.put("tributacaoIssqn", "1");
        campos.put("retencaoIssqn", "1");
        campos.put("informarIbsCbs", false);
        campos.putAll(alteracoes);
        return campos;
    }

    public static NotaFiscalDadosDTO dados(Map<String, ?> alteracoes) {
        return MAPPER.convertValue(campos(alteracoes), NotaFiscalDadosDTO.class);
    }

    /** Todos os campos em branco. */
    public static NotaFiscalDadosDTO vazia() {
        return MAPPER.convertValue(Map.of(), NotaFiscalDadosDTO.class);
    }

    public static Map<String, Object> enderecoTomador() {
        return new HashMap<>(Map.of(
                "tomadorCep", "01001-000",
                "tomadorLogradouro", "Rua A",
                "tomadorNumero", "10",
                "tomadorBairro", "Centro",
                "tomadorMunicipioCodigoIbge", "3550308"));
    }

    public static String json(Object corpo) {
        return MAPPER.writeValueAsString(corpo);
    }
}
