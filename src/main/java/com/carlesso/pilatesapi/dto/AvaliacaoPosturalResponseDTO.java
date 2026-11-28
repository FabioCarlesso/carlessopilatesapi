package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.AvaliacaoPostural;
import com.carlesso.pilatesapi.entity.enums.StatusAvaliacaoPostural;
import com.carlesso.pilatesapi.entity.enums.VistaPostural;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "Análise postural com os pontos marcados e as métricas calculadas pelo sistema")
public record AvaliacaoPosturalResponseDTO(
        Long id,
        @Schema(description = "Paciente dono da análise") Long pacienteId,
        @Schema(description = "Avaliação fisioterapêutica vinculada; nulo na análise solta ou de reavaliação")
                Long avaliacaoFisioterapeuticaId,
        @Schema(description = "Reavaliação vinculada; nulo na análise solta ou de avaliação") Long reavaliacaoId,
        VistaPostural vista,
        StatusAvaliacaoPostural status,
        BigDecimal linhaPrumoX,
        BigDecimal calibracaoCmPorUnidade,
        BigDecimal proporcaoImagem,
        String observacoes,
        @Schema(description = "Achados posturais da vista (#256), na ordem em que foram marcados") List<String> achados,
        @Schema(description = "Indica se a foto já foi enviada") boolean temFoto,
        List<LandmarkDTO> landmarks,
        MetricasPosturaisDTO metricas,
        LocalDateTime dataCriacao,
        LocalDateTime dataAtualizacao,
        @Schema(description = "E-mail de quem criou o registro; \"system\" para processos automáticos")
                String criadoPor,
        @Schema(description = "E-mail de quem fez a última alteração; nulo enquanto não houver alteração")
                String alteradoPor) {

    public static AvaliacaoPosturalResponseDTO from(
            AvaliacaoPostural a, List<LandmarkDTO> landmarks, MetricasPosturaisDTO metricas) {
        return new AvaliacaoPosturalResponseDTO(
                a.getId(),
                a.getPaciente().getId(),
                a.getAvaliacaoFisioterapeutica() != null
                        ? a.getAvaliacaoFisioterapeutica().getId()
                        : null,
                a.getReavaliacao() != null ? a.getReavaliacao().getId() : null,
                a.getVista(),
                a.getStatus(),
                a.getLinhaPrumoX(),
                a.getCalibracaoCmPorUnidade(),
                a.getProporcaoImagem(),
                a.getObservacoes(),
                a.getAchados(),
                a.getFotoContentType() != null,
                landmarks,
                metricas,
                a.getDataCriacao(),
                a.getDataAtualizacao(),
                a.getCriadoPor(),
                a.getAlteradoPor());
    }
}
