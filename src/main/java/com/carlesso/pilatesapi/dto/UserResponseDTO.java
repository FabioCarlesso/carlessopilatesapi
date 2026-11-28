package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import java.util.List;

public record UserResponseDTO(
        Long id,
        String name,
        String email,
        List<Role> roles,
        boolean ativo,
        Long version,
        Long profissionalId,
        String profissionalNome) {
    public static UserResponseDTO from(User user) {
        Profissional profissional = user.getProfissional();
        return new UserResponseDTO(
                user.getId(),
                user.getName(),
                user.getEmail(),
                // Ordem da declaração do enum, para a resposta não variar com a ordem do Set.
                user.getRoles().stream().sorted().toList(),
                user.isAtivo(),
                user.getVersion(),
                profissional == null ? null : profissional.getId(),
                profissional == null ? null : profissional.getNome());
    }
}
