package com.carlesso.pilatesapi.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * Aulas que já aconteceram no período e ainda precisam de evolução (#234, #293), com quanto do período está em dia: o
 * controle do prontuário por profissional.
 */
public record RelatorioAulasSemEvolucaoDTO(
        PeriodoDTO periodo, Filtros filtros, Resumo resumo, List<AulaSemEvolucao> aulas, LocalDateTime geradoEm) {

    @Schema(description = "Filtros aplicados; null quando o filtro não foi informado")
    public record Filtros(Long profissionalId, String profissionalNome, SituacaoAulaSemEvolucao situacao) {}

    @Schema(
            description =
                    "Totais do período e do profissional filtrado; o filtro de situação não os altera. totalAulas é o"
                            + " de pendentes (naoMarcadas + realizadasSemEvolucao); percentualEmDia é inteiro, arredondado para"
                            + " baixo, e null sem aulas")
    public record Resumo(
            long totalAulas,
            long totalConsideradas,
            long comEvolucao,
            long naoMarcadas,
            long realizadasSemEvolucao,
            Integer percentualEmDia,
            List<TotalPorProfissional> porProfissional) {}

    @Schema(
            description = "Totais por profissional, por nome, inclusive de quem está em dia; as aulas sem profissional"
                    + " definido vêm por último, com profissionalId null e profissionalNome \"Sem profissional\"."
                    + " quantidade é o total de pendentes")
    public record TotalPorProfissional(
            Long profissionalId,
            String profissionalNome,
            long quantidade,
            long totalConsideradas,
            long comEvolucao,
            long naoMarcadas,
            long realizadasSemEvolucao,
            Integer percentualEmDia) {}

    @Schema(
            description =
                    "Aula sem evolução; profissionalId e profissionalNome são null sem profissional. diasAtraso são os"
                            + " dias corridos da aula até hoje")
    public record AulaSemEvolucao(
            Long aulaId,
            LocalDate data,
            LocalTime horario,
            Long pacienteId,
            String pacienteNome,
            Long profissionalId,
            String profissionalNome,
            SituacaoAulaSemEvolucao situacao,
            long diasAtraso) {}
}
