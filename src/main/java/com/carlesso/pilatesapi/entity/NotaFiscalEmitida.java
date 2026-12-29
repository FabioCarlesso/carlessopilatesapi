package com.carlesso.pilatesapi.entity;

import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import jakarta.persistence.*;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "notas_fiscais_emitidas")
public class NotaFiscalEmitida extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Locking otimista: ver {@code VersaoGuard}. */
    @Version
    @Column(nullable = false)
    private Long version;

    /**
     * Pagamento da nota (#303), com no máximo uma por pagamento. Nulo nas notas do registro manual, que são únicas por
     * paciente e competência (índice parcial da V67).
     */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pagamento_id")
    private Pagamento pagamento;

    /** {@code RASCUNHO} ou {@code EMITIDA}; só a nota de um pagamento pode ser rascunho. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SituacaoNotaFiscal situacao = SituacaoNotaFiscal.EMITIDA;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "paciente_id", nullable = false)
    private Paciente paciente;

    /**
     * Competência fiscal da nota, armazenada como o primeiro dia do mês para
     * permitir ordenação e comparação ({@code MM/AAAA} na API).
     */
    @Column(nullable = false)
    private LocalDate competencia;

    @Column(name = "numero_nota", length = 60)
    private String numeroNota;

    /** Nula só no rascunho. */
    @Column(name = "data_emissao")
    private LocalDate dataEmissao;

    @Column(precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(columnDefinition = "TEXT")
    private String observacoes;

    @Column(name = "link_arquivo", length = 2048)
    private String linkArquivo;

    /** Cópia dos dados que foram para a nota; nula nas do registro manual. */
    @Embedded
    private DadosNotaFiscal dados;

    public NotaFiscalEmitida() {}

    public Long getId() {
        return id;
    }

    public Long getVersion() {
        return version;
    }

    public Pagamento getPagamento() {
        return pagamento;
    }

    public void setPagamento(Pagamento pagamento) {
        this.pagamento = pagamento;
    }

    public SituacaoNotaFiscal getSituacao() {
        return situacao;
    }

    public void setSituacao(SituacaoNotaFiscal situacao) {
        this.situacao = situacao;
    }

    public DadosNotaFiscal getDados() {
        return dados;
    }

    public void setDados(DadosNotaFiscal dados) {
        this.dados = dados;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public void setPaciente(Paciente paciente) {
        this.paciente = paciente;
    }

    public LocalDate getCompetencia() {
        return competencia;
    }

    public void setCompetencia(LocalDate competencia) {
        this.competencia = competencia;
    }

    public String getNumeroNota() {
        return numeroNota;
    }

    public void setNumeroNota(String numeroNota) {
        this.numeroNota = numeroNota;
    }

    public LocalDate getDataEmissao() {
        return dataEmissao;
    }

    public void setDataEmissao(LocalDate dataEmissao) {
        this.dataEmissao = dataEmissao;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public void setValor(BigDecimal valor) {
        this.valor = valor;
    }

    public String getObservacoes() {
        return observacoes;
    }

    public void setObservacoes(String observacoes) {
        this.observacoes = observacoes;
    }

    public String getLinkArquivo() {
        return linkArquivo;
    }

    public void setLinkArquivo(String linkArquivo) {
        this.linkArquivo = linkArquivo;
    }
}
