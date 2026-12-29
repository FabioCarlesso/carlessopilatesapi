package com.carlesso.pilatesapi.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Cópia própria dos dados da nota ligada a um pagamento (#303, migration V67): mudar o cadastro do paciente, o do
 * tomador ou a configuração fiscal depois não a altera. O valor fica em {@link NotaFiscalEmitida}, que já o tinha.
 *
 * <p>Tudo é opcional porque o rascunho aceita campos em branco; quem confere a nota é {@code NotaFiscalValidador}.
 */
@Embeddable
public record DadosNotaFiscal(
        @Column(name = "data_competencia") LocalDate dataCompetencia,
        @Column(name = "prestador_cnpj", length = 14) String prestadorCnpj,
        @Column(name = "prestador_razao_social", length = 300) String prestadorRazaoSocial,
        @Column(name = "prestador_inscricao_municipal", length = 15) String prestadorInscricaoMunicipal,
        @Column(name = "opcao_simples_nacional", length = 1) String opcaoSimplesNacional,
        @Column(name = "regime_apuracao_simples_nacional", length = 1) String regimeApuracaoSimplesNacional,
        @Column(name = "regime_especial_tributacao", length = 1) String regimeEspecialTributacao,
        @Column(name = "tomador_cpf_cnpj", length = 14) String tomadorCpfCnpj,
        @Column(name = "tomador_nome", length = 300) String tomadorNome,
        @Column(name = "tomador_email", length = 255) String tomadorEmail,
        @Column(name = "tomador_telefone", length = 30) String tomadorTelefone,
        @Column(name = "tomador_cep", length = 9) String tomadorCep,
        @Column(name = "tomador_logradouro", length = 255) String tomadorLogradouro,
        @Column(name = "tomador_numero", length = 60) String tomadorNumero,
        @Column(name = "tomador_complemento", length = 156) String tomadorComplemento,
        @Column(name = "tomador_bairro", length = 255) String tomadorBairro,
        @Column(name = "tomador_municipio_nome", length = 150) String tomadorMunicipioNome,
        @Column(name = "tomador_municipio_uf", length = 2) String tomadorMunicipioUf,
        @Column(name = "tomador_municipio_codigo_ibge", length = 7) String tomadorMunicipioCodigoIbge,
        @Column(name = "municipio_prestacao_nome", length = 150) String municipioPrestacaoNome,
        @Column(name = "municipio_prestacao_uf", length = 2) String municipioPrestacaoUf,
        @Column(name = "municipio_prestacao_codigo_ibge", length = 7) String municipioPrestacaoCodigoIbge,
        @Column(name = "codigo_tributacao_nacional", length = 6) String codigoTributacaoNacional,
        @Column(name = "codigo_tributacao_municipal", length = 3) String codigoTributacaoMunicipal,
        @Column(name = "codigo_nbs", length = 9) String codigoNbs,
        @Column(name = "descricao_servico", length = 2000) String descricaoServico,
        @Column(name = "tributacao_issqn", length = 1) String tributacaoIssqn,
        @Column(name = "retencao_issqn", length = 1) String retencaoIssqn,
        @Column(name = "cst_pis_cofins", length = 2) String cstPisCofins,
        @Column(name = "retencao_pis_cofins", length = 1) String retencaoPisCofins,
        @Column(name = "informar_ibs_cbs") Boolean informarIbsCbs,
        @Column(name = "cst_ibs_cbs", length = 3) String cstIbsCbs,
        @Column(name = "classificacao_tributaria_ibs_cbs", length = 6) String classificacaoTributariaIbsCbs,
        @Column(name = "indicador_operacao_ibs_cbs", length = 6) String indicadorOperacaoIbsCbs,
        @Column(name = "indicador_destinatario", length = 1) String indicadorDestinatario,
        @Column(name = "aliquota_simples_nacional", precision = 4, scale = 2) BigDecimal aliquotaSimplesNacional) {

    /** Todos os campos em branco. */
    public DadosNotaFiscal() {
        this(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }
}
