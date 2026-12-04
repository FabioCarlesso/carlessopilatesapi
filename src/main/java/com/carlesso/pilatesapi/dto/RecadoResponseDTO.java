package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.Recado;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record RecadoResponseDTO(
        Long id,
        String texto,
        @Schema(description = "Destinatário; nulo = recado geral") Long profissionalId,
        String profissionalNome,
        Long pacienteId,
        String pacienteNome,
        LocalDate dataLembrete,
        boolean resolvido,
        @Schema(description = "E-mail de quem resolveu; nulo enquanto aberto") String resolvidoPor,
        LocalDateTime resolvidoEm,
        @Schema(description = "E-mail do autor, o único que exclui além do ADMIN") String criadoPor,
        LocalDateTime dataCriacao,
        String alteradoPor,
        LocalDateTime dataAtualizacao) {

    public static RecadoResponseDTO from(Recado recado) {
        Profissional profissional = recado.getProfissional();
        Paciente paciente = recado.getPaciente();
        return new RecadoResponseDTO(
                recado.getId(),
                recado.getTexto(),
                profissional != null ? profissional.getId() : null,
                profissional != null ? profissional.getNome() : null,
                paciente != null ? paciente.getId() : null,
                paciente != null ? paciente.getNome() : null,
                recado.getDataLembrete(),
                recado.isResolvido(),
                recado.getResolvidoPor(),
                recado.getResolvidoEm(),
                recado.getCriadoPor(),
                recado.getDataCriacao(),
                recado.getAlteradoPor(),
                recado.getDataAtualizacao());
    }
}
