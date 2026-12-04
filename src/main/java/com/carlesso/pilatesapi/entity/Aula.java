package com.carlesso.pilatesapi.entity;

import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(
        name = "aulas",
        uniqueConstraints = {@UniqueConstraint(columnNames = {"paciente_id", "data"})})
public class Aula extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "paciente_id", nullable = false)
    private Paciente paciente;

    @ManyToOne(optional = false)
    @JoinColumn(name = "pagamento_id", nullable = false)
    private Pagamento pagamento;

    @ManyToOne
    @JoinColumn(name = "profissional_id")
    private Profissional profissional;

    @Column(nullable = false)
    private LocalDate data;

    /** Nulo em aulas anteriores à #106 e nas geradas por plano sem horário. */
    private LocalTime horario;

    @Column(nullable = false)
    private boolean realizada = false;

    /** Caiu num feriado e foi marcada realizada por isso (#244): gera repasse, consome o pacote e não é falta. */
    @Column(nullable = false)
    private boolean feriado = false;

    /**
     * Data do período de ausência do paciente (#263): a aula guarda o horário dele, ocupa a vaga, consome o pacote e gera
     * repasse sobre o valor reservado, mas não houve atendimento. Nasce realizada, como a de feriado, e volta a pendente
     * quando é convertida em aula normal.
     */
    @Column(nullable = false)
    private boolean reservada = false;

    /**
     * Parte do valor da cobrança que esta aula representa (#263), base do repasse do profissional. Nulo nas aulas
     * anteriores à V57, em que o repasse divide o valor do pagamento igualmente pelas aulas dele.
     */
    @Column(name = "valor_base", precision = 10, scale = 2)
    private BigDecimal valorBase;

    /** Bloqueio que marcou a aula como feriado; é por ele que a marcação é desfeita, sem tocar em aula realizada. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "bloqueio_feriado_id")
    private BloqueioAgenda bloqueioFeriado;

    /** Confirmação da aula pela recepção (#275); toda aula nasce e volta a {@code PENDENTE}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status_confirmacao", nullable = false, length = 20)
    private StatusConfirmacao statusConfirmacao = StatusConfirmacao.PENDENTE;

    /** Só no {@code NAO_VEM} (V60): {@code REALIZADA} deixa a aula realizada; {@code REPOSICAO}, pendente de reposição. */
    @Enumerated(EnumType.STRING)
    @Column(name = "desfecho_ausencia", length = 20)
    private DesfechoAusencia desfechoAusencia;

    @Column(name = "confirmacao_observacao", length = 200)
    private String confirmacaoObservacao;

    /** E-mail de quem marcou a confirmação ou a ausência. */
    @Column(name = "confirmacao_por")
    private String confirmacaoPor;

    @Column(name = "confirmacao_em")
    private LocalDateTime confirmacaoEm;

    /** A aula é uma reposição: era pendente de reposição e foi remarcada (#275). */
    @Column(nullable = false)
    private boolean reposicao = false;

    /** Onde a aula acontece (#276); acompanha a aula no remarcar, na troca de profissional e na conversão de reserva. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ModalidadeAula modalidade = ModalidadeAula.PRESENCIAL;

    /** Observação curta da recepção na agenda (#276), como "09/12 apenas". */
    @Column(length = 200)
    private String observacao;

    /**
     * A aula tem três escritores concorrentes ({@code realizar}, {@code profissional} e {@code remarcar}) e cada um
     * grava um campo diferente da mesma linha. Sem versão, realizar e remarcar em paralelo se sobrescrevem em
     * silêncio e a aula acaba marcada como realizada numa data em que não foi ministrada — erro que segue direto
     * para o repasse do profissional, que agrupa por {@code data}.
     */
    @Version
    @Column(nullable = false)
    private Long version;

    public Aula() {}

    public Long getVersion() {
        return version;
    }

    public Long getId() {
        return id;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public void setPaciente(Paciente paciente) {
        this.paciente = paciente;
    }

    public Pagamento getPagamento() {
        return pagamento;
    }

    public void setPagamento(Pagamento pagamento) {
        this.pagamento = pagamento;
    }

    public Profissional getProfissional() {
        return profissional;
    }

    public void setProfissional(Profissional profissional) {
        this.profissional = profissional;
    }

    public LocalDate getData() {
        return data;
    }

    public void setData(LocalDate data) {
        this.data = data;
    }

    public LocalTime getHorario() {
        return horario;
    }

    public void setHorario(LocalTime horario) {
        this.horario = horario;
    }

    public boolean isRealizada() {
        return realizada;
    }

    public void setRealizada(boolean realizada) {
        this.realizada = realizada;
    }

    public boolean isFeriado() {
        return feriado;
    }

    public BloqueioAgenda getBloqueioFeriado() {
        return bloqueioFeriado;
    }

    public boolean isReservada() {
        return reservada;
    }

    /** Marca a aula como reservada (#263): realizada sem atendimento, ocupando a vaga do paciente ausente. */
    public void marcarReservada() {
        this.realizada = true;
        this.reservada = true;
    }

    /** Converte a reservada em aula normal e pendente, com o novo valor base (#263). */
    public void converterReserva(BigDecimal novoValorBase) {
        this.realizada = false;
        this.reservada = false;
        this.valorBase = novoValorBase;
    }

    public BigDecimal getValorBase() {
        return valorBase;
    }

    public void setValorBase(BigDecimal valorBase) {
        this.valorBase = valorBase;
    }

    /**
     * Marca a aula como realizada pelo feriado do {@code bloqueio}. A confirmação recomeça: com o estúdio fechado, a
     * ausência avisada perde o sentido, e a reposição pendente deixa de ser devida (#275).
     */
    public void marcarFeriado(BloqueioAgenda bloqueio) {
        reiniciarConfirmacao();
        this.realizada = true;
        this.feriado = true;
        this.bloqueioFeriado = bloqueio;
    }

    /** Desfaz a marcação de feriado: a aula volta a não realizada. */
    public void desmarcarFeriado() {
        this.realizada = false;
        this.feriado = false;
        this.bloqueioFeriado = null;
    }

    public StatusConfirmacao getStatusConfirmacao() {
        return statusConfirmacao;
    }

    public DesfechoAusencia getDesfechoAusencia() {
        return desfechoAusencia;
    }

    public String getConfirmacaoObservacao() {
        return confirmacaoObservacao;
    }

    public String getConfirmacaoPor() {
        return confirmacaoPor;
    }

    public LocalDateTime getConfirmacaoEm() {
        return confirmacaoEm;
    }

    public boolean isReposicao() {
        return reposicao;
    }

    public boolean isNaoVem() {
        return statusConfirmacao == StatusConfirmacao.NAO_VEM;
    }

    /** Ausência sem justificativa (#275): realizada sem atendimento, como a de feriado e a reservada. */
    public boolean isAusenciaRealizada() {
        return isNaoVem() && desfechoAusencia == DesfechoAusencia.REALIZADA;
    }

    /** Ausência justificada ainda não remarcada (#275). */
    public boolean isPendenteDeReposicao() {
        return isNaoVem() && desfechoAusencia == DesfechoAusencia.REPOSICAO;
    }

    /**
     * Grava a confirmação. Não mexe em {@code realizada}: o efeito do desfecho no repasse fica no serviço, que aplica a
     * mesma regra do {@code PATCH /realizar}.
     */
    public void registrarConfirmacao(
            StatusConfirmacao status, DesfechoAusencia desfecho, String observacao, String por, LocalDateTime em) {
        this.statusConfirmacao = status;
        this.desfechoAusencia = desfecho;
        this.confirmacaoObservacao = observacao;
        this.confirmacaoPor = por;
        this.confirmacaoEm = em;
    }

    /** Volta a confirmação a {@code PENDENTE}, sem desfecho nem autoria — a aula mudou de data ou virou feriado. */
    public void reiniciarConfirmacao() {
        registrarConfirmacao(StatusConfirmacao.PENDENTE, null, null, null, null);
    }

    public ModalidadeAula getModalidade() {
        return modalidade;
    }

    public String getObservacao() {
        return observacao;
    }

    /** Substitui a modalidade e a observação (#276); observação nula apaga a atual. */
    public void atualizarDetalhes(ModalidadeAula modalidade, String observacao) {
        this.modalidade = modalidade;
        this.observacao = observacao;
    }

    /** A pendente de reposição foi remarcada (#275): vira uma reposição, à espera de nova confirmação. */
    public void marcarComoReposicao() {
        reiniciarConfirmacao();
        this.reposicao = true;
    }
}
