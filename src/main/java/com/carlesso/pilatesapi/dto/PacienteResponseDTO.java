package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Paciente;
import java.time.LocalDate;

public record PacienteResponseDTO(
        Long id,
        String nome,
        String email,
        String cpf,
        String telefone,
        LocalDate dataNascimento,
        EnderecoDTO endereco,
        boolean ativo,
        Long version,
        boolean cpfNaNota,
        Long tomadorId,
        String tomadorNome,
        String tomadorCpfCnpj,
        Long profissionalPadraoId,
        String profissionalPadraoNome) {
    public static PacienteResponseDTO from(Paciente p) {
        return new PacienteResponseDTO(
                p.getId(),
                p.getNome(),
                p.getEmail(),
                p.getCpf(),
                p.getTelefone(),
                p.getDataNascimento(),
                EnderecoDTO.from(p.getEndereco()),
                p.isAtivo(),
                p.getVersion(),
                p.isCpfNaNota(),
                p.getTomador() == null ? null : p.getTomador().getId(),
                p.getTomador() == null ? null : p.getTomador().getNome(),
                p.getTomador() == null ? null : p.getTomador().getCpfCnpj(),
                p.getProfissionalPadrao() == null
                        ? null
                        : p.getProfissionalPadrao().getId(),
                p.getProfissionalPadrao() == null
                        ? null
                        : p.getProfissionalPadrao().getNome());
    }
}
