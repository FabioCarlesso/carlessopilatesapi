package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import java.math.BigDecimal;

public record ConfiguracaoFiscalResponseDTO(
        String cnpj,
        String razaoSocial,
        String inscricaoMunicipal,
        String municipioNome,
        String municipioUf,
        String municipioCodigoIbge,
        String opcaoSimplesNacional,
        String regimeApuracaoSimplesNacional,
        String regimeEspecialTributacao,
        String codigoTributacaoNacional,
        String codigoTributacaoMunicipal,
        String codigoNbs,
        String tributacaoIssqn,
        String retencaoIssqn,
        String cstPisCofins,
        String retencaoPisCofins,
        boolean informarIbsCbs,
        String cstIbsCbs,
        String classificacaoTributariaIbsCbs,
        String indicadorOperacaoIbsCbs,
        String indicadorDestinatario,
        BigDecimal aliquotaSimplesNacional,
        String modeloDescricaoServico,
        Long version) {

    public static ConfiguracaoFiscalResponseDTO from(ConfiguracaoFiscal configuracao) {
        return new ConfiguracaoFiscalResponseDTO(
                configuracao.getCnpj(),
                configuracao.getRazaoSocial(),
                configuracao.getInscricaoMunicipal(),
                configuracao.getMunicipioNome(),
                configuracao.getMunicipioUf(),
                configuracao.getMunicipioCodigoIbge(),
                configuracao.getOpcaoSimplesNacional(),
                configuracao.getRegimeApuracaoSimplesNacional(),
                configuracao.getRegimeEspecialTributacao(),
                configuracao.getCodigoTributacaoNacional(),
                configuracao.getCodigoTributacaoMunicipal(),
                configuracao.getCodigoNbs(),
                configuracao.getTributacaoIssqn(),
                configuracao.getRetencaoIssqn(),
                configuracao.getCstPisCofins(),
                configuracao.getRetencaoPisCofins(),
                configuracao.isInformarIbsCbs(),
                configuracao.getCstIbsCbs(),
                configuracao.getClassificacaoTributariaIbsCbs(),
                configuracao.getIndicadorOperacaoIbsCbs(),
                configuracao.getIndicadorDestinatario(),
                configuracao.getAliquotaSimplesNacional(),
                configuracao.getModeloDescricaoServico(),
                configuracao.getVersion());
    }
}
