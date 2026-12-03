package com.carlesso.pilatesapi.entity;

import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "pagamentos")
public class Pagamento extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "paciente_id", nullable = false)
    private Paciente paciente;

    @ManyToOne(optional = false)
    @JoinColumn(name = "plano_id", nullable = false)
    private Plano plano;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    private StatusPagamento status = StatusPagamento.PENDENTE;

    @Column(name = "data_pagamento")
    private LocalDate dataPagamento;

    @Column(name = "forma_pagamento", length = 20)
    @Enumerated(EnumType.STRING)
    private FormaPagamento formaPagamento;

    @Column(name = "data_vencimento", nullable = false)
    private LocalDate dataVencimento;

    @Column(name = "periodo_inicio", nullable = false)
    private LocalDate periodoInicio;

    @Column(name = "periodo_fim", nullable = false)
    private LocalDate periodoFim;

    /**
     * Tamanho do pacote de aulas desta cobrança (#262): o do plano, ou menos no mês com cobrança proporcional. Nulo só
     * antes de persistir; {@link #definirPacotePadrao()} grava o do plano quando ninguém informou outro.
     */
    @Column(name = "aulas_pacote", nullable = false)
    private Integer aulasPacote;

    /** {@code PACOTE} ou {@code COMPLEMENTO} da conversão de uma aula reservada (#263). */
    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private TipoCobranca tipo = TipoCobranca.PACOTE;

    /** Período de ausência (#263): as datas do pacote dentro dele geram aulas reservadas. Nulo sem reserva. */
    @Column(name = "reserva_inicio")
    private LocalDate reservaInicio;

    @Column(name = "reserva_fim")
    private LocalDate reservaFim;

    /**
     * Percentual do valor da sessão cobrado pela aula reservada, guardado na cobrança para que mudar a configuração não
     * altere cobranças e conversões antigas. Nulo sem reserva.
     */
    @Column(name = "percentual_reserva", precision = 5, scale = 2)
    private BigDecimal percentualReserva;

    /** Aula convertida cuja diferença esta cobrança {@code COMPLEMENTO} cobra (#263). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "aula_complemento_id")
    private Aula aulaComplemento;

    public Pagamento() {}

    public Long getId() {
        return id;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public void setPaciente(Paciente paciente) {
        this.paciente = paciente;
    }

    public Plano getPlano() {
        return plano;
    }

    public void setPlano(Plano plano) {
        this.plano = plano;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public void setValor(BigDecimal valor) {
        this.valor = valor;
    }

    public StatusPagamento getStatus() {
        return status;
    }

    public void setStatus(StatusPagamento status) {
        this.status = status;
    }

    public LocalDate getDataPagamento() {
        return dataPagamento;
    }

    public void setDataPagamento(LocalDate dataPagamento) {
        this.dataPagamento = dataPagamento;
    }

    public FormaPagamento getFormaPagamento() {
        return formaPagamento;
    }

    public void setFormaPagamento(FormaPagamento formaPagamento) {
        this.formaPagamento = formaPagamento;
    }

    public LocalDate getDataVencimento() {
        return dataVencimento;
    }

    public void setDataVencimento(LocalDate dataVencimento) {
        this.dataVencimento = dataVencimento;
    }

    public LocalDate getPeriodoInicio() {
        return periodoInicio;
    }

    public void setPeriodoInicio(LocalDate periodoInicio) {
        this.periodoInicio = periodoInicio;
    }

    public LocalDate getPeriodoFim() {
        return periodoFim;
    }

    public void setPeriodoFim(LocalDate periodoFim) {
        this.periodoFim = periodoFim;
    }

    /** Pacote desta cobrança; enquanto não foi definido, o do plano. */
    public int getAulasPacote() {
        return aulasPacote != null ? aulasPacote : plano.getTamanhoDoPacote();
    }

    public void setAulasPacote(Integer aulasPacote) {
        this.aulasPacote = aulasPacote;
    }

    public TipoCobranca getTipo() {
        return tipo;
    }

    public void setTipo(TipoCobranca tipo) {
        this.tipo = tipo;
    }

    public boolean isComplemento() {
        return tipo == TipoCobranca.COMPLEMENTO;
    }

    public LocalDate getReservaInicio() {
        return reservaInicio;
    }

    public LocalDate getReservaFim() {
        return reservaFim;
    }

    /** Define o período de ausência e o percentual; {@code null} nas datas remove a reserva. */
    public void definirReserva(LocalDate inicio, LocalDate fim, BigDecimal percentual) {
        this.reservaInicio = inicio;
        this.reservaFim = fim;
        this.percentualReserva = inicio == null ? null : percentual;
    }

    public boolean temReserva() {
        return reservaInicio != null && reservaFim != null;
    }

    /** A data cai no período de ausência da cobrança. */
    public boolean dataReservada(LocalDate data) {
        return temReserva() && !data.isBefore(reservaInicio) && !data.isAfter(reservaFim);
    }

    public BigDecimal getPercentualReserva() {
        return percentualReserva;
    }

    public void setPercentualReserva(BigDecimal percentualReserva) {
        this.percentualReserva = percentualReserva;
    }

    public Aula getAulaComplemento() {
        return aulaComplemento;
    }

    public void setAulaComplemento(Aula aulaComplemento) {
        this.aulaComplemento = aulaComplemento;
    }

    @PrePersist
    void definirPacotePadrao() {
        if (aulasPacote == null && plano != null) {
            aulasPacote = plano.getTamanhoDoPacote();
        }
    }
}
