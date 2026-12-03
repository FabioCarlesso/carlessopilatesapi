package com.carlesso.pilatesapi.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Correção de um pagamento já pago (#267): o antes e o depois de valor, pacote e fim do período, com motivo e autor.
 * Log de inclusão, como os contatos de cobrança: não há edição nem exclusão.
 */
@Entity
@Table(name = "pagamento_correcoes")
public class PagamentoCorrecao {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "pagamento_id", nullable = false)
    private Pagamento pagamento;

    @Column(name = "valor_anterior", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorAnterior;

    @Column(name = "valor_novo", nullable = false, precision = 10, scale = 2)
    private BigDecimal valorNovo;

    @Column(name = "aulas_anterior", nullable = false)
    private int aulasAnterior;

    @Column(name = "aulas_novo", nullable = false)
    private int aulasNovo;

    @Column(name = "periodo_fim_anterior", nullable = false)
    private LocalDate periodoFimAnterior;

    @Column(name = "periodo_fim_novo", nullable = false)
    private LocalDate periodoFimNovo;

    @Column(name = "aulas_removidas", nullable = false)
    private int aulasRemovidas;

    @Column(nullable = false, length = 500)
    private String motivo;

    @Column(name = "registrado_por", nullable = false)
    private String registradoPor;

    @Column(name = "registrado_em", nullable = false)
    private LocalDateTime registradoEm;

    public PagamentoCorrecao() {}

    public Long getId() {
        return id;
    }

    public Pagamento getPagamento() {
        return pagamento;
    }

    public void setPagamento(Pagamento pagamento) {
        this.pagamento = pagamento;
    }

    public BigDecimal getValorAnterior() {
        return valorAnterior;
    }

    public void setValorAnterior(BigDecimal valorAnterior) {
        this.valorAnterior = valorAnterior;
    }

    public BigDecimal getValorNovo() {
        return valorNovo;
    }

    public void setValorNovo(BigDecimal valorNovo) {
        this.valorNovo = valorNovo;
    }

    public int getAulasAnterior() {
        return aulasAnterior;
    }

    public void setAulasAnterior(int aulasAnterior) {
        this.aulasAnterior = aulasAnterior;
    }

    public int getAulasNovo() {
        return aulasNovo;
    }

    public void setAulasNovo(int aulasNovo) {
        this.aulasNovo = aulasNovo;
    }

    public LocalDate getPeriodoFimAnterior() {
        return periodoFimAnterior;
    }

    public void setPeriodoFimAnterior(LocalDate periodoFimAnterior) {
        this.periodoFimAnterior = periodoFimAnterior;
    }

    public LocalDate getPeriodoFimNovo() {
        return periodoFimNovo;
    }

    public void setPeriodoFimNovo(LocalDate periodoFimNovo) {
        this.periodoFimNovo = periodoFimNovo;
    }

    public int getAulasRemovidas() {
        return aulasRemovidas;
    }

    public void setAulasRemovidas(int aulasRemovidas) {
        this.aulasRemovidas = aulasRemovidas;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }

    public String getRegistradoPor() {
        return registradoPor;
    }

    public void setRegistradoPor(String registradoPor) {
        this.registradoPor = registradoPor;
    }

    public LocalDateTime getRegistradoEm() {
        return registradoEm;
    }

    public void setRegistradoEm(LocalDateTime registradoEm) {
        this.registradoEm = registradoEm;
    }
}
