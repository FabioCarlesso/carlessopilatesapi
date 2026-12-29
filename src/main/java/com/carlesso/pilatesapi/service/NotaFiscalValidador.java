package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalDadosDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPendenciaDTO;
import com.carlesso.pilatesapi.util.DocumentoFiscal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Confere os dados de uma nota pelo leiaute 1.02 da DPS (#303). As mesmas regras alimentam as pendências da consulta e o
 * {@code 422} da emissão, para a tela nunca liberar o que a API recusaria. Os códigos {@code E0xxx} são os da rejeição
 * correspondente no Anexo I. Não confere o que depende de tabela oficial, como o CEP pertencer ao município
 * ({@code E0653}).
 */
final class NotaFiscalValidador {

    static final String PREFIXO = "dados.";

    private static final String OBRIGATORIO = "é obrigatório";
    private static final String ME_EPP = "3";
    private static final String MEI = "2";
    private static final String APURACAO_PELO_SIMPLES = "1";
    private static final String RETIDO_PELO_TOMADOR = "2";

    private final NotaFiscalDadosDTO dados;

    /** Um problema por campo, na ordem do leiaute: o primeiro encontrado é o que vale. */
    private final Map<String, String> problemas = new LinkedHashMap<>();

    private NotaFiscalValidador(NotaFiscalDadosDTO dados) {
        this.dados = dados;
    }

    /**
     * O que impede a emissão.
     *
     * @param emissao data de emissão, ou hoje enquanto ela não foi informada: a competência não pode ser posterior a ela
     */
    static List<NotaFiscalPendenciaDTO> pendencias(NotaFiscalDadosDTO dados, LocalDate emissao) {
        NotaFiscalValidador validador = new NotaFiscalValidador(dados);
        validador.competencia(emissao);
        validador.prestador();
        validador.tomador();
        validador.servico();
        validador.tributacao();
        return validador.resultado();
    }

    /** O que merece conferência, mas não impede a emissão. */
    static List<NotaFiscalPendenciaDTO> avisos(NotaFiscalDadosDTO dados) {
        NotaFiscalValidador validador = new NotaFiscalValidador(dados);
        if (dados.tomadorCpfCnpj() != null && !validador.enderecoObrigatorio()) {
            validador.enderecoCompleto("não informado; confira se a nota deve levar o endereço");
        }
        if (ME_EPP.equals(dados.opcaoSimplesNacional()) && dados.aliquotaSimplesNacional() == null) {
            validador.problema("aliquotaSimplesNacional", "não informada; o emissor pede o total de tributos à ME/EPP");
        }
        return validador.resultado();
    }

    private void competencia(LocalDate emissao) {
        if (dados.dataCompetencia() == null) {
            problema("dataCompetencia", OBRIGATORIO);
        } else if (dados.dataCompetencia().isAfter(emissao)) {
            problema("dataCompetencia", "não pode ser posterior à emissão da nota"); // E0015
        }
    }

    private void prestador() {
        if (dados.prestadorCnpj() == null) {
            problema("prestadorCnpj", OBRIGATORIO);
        } else if (!DocumentoFiscal.cnpjValido(dados.prestadorCnpj())) {
            problema("prestadorCnpj", "CNPJ inválido");
        }
        obrigatorio("opcaoSimplesNacional", dados.opcaoSimplesNacional(), "[1-3]", "deve ser 1, 2 ou 3");
        if (ME_EPP.equals(dados.opcaoSimplesNacional())) {
            obrigatorio( // E0166
                    "regimeApuracaoSimplesNacional",
                    dados.regimeApuracaoSimplesNacional(),
                    "[1-3]",
                    "deve ser 1, 2 ou 3");
        } else if (dados.regimeApuracaoSimplesNacional() != null) {
            problema("regimeApuracaoSimplesNacional", "só pode ser informado por ME/EPP"); // E0162
        }
        obrigatorio("regimeEspecialTributacao", dados.regimeEspecialTributacao(), "[0-69]", "deve ser de 0 a 6 ou 9");
        if (ME_EPP.equals(dados.opcaoSimplesNacional())
                && APURACAO_PELO_SIMPLES.equals(dados.regimeApuracaoSimplesNacional())
                && !"0".equals(dados.regimeEspecialTributacao())) {
            problema("regimeEspecialTributacao", "deve ser 0 quando os tributos são apurados pelo Simples"); // E0175
        }
    }

    /** Sem CPF/CNPJ, a nota sai sem tomador: o leiaute não aceita só o nome ou o endereço. */
    private void tomador() {
        String documento = dados.tomadorCpfCnpj();
        if (documento == null) {
            if (retidoPeloTomador()) {
                problema("tomadorCpfCnpj", "é obrigatório quando o ISSQN é retido pelo tomador"); // E0241
            } else if (algumDadoDoTomador()) {
                problema("tomadorCpfCnpj", "informe o CPF/CNPJ ou deixe todos os dados do tomador em branco");
            }
        } else {
            if (!DocumentoFiscal.cpfValido(documento) && !DocumentoFiscal.cnpjValido(documento)) {
                problema("tomadorCpfCnpj", "CPF/CNPJ inválido");
            }
            if (dados.tomadorNome() == null) {
                problema("tomadorNome", "é obrigatório quando há CPF/CNPJ"); // E0233
            }
        }
        if (enderecoObrigatorio()) {
            enderecoCompleto("é obrigatório quando o tomador tem CNPJ ou retém o ISSQN"); // E0235, E0237
        }
        formato(
                "tomadorEmail",
                dados.tomadorEmail(),
                "(?=.{3,80}$)\\S+@\\S+",
                "deve ser um e-mail de até 80 caracteres");
        formato("tomadorTelefone", dados.tomadorTelefone(), "[0-9]{6,20}", "deve ter de 6 a 20 dígitos");
        formato("tomadorCep", dados.tomadorCep(), "[0-9]{8}", "deve ter 8 dígitos");
        formato("tomadorBairro", dados.tomadorBairro(), "(?s).{1,60}", "deve ter até 60 caracteres");
        formato(
                "tomadorMunicipioUf",
                dados.tomadorMunicipioUf(),
                ConfiguracaoFiscalRequestDTO.UF,
                "deve ser a sigla de uma UF");
        formato("tomadorMunicipioCodigoIbge", dados.tomadorMunicipioCodigoIbge(), "[0-9]{7}", "deve ter 7 dígitos");
    }

    private void servico() {
        formato(
                "municipioPrestacaoUf",
                dados.municipioPrestacaoUf(),
                ConfiguracaoFiscalRequestDTO.UF,
                "deve ser a sigla de uma UF");
        obrigatorio(
                "municipioPrestacaoCodigoIbge", dados.municipioPrestacaoCodigoIbge(), "[0-9]{7}", "deve ter 7 dígitos");
        obrigatorio("codigoTributacaoNacional", dados.codigoTributacaoNacional(), "[0-9]{6}", "deve ter 6 dígitos");
        if (MEI.equals(dados.opcaoSimplesNacional()) && dados.codigoTributacaoMunicipal() != null) {
            problema("codigoTributacaoMunicipal", "não pode ser informado por MEI"); // E0313
        }
        formato("codigoTributacaoMunicipal", dados.codigoTributacaoMunicipal(), "[0-9]{3}", "deve ter 3 dígitos");
        formato("codigoNbs", dados.codigoNbs(), "[0-9]{9}", "deve ter 9 dígitos");
        if (dados.descricaoServico() == null) {
            problema("descricaoServico", OBRIGATORIO);
        }
        if (dados.valor() == null) {
            problema("valor", OBRIGATORIO);
        } else if (dados.valor().signum() <= 0) {
            problema("valor", "deve ser maior que zero");
        }
    }

    private void tributacao() {
        obrigatorio("tributacaoIssqn", dados.tributacaoIssqn(), "[1-4]", "deve ser de 1 a 4");
        obrigatorio("retencaoIssqn", dados.retencaoIssqn(), "[1-3]", "deve ser 1, 2 ou 3");
        formato(
                "cstPisCofins",
                dados.cstPisCofins(),
                ConfiguracaoFiscalRequestDTO.CST_PIS_COFINS,
                "deve ser um CST de PIS/COFINS do leiaute, com 2 dígitos");
        formato("retencaoPisCofins", dados.retencaoPisCofins(), "[0-9]", "deve ter 1 dígito");
        if (dados.informarIbsCbs() == null) {
            problema("informarIbsCbs", OBRIGATORIO);
        } else if (dados.informarIbsCbs()) {
            obrigatorio("cstIbsCbs", dados.cstIbsCbs(), "[0-9]{3}", "deve ter 3 dígitos");
            obrigatorio(
                    "classificacaoTributariaIbsCbs",
                    dados.classificacaoTributariaIbsCbs(),
                    "[0-9]{6}",
                    "deve ter 6 dígitos");
        }
        formato("cstIbsCbs", dados.cstIbsCbs(), "[0-9]{3}", "deve ter 3 dígitos");
        formato(
                "classificacaoTributariaIbsCbs",
                dados.classificacaoTributariaIbsCbs(),
                "[0-9]{6}",
                "deve ter 6 dígitos");
        formato("indicadorOperacaoIbsCbs", dados.indicadorOperacaoIbsCbs(), "[0-9]{6}", "deve ter 6 dígitos");
        formato("indicadorDestinatario", dados.indicadorDestinatario(), "[01]", "deve ser 0 ou 1");
        BigDecimal aliquota = dados.aliquotaSimplesNacional();
        if (aliquota != null && !ME_EPP.equals(dados.opcaoSimplesNacional())) {
            problema("aliquotaSimplesNacional", "só pode ser informada por ME/EPP"); // E0710, E0713
        } else if (aliquota != null && aliquota.signum() < 0) {
            problema("aliquotaSimplesNacional", ConfiguracaoFiscalRequestDTO.ALIQUOTA_INVALIDA);
        }
    }

    private boolean retidoPeloTomador() {
        return RETIDO_PELO_TOMADOR.equals(dados.retencaoIssqn());
    }

    private boolean enderecoObrigatorio() {
        String documento = dados.tomadorCpfCnpj();
        return retidoPeloTomador() || (documento != null && documento.length() == 14);
    }

    private void enderecoCompleto(String mensagem) {
        Map<String, String> endereco = new LinkedHashMap<>();
        endereco.put("tomadorCep", dados.tomadorCep());
        endereco.put("tomadorLogradouro", dados.tomadorLogradouro());
        endereco.put("tomadorNumero", dados.tomadorNumero());
        endereco.put("tomadorBairro", dados.tomadorBairro());
        endereco.put("tomadorMunicipioCodigoIbge", dados.tomadorMunicipioCodigoIbge());
        endereco.forEach((campo, valor) -> {
            if (valor == null) {
                problema(campo, mensagem);
            }
        });
    }

    private boolean algumDadoDoTomador() {
        return Stream.of(
                        dados.tomadorNome(),
                        dados.tomadorEmail(),
                        dados.tomadorTelefone(),
                        dados.tomadorCep(),
                        dados.tomadorLogradouro(),
                        dados.tomadorNumero(),
                        dados.tomadorComplemento(),
                        dados.tomadorBairro(),
                        dados.tomadorMunicipioNome(),
                        dados.tomadorMunicipioUf(),
                        dados.tomadorMunicipioCodigoIbge())
                .anyMatch(valor -> valor != null);
    }

    private void obrigatorio(String campo, String valor, String regex, String mensagem) {
        if (valor == null) {
            problema(campo, OBRIGATORIO);
        } else {
            formato(campo, valor, regex, mensagem);
        }
    }

    private void formato(String campo, String valor, String regex, String mensagem) {
        if (valor != null && !valor.matches(regex)) {
            problema(campo, mensagem);
        }
    }

    private void problema(String campo, String mensagem) {
        problemas.putIfAbsent(campo, mensagem);
    }

    private List<NotaFiscalPendenciaDTO> resultado() {
        return problemas.entrySet().stream()
                .map(p -> new NotaFiscalPendenciaDTO(PREFIXO + p.getKey(), p.getValue()))
                .toList();
    }
}
