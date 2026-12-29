package com.carlesso.pilatesapi.support;

import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalRequestDTO;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** Configuração fiscal mínima válida, com valores fictícios. */
public final class ConfiguracaoFiscalFixture {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ConfiguracaoFiscalFixture() {}

    /** JSON do {@code PUT}, com os campos de {@code alteracoes} por cima dos padrões. */
    public static String json(Map<String, ?> alteracoes) {
        Map<String, Object> campos = new HashMap<>();
        campos.put("cnpj", "11.222.333/0001-81");
        campos.put("razaoSocial", "Estúdio Exemplo Ltda");
        campos.put("municipioNome", "São Paulo");
        campos.put("municipioUf", "SP");
        campos.put("municipioCodigoIbge", "3550308");
        campos.put("opcaoSimplesNacional", "1");
        campos.put("regimeEspecialTributacao", "0");
        campos.put("codigoTributacaoNacional", "000000");
        campos.put("tributacaoIssqn", "1");
        campos.put("retencaoIssqn", "1");
        campos.put("informarIbsCbs", false);
        campos.put("modeloDescricaoServico", "Serviço de exemplo - {competencia}");
        campos.putAll(alteracoes);
        return MAPPER.writeValueAsString(campos);
    }

    public static ConfiguracaoFiscalRequestDTO dto(Map<String, ?> alteracoes) {
        return MAPPER.readValue(json(alteracoes), ConfiguracaoFiscalRequestDTO.class);
    }
}
