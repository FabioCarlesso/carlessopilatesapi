package com.carlesso.pilatesapi.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;

/**
 * Dados fiscais do estúdio que servem de sugestão inicial para cada NFS-e (#302, migration V66). Registro único: o id é
 * sempre {@link #ID_UNICO}, garantido por {@code CHECK} no banco.
 *
 * <p>Os códigos são texto para preservar os zeros à esquerda, e o CNPJ aceita letras (CNPJ alfanumérico). O campo da
 * DPS de cada um está em {@code ConfiguracaoFiscalRequestDTO}.
 */
@Entity
@Table(name = "configuracao_fiscal")
public class ConfiguracaoFiscal extends EntidadeAuditavel {

    public static final Long ID_UNICO = 1L;

    @Id
    private Long id = ID_UNICO;

    /** Locking otimista: ver {@code VersaoGuard}. */
    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "cnpj", nullable = false, length = 14)
    private String cnpj;

    @Column(name = "razao_social", nullable = false, length = 300)
    private String razaoSocial;

    @Column(name = "inscricao_municipal", length = 15)
    private String inscricaoMunicipal;

    @Column(name = "municipio_nome", nullable = false, length = 150)
    private String municipioNome;

    @Column(name = "municipio_uf", nullable = false, length = 2)
    private String municipioUf;

    @Column(name = "municipio_codigo_ibge", nullable = false, length = 7)
    private String municipioCodigoIbge;

    @Column(name = "opcao_simples_nacional", nullable = false, length = 1)
    private String opcaoSimplesNacional;

    @Column(name = "regime_apuracao_simples_nacional", length = 1)
    private String regimeApuracaoSimplesNacional;

    @Column(name = "regime_especial_tributacao", nullable = false, length = 1)
    private String regimeEspecialTributacao;

    @Column(name = "codigo_tributacao_nacional", nullable = false, length = 6)
    private String codigoTributacaoNacional;

    @Column(name = "codigo_tributacao_municipal", length = 3)
    private String codigoTributacaoMunicipal;

    @Column(name = "codigo_nbs", length = 9)
    private String codigoNbs;

    @Column(name = "tributacao_issqn", nullable = false, length = 1)
    private String tributacaoIssqn;

    @Column(name = "retencao_issqn", nullable = false, length = 1)
    private String retencaoIssqn;

    @Column(name = "cst_pis_cofins", length = 2)
    private String cstPisCofins;

    @Column(name = "retencao_pis_cofins", length = 1)
    private String retencaoPisCofins;

    @Column(name = "informar_ibs_cbs", nullable = false)
    private boolean informarIbsCbs;

    @Column(name = "cst_ibs_cbs", length = 3)
    private String cstIbsCbs;

    @Column(name = "classificacao_tributaria_ibs_cbs", length = 6)
    private String classificacaoTributariaIbsCbs;

    @Column(name = "indicador_operacao_ibs_cbs", length = 6)
    private String indicadorOperacaoIbsCbs;

    @Column(name = "indicador_destinatario", length = 1)
    private String indicadorDestinatario;

    @Column(name = "aliquota_simples_nacional", precision = 4, scale = 2)
    private BigDecimal aliquotaSimplesNacional;

    @Column(name = "modelo_descricao_servico", nullable = false, length = 2000)
    private String modeloDescricaoServico;

    public Long getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public String getCnpj() {
        return cnpj;
    }

    public void setCnpj(String cnpj) {
        this.cnpj = cnpj;
    }

    public String getRazaoSocial() {
        return razaoSocial;
    }

    public void setRazaoSocial(String razaoSocial) {
        this.razaoSocial = razaoSocial;
    }

    public String getInscricaoMunicipal() {
        return inscricaoMunicipal;
    }

    public void setInscricaoMunicipal(String inscricaoMunicipal) {
        this.inscricaoMunicipal = inscricaoMunicipal;
    }

    public String getMunicipioNome() {
        return municipioNome;
    }

    public void setMunicipioNome(String municipioNome) {
        this.municipioNome = municipioNome;
    }

    public String getMunicipioUf() {
        return municipioUf;
    }

    public void setMunicipioUf(String municipioUf) {
        this.municipioUf = municipioUf;
    }

    public String getMunicipioCodigoIbge() {
        return municipioCodigoIbge;
    }

    public void setMunicipioCodigoIbge(String municipioCodigoIbge) {
        this.municipioCodigoIbge = municipioCodigoIbge;
    }

    public String getOpcaoSimplesNacional() {
        return opcaoSimplesNacional;
    }

    public void setOpcaoSimplesNacional(String opcaoSimplesNacional) {
        this.opcaoSimplesNacional = opcaoSimplesNacional;
    }

    public String getRegimeApuracaoSimplesNacional() {
        return regimeApuracaoSimplesNacional;
    }

    public void setRegimeApuracaoSimplesNacional(String regimeApuracaoSimplesNacional) {
        this.regimeApuracaoSimplesNacional = regimeApuracaoSimplesNacional;
    }

    public String getRegimeEspecialTributacao() {
        return regimeEspecialTributacao;
    }

    public void setRegimeEspecialTributacao(String regimeEspecialTributacao) {
        this.regimeEspecialTributacao = regimeEspecialTributacao;
    }

    public String getCodigoTributacaoNacional() {
        return codigoTributacaoNacional;
    }

    public void setCodigoTributacaoNacional(String codigoTributacaoNacional) {
        this.codigoTributacaoNacional = codigoTributacaoNacional;
    }

    public String getCodigoTributacaoMunicipal() {
        return codigoTributacaoMunicipal;
    }

    public void setCodigoTributacaoMunicipal(String codigoTributacaoMunicipal) {
        this.codigoTributacaoMunicipal = codigoTributacaoMunicipal;
    }

    public String getCodigoNbs() {
        return codigoNbs;
    }

    public void setCodigoNbs(String codigoNbs) {
        this.codigoNbs = codigoNbs;
    }

    public String getTributacaoIssqn() {
        return tributacaoIssqn;
    }

    public void setTributacaoIssqn(String tributacaoIssqn) {
        this.tributacaoIssqn = tributacaoIssqn;
    }

    public String getRetencaoIssqn() {
        return retencaoIssqn;
    }

    public void setRetencaoIssqn(String retencaoIssqn) {
        this.retencaoIssqn = retencaoIssqn;
    }

    public String getCstPisCofins() {
        return cstPisCofins;
    }

    public void setCstPisCofins(String cstPisCofins) {
        this.cstPisCofins = cstPisCofins;
    }

    public String getRetencaoPisCofins() {
        return retencaoPisCofins;
    }

    public void setRetencaoPisCofins(String retencaoPisCofins) {
        this.retencaoPisCofins = retencaoPisCofins;
    }

    public boolean isInformarIbsCbs() {
        return informarIbsCbs;
    }

    public void setInformarIbsCbs(boolean informarIbsCbs) {
        this.informarIbsCbs = informarIbsCbs;
    }

    public String getCstIbsCbs() {
        return cstIbsCbs;
    }

    public void setCstIbsCbs(String cstIbsCbs) {
        this.cstIbsCbs = cstIbsCbs;
    }

    public String getClassificacaoTributariaIbsCbs() {
        return classificacaoTributariaIbsCbs;
    }

    public void setClassificacaoTributariaIbsCbs(String classificacaoTributariaIbsCbs) {
        this.classificacaoTributariaIbsCbs = classificacaoTributariaIbsCbs;
    }

    public String getIndicadorOperacaoIbsCbs() {
        return indicadorOperacaoIbsCbs;
    }

    public void setIndicadorOperacaoIbsCbs(String indicadorOperacaoIbsCbs) {
        this.indicadorOperacaoIbsCbs = indicadorOperacaoIbsCbs;
    }

    public String getIndicadorDestinatario() {
        return indicadorDestinatario;
    }

    public void setIndicadorDestinatario(String indicadorDestinatario) {
        this.indicadorDestinatario = indicadorDestinatario;
    }

    public BigDecimal getAliquotaSimplesNacional() {
        return aliquotaSimplesNacional;
    }

    public void setAliquotaSimplesNacional(BigDecimal aliquotaSimplesNacional) {
        this.aliquotaSimplesNacional = aliquotaSimplesNacional;
    }

    public String getModeloDescricaoServico() {
        return modeloDescricaoServico;
    }

    public void setModeloDescricaoServico(String modeloDescricaoServico) {
        this.modeloDescricaoServico = modeloDescricaoServico;
    }
}
