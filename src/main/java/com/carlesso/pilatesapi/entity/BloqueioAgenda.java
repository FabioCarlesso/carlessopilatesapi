package com.carlesso.pilatesapi.entity;

import com.carlesso.pilatesapi.entity.converter.DiasSemanaConverter;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import jakarta.persistence.*;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Período em que o estúdio não funciona: feriado, manutenção de equipamento, evento, férias coletivas.
 *
 * <p>O bloqueio é <strong>informativo</strong> (exceto o {@code FERIADO} de dia inteiro, que marca as aulas do
 * período como realizadas, #244): não impede a geração automática de aulas nem o agendamento de
 * sessões. Existem exceções legítimas — um feriado em que a turma da manhã resolve treinar — e uma recusa
 * automática obrigaria a recepção a apagar o bloqueio para registrar a exceção. O contrato é avisar, via
 * {@code GET /bloqueios}, para que a agenda mostre o conflito e a decisão continue humana.
 *
 * <p>{@code horaInicio}/{@code horaFim} ausentes significam dia inteiro. A faixa é cruzada com o {@code horario} das
 * aulas pelo calendário (issue #106), sem que o backend recuse ou marque a aula.
 *
 * <p>Desde a #274 o bloqueio pode ser da <strong>agenda de um profissional</strong> ({@code profissional} preenchido,
 * motivo opcional) e pode <strong>repetir toda semana</strong> ({@code diasSemana} preenchido): nesse caso só os dias
 * listados, entre {@code dataInicio} e {@code dataFim}, estão bloqueados, e {@code dataFim} nula significa "até ser
 * encerrado". Sem {@code diasSemana}, o bloqueio é avulso e vale para cada dia do período.
 */
// O índice (data_inicio, data_fim) vive só na V35: com ddl-auto=validate o Hibernate não confere índices, então
// declará-lo aqui não valida nada e ainda criaria uma segunda fonte de verdade para divergir da migration.
@Entity
@Table(name = "bloqueios_agenda")
public class BloqueioAgenda extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "data_inicio", nullable = false)
    private LocalDate dataInicio;

    /** Nula só no bloqueio recorrente sem fim (V59). */
    @Column(name = "data_fim")
    private LocalDate dataFim;

    @Column(name = "hora_inicio")
    private LocalTime horaInicio;

    @Column(name = "hora_fim")
    private LocalTime horaFim;

    /** Opcional no bloqueio de profissional; o do estúdio exige motivo (V59). */
    @Column(length = 200)
    private String motivo;

    /** Profissional cuja agenda está bloqueada; nulo = estúdio inteiro (#274). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profissional_id")
    private Profissional profissional;

    /** Dias da semana do bloqueio recorrente; vazio = avulso (#274). */
    @Convert(converter = DiasSemanaConverter.class)
    @Column(name = "dias_semana", length = 80)
    private Set<DayOfWeek> diasSemana = EnumSet.noneOf(DayOfWeek.class);

    /** {@code FERIADO} de dia inteiro marca as aulas do período como realizadas (#244). */
    @Column(nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private TipoBloqueio tipo = TipoBloqueio.OUTRO;

    public BloqueioAgenda() {}

    /** Dia inteiro bloqueado — a ausência de faixa de horário é o que distingue os dois tipos de bloqueio. */
    public boolean isDiaInteiro() {
        return horaInicio == null && horaFim == null;
    }

    /**
     * Feriado parcial, com horário, não marca aulas: só o de dia inteiro (#244). E só o do estúdio, avulso — a V59 já
     * impede feriado de profissional ou recorrente, e a checagem aqui é a segunda linha de defesa.
     */
    public boolean marcaAulasComoFeriado() {
        return tipo == TipoBloqueio.FERIADO && isDiaInteiro() && profissional == null && !isRecorrente();
    }

    public boolean isRecorrente() {
        return diasSemana != null && !diasSemana.isEmpty();
    }

    /**
     * O bloqueio vale nesta data: dentro do período ({@code dataFim} nula = sem fim) e, se recorrente, num dos dias da
     * semana listados.
     */
    public boolean ocorreEm(LocalDate data) {
        if (data.isBefore(dataInicio) || (dataFim != null && data.isAfter(dataFim))) {
            return false;
        }
        return !isRecorrente() || diasSemana.contains(data.getDayOfWeek());
    }

    /**
     * O bloqueio cobre o horário nesta data: ocorre no dia e, se tiver faixa, o horário cai em
     * {@code [horaInicio, horaFim)} — a mesma convenção da disponibilidade do profissional.
     */
    public boolean cobre(LocalDate data, LocalTime horario) {
        if (!ocorreEm(data)) {
            return false;
        }
        if (isDiaInteiro()) {
            return true;
        }
        return horario != null && !horario.isBefore(horaInicio) && horario.isBefore(horaFim);
    }

    public Profissional getProfissional() {
        return profissional;
    }

    public void setProfissional(Profissional profissional) {
        this.profissional = profissional;
    }

    public Set<DayOfWeek> getDiasSemana() {
        return diasSemana == null ? Collections.emptySet() : Collections.unmodifiableSet(diasSemana);
    }

    public void setDiasSemana(Set<DayOfWeek> diasSemana) {
        this.diasSemana = diasSemana == null || diasSemana.isEmpty()
                ? EnumSet.noneOf(DayOfWeek.class)
                : EnumSet.copyOf(diasSemana);
    }

    public TipoBloqueio getTipo() {
        return tipo;
    }

    public void setTipo(TipoBloqueio tipo) {
        this.tipo = tipo;
    }

    public Long getId() {
        return id;
    }

    public LocalDate getDataInicio() {
        return dataInicio;
    }

    public void setDataInicio(LocalDate dataInicio) {
        this.dataInicio = dataInicio;
    }

    public LocalDate getDataFim() {
        return dataFim;
    }

    public void setDataFim(LocalDate dataFim) {
        this.dataFim = dataFim;
    }

    public LocalTime getHoraInicio() {
        return horaInicio;
    }

    public void setHoraInicio(LocalTime horaInicio) {
        this.horaInicio = horaInicio;
    }

    public LocalTime getHoraFim() {
        return horaFim;
    }

    public void setHoraFim(LocalTime horaFim) {
        this.horaFim = horaFim;
    }

    public String getMotivo() {
        return motivo;
    }

    public void setMotivo(String motivo) {
        this.motivo = motivo;
    }
}
