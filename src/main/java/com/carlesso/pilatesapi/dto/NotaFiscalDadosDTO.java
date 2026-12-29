package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.DadosNotaFiscal;
import com.carlesso.pilatesapi.entity.NotaFiscalEmitida;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

/**
 * Dados da nota de um pagamento (#303), na proposta, no rascunho e na emissão. Aqui só se confere se o valor cabe na
 * coluna: o rascunho aceita campo em branco ou ainda inválido, e quem aponta o que falta é {@code NotaFiscalValidador}.
 */
public record NotaFiscalDadosDTO(
        @Schema(description = "dCompet: data da prestação do serviço") LocalDate dataCompetencia,
        @Schema(description = "CNPJ do prestador, com ou sem máscara; gravado sem máscara") @Size(max = 14) String prestadorCnpj,
        @Size(max = 300) String prestadorRazaoSocial,
        @Schema(description = "IM do prestador") @Size(max = 15) String prestadorInscricaoMunicipal,
        @Schema(description = "opSimpNac: 1 não optante, 2 MEI, 3 ME/EPP") @Size(max = 1) String opcaoSimplesNacional,
        @Schema(description = "regApTribSN, obrigatório para ME/EPP e só para ela") @Size(max = 1) String regimeApuracaoSimplesNacional,
        @Schema(description = "regEspTrib: de 0 a 6 ou 9") @Size(max = 1) String regimeEspecialTributacao,
        @Schema(
                        description =
                                "CPF ou CNPJ do tomador, com ou sem máscara; gravado sem máscara. Sem ele, os demais campos do tomador ficam em branco (tomador não informado)")
                @Size(max = 14) String tomadorCpfCnpj,
        @Size(max = 300) String tomadorNome,
        @Schema(description = "até 80 caracteres na emissão") @Size(max = 255) String tomadorEmail,
        @Schema(description = "gravado só com dígitos; de 6 a 20 na emissão") @Size(max = 30) String tomadorTelefone,
        @Schema(description = "gravado só com dígitos") @Size(max = 9) String tomadorCep,
        @Size(max = 255) String tomadorLogradouro,
        @Size(max = 60) String tomadorNumero,
        @Size(max = 156) String tomadorComplemento,
        @Schema(description = "até 60 caracteres na emissão") @Size(max = 255) String tomadorBairro,
        @Size(max = 150) String tomadorMunicipioNome,
        @Size(max = 2) String tomadorMunicipioUf,
        @Schema(description = "cMun do endereço do tomador") @Size(max = 7) String tomadorMunicipioCodigoIbge,
        @Size(max = 150) String municipioPrestacaoNome,
        @Size(max = 2) String municipioPrestacaoUf,
        @Schema(description = "cLocPrestacao") @Size(max = 7) String municipioPrestacaoCodigoIbge,
        @Schema(description = "cTribNac") @Size(max = 6) String codigoTributacaoNacional,
        @Schema(description = "cTribMun; não aceito para MEI") @Size(max = 3) String codigoTributacaoMunicipal,
        @Schema(description = "cNBS") @Size(max = 9) String codigoNbs,
        @Schema(description = "xDescServ") @Size(max = 2000) String descricaoServico,
        @Schema(description = "vServ: valor do serviço") @Digits(integer = 8, fraction = 2) BigDecimal valor,
        @Schema(description = "tribISSQN: de 1 a 4") @Size(max = 1) String tributacaoIssqn,
        @Schema(description = "tpRetISSQN: 1 não retido, 2 pelo tomador, 3 pelo intermediário") @Size(max = 1) String retencaoIssqn,
        @Schema(description = "CST do PIS/COFINS") @Size(max = 2) String cstPisCofins,
        @Schema(description = "tpRetPisCofins") @Size(max = 1) String retencaoPisCofins,
        @Schema(description = "Informar o grupo IBS/CBS") Boolean informarIbsCbs,
        @Schema(description = "CST do IBS/CBS") @Size(max = 3) String cstIbsCbs,
        @Schema(description = "cClassTrib") @Size(max = 6) String classificacaoTributariaIbsCbs,
        @Schema(description = "cIndOp") @Size(max = 6) String indicadorOperacaoIbsCbs,
        @Schema(description = "indDest: 0 ou 1") @Size(max = 1) String indicadorDestinatario,
        @Schema(description = "pTotTribSN, em %; só para ME/EPP") @Digits(integer = 2, fraction = 2) BigDecimal aliquotaSimplesNacional) {

    /** Em branco vira nulo; documentos, telefone e CEP perdem a máscara antes da validação. */
    public NotaFiscalDadosDTO {
        prestadorCnpj = documento(prestadorCnpj);
        prestadorRazaoSocial = vazioComoNulo(prestadorRazaoSocial);
        prestadorInscricaoMunicipal = vazioComoNulo(prestadorInscricaoMunicipal);
        opcaoSimplesNacional = vazioComoNulo(opcaoSimplesNacional);
        regimeApuracaoSimplesNacional = vazioComoNulo(regimeApuracaoSimplesNacional);
        regimeEspecialTributacao = vazioComoNulo(regimeEspecialTributacao);
        tomadorCpfCnpj = documento(tomadorCpfCnpj);
        tomadorNome = vazioComoNulo(tomadorNome);
        tomadorEmail = vazioComoNulo(tomadorEmail);
        tomadorTelefone = digitos(tomadorTelefone);
        tomadorCep = digitos(tomadorCep);
        tomadorLogradouro = vazioComoNulo(tomadorLogradouro);
        tomadorNumero = vazioComoNulo(tomadorNumero);
        tomadorComplemento = vazioComoNulo(tomadorComplemento);
        tomadorBairro = vazioComoNulo(tomadorBairro);
        tomadorMunicipioNome = vazioComoNulo(tomadorMunicipioNome);
        tomadorMunicipioUf = maiusculas(tomadorMunicipioUf);
        tomadorMunicipioCodigoIbge = vazioComoNulo(tomadorMunicipioCodigoIbge);
        municipioPrestacaoNome = vazioComoNulo(municipioPrestacaoNome);
        municipioPrestacaoUf = maiusculas(municipioPrestacaoUf);
        municipioPrestacaoCodigoIbge = vazioComoNulo(municipioPrestacaoCodigoIbge);
        codigoTributacaoNacional = vazioComoNulo(codigoTributacaoNacional);
        codigoTributacaoMunicipal = vazioComoNulo(codigoTributacaoMunicipal);
        codigoNbs = vazioComoNulo(codigoNbs);
        descricaoServico = vazioComoNulo(descricaoServico);
        tributacaoIssqn = vazioComoNulo(tributacaoIssqn);
        retencaoIssqn = vazioComoNulo(retencaoIssqn);
        cstPisCofins = vazioComoNulo(cstPisCofins);
        retencaoPisCofins = vazioComoNulo(retencaoPisCofins);
        cstIbsCbs = vazioComoNulo(cstIbsCbs);
        classificacaoTributariaIbsCbs = vazioComoNulo(classificacaoTributariaIbsCbs);
        indicadorOperacaoIbsCbs = vazioComoNulo(indicadorOperacaoIbsCbs);
        indicadorDestinatario = vazioComoNulo(indicadorDestinatario);
    }

    public static NotaFiscalDadosDTO from(NotaFiscalEmitida nota) {
        // Com todas as colunas nulas, o Hibernate devolve o objeto embutido nulo.
        DadosNotaFiscal d = nota.getDados() == null ? new DadosNotaFiscal() : nota.getDados();
        return new NotaFiscalDadosDTO(
                d.dataCompetencia(),
                d.prestadorCnpj(),
                d.prestadorRazaoSocial(),
                d.prestadorInscricaoMunicipal(),
                d.opcaoSimplesNacional(),
                d.regimeApuracaoSimplesNacional(),
                d.regimeEspecialTributacao(),
                d.tomadorCpfCnpj(),
                d.tomadorNome(),
                d.tomadorEmail(),
                d.tomadorTelefone(),
                d.tomadorCep(),
                d.tomadorLogradouro(),
                d.tomadorNumero(),
                d.tomadorComplemento(),
                d.tomadorBairro(),
                d.tomadorMunicipioNome(),
                d.tomadorMunicipioUf(),
                d.tomadorMunicipioCodigoIbge(),
                d.municipioPrestacaoNome(),
                d.municipioPrestacaoUf(),
                d.municipioPrestacaoCodigoIbge(),
                d.codigoTributacaoNacional(),
                d.codigoTributacaoMunicipal(),
                d.codigoNbs(),
                d.descricaoServico(),
                nota.getValor(),
                d.tributacaoIssqn(),
                d.retencaoIssqn(),
                d.cstPisCofins(),
                d.retencaoPisCofins(),
                d.informarIbsCbs(),
                d.cstIbsCbs(),
                d.classificacaoTributariaIbsCbs(),
                d.indicadorOperacaoIbsCbs(),
                d.indicadorDestinatario(),
                d.aliquotaSimplesNacional());
    }

    /** Tudo menos o {@code valor}, que é da própria nota. */
    public DadosNotaFiscal toEntity() {
        return new DadosNotaFiscal(
                dataCompetencia,
                prestadorCnpj,
                prestadorRazaoSocial,
                prestadorInscricaoMunicipal,
                opcaoSimplesNacional,
                regimeApuracaoSimplesNacional,
                regimeEspecialTributacao,
                tomadorCpfCnpj,
                tomadorNome,
                tomadorEmail,
                tomadorTelefone,
                tomadorCep,
                tomadorLogradouro,
                tomadorNumero,
                tomadorComplemento,
                tomadorBairro,
                tomadorMunicipioNome,
                tomadorMunicipioUf,
                tomadorMunicipioCodigoIbge,
                municipioPrestacaoNome,
                municipioPrestacaoUf,
                municipioPrestacaoCodigoIbge,
                codigoTributacaoNacional,
                codigoTributacaoMunicipal,
                codigoNbs,
                descricaoServico,
                tributacaoIssqn,
                retencaoIssqn,
                cstPisCofins,
                retencaoPisCofins,
                informarIbsCbs,
                cstIbsCbs,
                classificacaoTributariaIbsCbs,
                indicadorOperacaoIbsCbs,
                indicadorDestinatario,
                aliquotaSimplesNacional);
    }

    private static String vazioComoNulo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static String maiusculas(String valor) {
        String limpo = vazioComoNulo(valor);
        return limpo == null ? null : limpo.toUpperCase(Locale.ROOT);
    }

    private static String documento(String valor) {
        return maiusculas(valor == null ? null : valor.replaceAll("[./\\-\\s]", ""));
    }

    private static String digitos(String valor) {
        return vazioComoNulo(valor == null ? null : valor.replaceAll("[+().\\-\\s]", ""));
    }
}
