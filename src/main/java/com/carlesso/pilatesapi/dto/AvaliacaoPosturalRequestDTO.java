package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.enums.VistaPostural;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * Criação de análise postural. O paciente é obrigatório; a avaliação fisioterapêutica e a reavaliação são opcionais e
 * mutuamente exclusivas — sem nenhuma das duas, a análise nasce solta (#247).
 */
@Schema(
        description =
                "Criação de análise postural (nasce em RASCUNHO). Solta, ou vinculada a uma avaliação fisioterapêutica ou a uma reavaliação do mesmo paciente — no máximo um dos dois vínculos")
public record AvaliacaoPosturalRequestDTO(
        @Schema(
                        description =
                                "ID do paciente dono da análise. Obrigatório na análise solta; com vínculo, ausente vale o paciente da avaliação/reavaliação (compatibilidade com o FE anterior à #247)",
                        example = "1")
                Long pacienteId,
        @Schema(description = "ID da avaliação fisioterapêutica do mesmo paciente (opcional)", example = "1")
                Long avaliacaoFisioterapeuticaId,
        @Schema(description = "ID da reavaliação do mesmo paciente (opcional)", example = "3") Long reavaliacaoId,
        @Schema(description = "Vista da foto analisada", example = "FRENTE") @NotNull VistaPostural vista,
        @Schema(
                        description =
                                "Achados posturais da vista (valores de GET /avaliacoes/opcoes, em achadosPorVista); repetidos são descartados. Achado de outra vista → 400",
                        example = "[\"ROTACAO_CERVICAL\", \"GENO_VALGO\"]")
                List<String> achados) {

    /** Criação sem achados — o formato anterior à #256. */
    public AvaliacaoPosturalRequestDTO(
            Long pacienteId, Long avaliacaoFisioterapeuticaId, Long reavaliacaoId, VistaPostural vista) {
        this(pacienteId, avaliacaoFisioterapeuticaId, reavaliacaoId, vista, null);
    }
}
