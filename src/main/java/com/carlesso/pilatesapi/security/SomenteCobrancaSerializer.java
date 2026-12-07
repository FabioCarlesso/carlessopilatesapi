package com.carlesso.pilatesapi.security;

import com.carlesso.pilatesapi.entity.enums.Role;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

/**
 * Escreve o valor só para quem acessa cobranças (o {@code COBRANCA} do {@code SecurityConfig}); para os demais, e sem
 * usuário autenticado, escreve {@code null} (#286). Fica na serialização para valer em toda rota que devolve o campo,
 * inclusive aninhado em outro DTO, sem cada serviço precisar conhecer o usuário.
 */
public class SomenteCobrancaSerializer extends ValueSerializer<Enum<?>> {

    private static final Set<String> AUTORIDADES =
            Set.of("ROLE_" + Role.ADMIN.name(), "ROLE_" + Role.RECEPCAO.name(), "ROLE_" + Role.FINANCEIRO.name());

    @Override
    public void serialize(Enum<?> valor, JsonGenerator gerador, SerializationContext contexto) {
        if (acessaCobrancas()) {
            gerador.writeString(valor.name());
        } else {
            gerador.writeNull();
        }
    }

    private static boolean acessaCobrancas() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        return autenticacao != null
                && autenticacao.getAuthorities().stream().anyMatch(a -> AUTORIDADES.contains(a.getAuthority()));
    }
}
