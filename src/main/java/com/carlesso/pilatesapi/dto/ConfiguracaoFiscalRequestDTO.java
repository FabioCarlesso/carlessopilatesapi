package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Locale;
import org.hibernate.validator.constraints.br.CNPJ;

/**
 * Substitui a configuração inteira: campo opcional ausente ou em branco fica nulo. Tamanhos e valores aceitos seguem o
 * leiaute 1.02 da DPS (esquema {@code tiposSimples_v1.02.xsd}).
 */
public record ConfiguracaoFiscalRequestDTO(
        @Schema(
                        description =
                                "CNPJ do prestador, numérico ou alfanumérico, com ou sem máscara; gravado sem máscara",
                        example = "11.222.333/0001-81")
                @NotBlank @CNPJ(format = CNPJ.Format.ALPHANUMERIC, message = "CNPJ inválido")
                String cnpj,
        @Schema(example = "Estúdio Exemplo Ltda") @NotBlank @Size(max = 300) String razaoSocial,
        @Schema(description = "Inscrição municipal (IM)") @Size(max = 15) String inscricaoMunicipal,
        @Schema(example = "São Paulo") @NotBlank @Size(max = 150) String municipioNome,
        @Schema(example = "SP") @NotBlank @Pattern(regexp = UF, message = "deve ser a sigla de uma UF") String municipioUf,
        @Schema(description = "Código IBGE do município (cMun)", example = "3550308")
                @NotBlank @Pattern(regexp = "[0-9]{7}", message = "deve ter 7 dígitos") String municipioCodigoIbge,
        @Schema(description = "opSimpNac: 1 não optante, 2 MEI, 3 ME/EPP", example = "1")
                @NotBlank @Pattern(regexp = "[1-3]", message = "deve ser 1, 2 ou 3") String opcaoSimplesNacional,
        @Schema(
                        description =
                                "regApTribSN, só para ME/EPP: 1 tudo pelo Simples, 2 ISSQN por fora, 3 federais e ISSQN por fora")
                @Pattern(regexp = "[1-3]", message = "deve ser 1, 2 ou 3") String regimeApuracaoSimplesNacional,
        @Schema(
                        description =
                                "regEspTrib: 0 nenhum, 1 ato cooperado, 2 estimativa, 3 microempresa municipal, 4 notário, 5 autônomo, 6 sociedade de profissionais, 9 outros",
                        example = "0")
                @NotBlank @Pattern(regexp = "[0-69]", message = "deve ser de 0 a 6 ou 9") String regimeEspecialTributacao,
        @Schema(description = "cTribNac", example = "000000")
                @NotBlank @Pattern(regexp = "[0-9]{6}", message = "deve ter 6 dígitos") String codigoTributacaoNacional,
        @Schema(description = "cTribMun") @Pattern(regexp = "[0-9]{3}", message = "deve ter 3 dígitos") String codigoTributacaoMunicipal,
        @Schema(description = "cNBS") @Pattern(regexp = "[0-9]{9}", message = "deve ter 9 dígitos") String codigoNbs,
        @Schema(description = "tribISSQN: 1 tributável, 2 imunidade, 3 exportação, 4 não incidência", example = "1")
                @NotBlank @Pattern(regexp = "[1-4]", message = "deve ser de 1 a 4") String tributacaoIssqn,
        @Schema(
                        description = "tpRetISSQN: 1 não retido, 2 retido pelo tomador, 3 retido pelo intermediário",
                        example = "1")
                @NotBlank @Pattern(regexp = "[1-3]", message = "deve ser 1, 2 ou 3") String retencaoIssqn,
        @Schema(description = "CST do PIS/COFINS")
                @Pattern(regexp = CST_PIS_COFINS, message = "deve ser um CST de PIS/COFINS do leiaute, com 2 dígitos") String cstPisCofins,
        @Schema(description = "tpRetPisCofins: de 0 a 9") @Pattern(regexp = "[0-9]", message = "deve ter 1 dígito") String retencaoPisCofins,
        @Schema(
                        description =
                                "Informar o grupo IBS/CBS na nota. Se true, cstIbsCbs e classificacaoTributariaIbsCbs são obrigatórios",
                        example = "false")
                @NotNull Boolean informarIbsCbs,
        @Schema(description = "CST do IBS/CBS") @Pattern(regexp = "[0-9]{3}", message = "deve ter 3 dígitos") String cstIbsCbs,
        @Schema(description = "cClassTrib") @Pattern(regexp = "[0-9]{6}", message = "deve ter 6 dígitos") String classificacaoTributariaIbsCbs,
        @Schema(description = "cIndOp") @Pattern(regexp = "[0-9]{6}", message = "deve ter 6 dígitos") String indicadorOperacaoIbsCbs,
        @Schema(description = "indDest: 0 o destinatário é o próprio tomador, 1 é outra pessoa")
                @Pattern(regexp = "[01]", message = "deve ser 0 ou 1") String indicadorDestinatario,
        @Schema(description = "pTotTribSN, em %: de 0 a 99.99, com até 2 casas decimais")
                @DecimalMin(value = "0", message = ALIQUOTA_INVALIDA) @Digits(integer = 2, fraction = 2, message = ALIQUOTA_INVALIDA) BigDecimal aliquotaSimplesNacional,
        @Schema(
                        description = "Descrição do serviço (xDescServ); {competencia} é trocado por MM/AAAA",
                        example = "Serviço de exemplo - Competência {competencia}")
                @NotBlank @Size(max = 2000) @Pattern(regexp = "(?s).*\\{competencia}.*", message = "deve conter o marcador {competencia}")
                String modeloDescricaoServico,
        @Schema(
                        description =
                                "Versão recebida no GET; divergente da atual retorna 409 concurrent-modification. Ausente só no primeiro cadastro",
                        example = "0")
                Long version) {

    public static final String UF = "A[CLMP]|BA|CE|DF|ES|GO|M[AGST]|P[ABEIR]|R[JNORS]|S[CEP]|TO";
    public static final String CST_PIS_COFINS = "0[0-9]|49|5[0-6]|6[0-7]|7[0-5]|9[89]";
    public static final String ALIQUOTA_INVALIDA = "deve ser de 0 a 99.99, com até 2 casas decimais";

    /** Normaliza antes da validação: em branco vira nulo, e o CNPJ perde a máscara. */
    public ConfiguracaoFiscalRequestDTO {
        cnpj = maiusculas(cnpj == null ? null : cnpj.replaceAll("[./\\-\\s]", ""));
        razaoSocial = vazioComoNulo(razaoSocial);
        inscricaoMunicipal = vazioComoNulo(inscricaoMunicipal);
        municipioNome = vazioComoNulo(municipioNome);
        municipioUf = maiusculas(municipioUf);
        municipioCodigoIbge = vazioComoNulo(municipioCodigoIbge);
        opcaoSimplesNacional = vazioComoNulo(opcaoSimplesNacional);
        regimeApuracaoSimplesNacional = vazioComoNulo(regimeApuracaoSimplesNacional);
        regimeEspecialTributacao = vazioComoNulo(regimeEspecialTributacao);
        codigoTributacaoNacional = vazioComoNulo(codigoTributacaoNacional);
        codigoTributacaoMunicipal = vazioComoNulo(codigoTributacaoMunicipal);
        codigoNbs = vazioComoNulo(codigoNbs);
        tributacaoIssqn = vazioComoNulo(tributacaoIssqn);
        retencaoIssqn = vazioComoNulo(retencaoIssqn);
        cstPisCofins = vazioComoNulo(cstPisCofins);
        retencaoPisCofins = vazioComoNulo(retencaoPisCofins);
        cstIbsCbs = vazioComoNulo(cstIbsCbs);
        classificacaoTributariaIbsCbs = vazioComoNulo(classificacaoTributariaIbsCbs);
        indicadorOperacaoIbsCbs = vazioComoNulo(indicadorOperacaoIbsCbs);
        indicadorDestinatario = vazioComoNulo(indicadorDestinatario);
        modeloDescricaoServico = vazioComoNulo(modeloDescricaoServico);
    }

    private static String vazioComoNulo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }

    private static String maiusculas(String valor) {
        String limpo = vazioComoNulo(valor);
        return limpo == null ? null : limpo.toUpperCase(Locale.ROOT);
    }
}
