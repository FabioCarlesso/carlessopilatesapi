package com.carlesso.pilatesapi.entity;

import com.carlesso.pilatesapi.entity.enums.StatusAvaliacaoPostural;
import com.carlesso.pilatesapi.entity.enums.VistaPostural;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Análise do simetrógrafo virtual. Pertence sempre a um paciente e pode estar solta (checagem rápida da postura) ou
 * vinculada a uma avaliação fisioterapêutica ou a uma reavaliação — nunca às duas (CHECK da V51). Ver #247.
 */
@Entity
@Table(name = "avaliacoes_posturais")
public class AvaliacaoPostural extends EntidadeAuditavel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "paciente_id", nullable = false)
    private Paciente paciente;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "avaliacao_fisioterapeutica_id")
    private AvaliacaoFisioterapeutica avaliacaoFisioterapeutica;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reavaliacao_id")
    private Reavaliacao reavaliacao;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private VistaPostural vista;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusAvaliacaoPostural status = StatusAvaliacaoPostural.RASCUNHO;

    /** Pontos anatômicos em coordenadas normalizadas (0 a 1, relativas à imagem), persistidos como JSONB. */
    @JdbcTypeCode(SqlTypes.JSON)
    private String landmarks;

    // Nome explícito: a naming strategy padrão converteria "linhaPrumoX" para "linha_prumox"
    @Column(name = "linha_prumo_x", precision = 6, scale = 5)
    private BigDecimal linhaPrumoX;

    @Column(precision = 10, scale = 4)
    private BigDecimal calibracaoCmPorUnidade;

    /**
     * Razão largura/altura da foto, usada para converter as coordenadas normalizadas
     * em ângulos fiéis. Quando nula, os ângulos são calculados sobre as coordenadas
     * normalizadas puras (equivalente a uma imagem quadrada).
     */
    @Column(precision = 6, scale = 4)
    private BigDecimal proporcaoImagem;

    /**
     * Content type da foto enviada; serve como marcador de "foto presente" para a API.
     * Os bytes (coluna {@code foto}) são mapeados na issue de upload da foto.
     */
    @Column(length = 100)
    private String fotoContentType;

    @Column(columnDefinition = "TEXT")
    private String observacoes;

    /** Achados da vista da análise (#256): nomes de {@code AchadoPosturalVista}. */
    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "achados", nullable = false)
    private List<String> achados = new ArrayList<>();

    @Column(nullable = false)
    private boolean ativo = true;

    public AvaliacaoPostural() {}

    public Long getId() {
        return id;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public void setPaciente(Paciente paciente) {
        this.paciente = paciente;
    }

    public Reavaliacao getReavaliacao() {
        return reavaliacao;
    }

    public void setReavaliacao(Reavaliacao reavaliacao) {
        this.reavaliacao = reavaliacao;
    }

    public AvaliacaoFisioterapeutica getAvaliacaoFisioterapeutica() {
        return avaliacaoFisioterapeutica;
    }

    public void setAvaliacaoFisioterapeutica(AvaliacaoFisioterapeutica avaliacaoFisioterapeutica) {
        this.avaliacaoFisioterapeutica = avaliacaoFisioterapeutica;
    }

    public VistaPostural getVista() {
        return vista;
    }

    public void setVista(VistaPostural vista) {
        this.vista = vista;
    }

    public StatusAvaliacaoPostural getStatus() {
        return status;
    }

    public void setStatus(StatusAvaliacaoPostural status) {
        this.status = status;
    }

    public String getLandmarks() {
        return landmarks;
    }

    public void setLandmarks(String landmarks) {
        this.landmarks = landmarks;
    }

    public BigDecimal getLinhaPrumoX() {
        return linhaPrumoX;
    }

    public void setLinhaPrumoX(BigDecimal linhaPrumoX) {
        this.linhaPrumoX = linhaPrumoX;
    }

    public BigDecimal getCalibracaoCmPorUnidade() {
        return calibracaoCmPorUnidade;
    }

    public void setCalibracaoCmPorUnidade(BigDecimal calibracaoCmPorUnidade) {
        this.calibracaoCmPorUnidade = calibracaoCmPorUnidade;
    }

    public BigDecimal getProporcaoImagem() {
        return proporcaoImagem;
    }

    public void setProporcaoImagem(BigDecimal proporcaoImagem) {
        this.proporcaoImagem = proporcaoImagem;
    }

    public String getFotoContentType() {
        return fotoContentType;
    }

    public void setFotoContentType(String fotoContentType) {
        this.fotoContentType = fotoContentType;
    }

    public String getObservacoes() {
        return observacoes;
    }

    public void setObservacoes(String observacoes) {
        this.observacoes = observacoes;
    }

    public List<String> getAchados() {
        return achados == null ? List.of() : List.copyOf(achados);
    }

    public void setAchados(List<String> achados) {
        this.achados = achados == null ? new ArrayList<>() : new ArrayList<>(achados);
    }

    public boolean isAtivo() {
        return ativo;
    }

    public void setAtivo(boolean ativo) {
        this.ativo = ativo;
    }
}
