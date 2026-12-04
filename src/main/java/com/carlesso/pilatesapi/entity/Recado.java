package com.carlesso.pilatesapi.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Recado da equipe (#277): o bloco de recados da planilha da recepção. Toda a equipe lê, cria, edita e resolve; o autor
 * é o {@code criadoPor} da auditoria, e só ele ou o {@code ADMIN} exclui.
 */
@Entity
@Table(name = "recados")
public class Recado extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 500)
    private String texto;

    /** Destinatário; nulo = recado geral. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profissional_id")
    private Profissional profissional;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "paciente_id")
    private Paciente paciente;

    /** A partir de quando o recado entra no filtro por dia; nula = sempre, enquanto aberto. */
    @Column(name = "data_lembrete")
    private LocalDate dataLembrete;

    @Column(nullable = false)
    private boolean resolvido = false;

    /** E-mail de quem resolveu. */
    @Column(name = "resolvido_por")
    private String resolvidoPor;

    @Column(name = "resolvido_em")
    private LocalDateTime resolvidoEm;

    /** Duas pessoas resolvendo e editando o mesmo recado ao mesmo tempo: a segunda recebe {@code 409}. */
    @Version
    @Column(nullable = false)
    private Long version;

    public Recado() {}

    public Long getId() {
        return id;
    }

    public String getTexto() {
        return texto;
    }

    public Profissional getProfissional() {
        return profissional;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public LocalDate getDataLembrete() {
        return dataLembrete;
    }

    public boolean isResolvido() {
        return resolvido;
    }

    public String getResolvidoPor() {
        return resolvidoPor;
    }

    public LocalDateTime getResolvidoEm() {
        return resolvidoEm;
    }

    public Long getVersion() {
        return version;
    }

    /** Substitui o conteúdo do recado; não mexe na resolução. */
    public void atualizar(String texto, Profissional profissional, Paciente paciente, LocalDate dataLembrete) {
        this.texto = texto;
        this.profissional = profissional;
        this.paciente = paciente;
        this.dataLembrete = dataLembrete;
    }

    public void resolver(String por, LocalDateTime em) {
        this.resolvido = true;
        this.resolvidoPor = por;
        this.resolvidoEm = em;
    }

    /** Volta o recado a aberto, sem autoria de resolução. */
    public void reabrir() {
        this.resolvido = false;
        this.resolvidoPor = null;
        this.resolvidoEm = null;
    }
}
