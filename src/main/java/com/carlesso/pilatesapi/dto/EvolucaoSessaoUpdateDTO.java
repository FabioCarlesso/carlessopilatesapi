package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.EvolucaoSessao;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Edição parcial da evolução (#290): o campo ausente do corpo mantém o valor gravado, e o campo com {@code null} (ou
 * texto em branco) apaga.
 *
 * <p>É uma classe, e não um record como os demais DTOs, porque o record recebe ausente e {@code null} do mesmo jeito.
 * Aqui o Jackson só chama o setter do campo que veio no corpo, e cada setter registra a alteração a aplicar.
 */
public class EvolucaoSessaoUpdateDTO {

    private final List<Consumer<EvolucaoSessao>> alteracoes = new ArrayList<>();

    @Schema(description = "Ausente ou nulo mantém o valor gravado")
    private LocalDateTime dataHoraRegistro;

    private String exerciciosRealizados;

    private String equipamentosUtilizados;

    private String cargasMolas;

    @Min(0) @Max(10) private Integer dorAntes;

    @Min(0) @Max(10) private Integer dorDepois;

    private String relatosQueixasPaciente;

    private String respostaPaciente;

    private String intercorrencias;

    private String orientacoes;

    private String observacoesFisioterapeuta;

    @Schema(
            description =
                    "Versão recebida no GET; divergente da atual retorna 409 concurrent-modification. Ausente: sem checagem (modo legado)",
            example = "0")
    private Long version;

    /** Aplica na evolução só os campos que vieram no corpo. */
    public void aplicarEm(EvolucaoSessao evolucao) {
        alteracoes.forEach(alteracao -> alteracao.accept(evolucao));
    }

    public LocalDateTime getDataHoraRegistro() {
        return dataHoraRegistro;
    }

    public void setDataHoraRegistro(LocalDateTime dataHoraRegistro) {
        this.dataHoraRegistro = dataHoraRegistro;
        if (dataHoraRegistro != null) alteracoes.add(e -> e.setDataHoraRegistro(dataHoraRegistro));
    }

    public String getExerciciosRealizados() {
        return exerciciosRealizados;
    }

    public void setExerciciosRealizados(String exerciciosRealizados) {
        this.exerciciosRealizados = textoOuNulo(exerciciosRealizados);
        alteracoes.add(e -> e.setExerciciosRealizados(this.exerciciosRealizados));
    }

    public String getEquipamentosUtilizados() {
        return equipamentosUtilizados;
    }

    public void setEquipamentosUtilizados(String equipamentosUtilizados) {
        this.equipamentosUtilizados = textoOuNulo(equipamentosUtilizados);
        alteracoes.add(e -> e.setEquipamentosUtilizados(this.equipamentosUtilizados));
    }

    public String getCargasMolas() {
        return cargasMolas;
    }

    public void setCargasMolas(String cargasMolas) {
        this.cargasMolas = textoOuNulo(cargasMolas);
        alteracoes.add(e -> e.setCargasMolas(this.cargasMolas));
    }

    public Integer getDorAntes() {
        return dorAntes;
    }

    public void setDorAntes(Integer dorAntes) {
        this.dorAntes = dorAntes;
        alteracoes.add(e -> e.setDorAntes(dorAntes));
    }

    public Integer getDorDepois() {
        return dorDepois;
    }

    public void setDorDepois(Integer dorDepois) {
        this.dorDepois = dorDepois;
        alteracoes.add(e -> e.setDorDepois(dorDepois));
    }

    public String getRelatosQueixasPaciente() {
        return relatosQueixasPaciente;
    }

    public void setRelatosQueixasPaciente(String relatosQueixasPaciente) {
        this.relatosQueixasPaciente = textoOuNulo(relatosQueixasPaciente);
        alteracoes.add(e -> e.setRelatosQueixasPaciente(this.relatosQueixasPaciente));
    }

    public String getRespostaPaciente() {
        return respostaPaciente;
    }

    public void setRespostaPaciente(String respostaPaciente) {
        this.respostaPaciente = textoOuNulo(respostaPaciente);
        alteracoes.add(e -> e.setRespostaPaciente(this.respostaPaciente));
    }

    public String getIntercorrencias() {
        return intercorrencias;
    }

    public void setIntercorrencias(String intercorrencias) {
        this.intercorrencias = textoOuNulo(intercorrencias);
        alteracoes.add(e -> e.setIntercorrencias(this.intercorrencias));
    }

    public String getOrientacoes() {
        return orientacoes;
    }

    public void setOrientacoes(String orientacoes) {
        this.orientacoes = textoOuNulo(orientacoes);
        alteracoes.add(e -> e.setOrientacoes(this.orientacoes));
    }

    public String getObservacoesFisioterapeuta() {
        return observacoesFisioterapeuta;
    }

    public void setObservacoesFisioterapeuta(String observacoesFisioterapeuta) {
        this.observacoesFisioterapeuta = textoOuNulo(observacoesFisioterapeuta);
        alteracoes.add(e -> e.setObservacoesFisioterapeuta(this.observacoesFisioterapeuta));
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    private static String textoOuNulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto;
    }
}
