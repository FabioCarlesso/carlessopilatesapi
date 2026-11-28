package com.carlesso.pilatesapi.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.carlesso.pilatesapi.dto.RoleResponseDTO;
import com.carlesso.pilatesapi.dto.UserAlterarSenhaRequestDTO;
import com.carlesso.pilatesapi.dto.UserRequestDTO;
import com.carlesso.pilatesapi.dto.UserResponseDTO;
import com.carlesso.pilatesapi.dto.UserUpdateDTO;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.service.CustomUserDetailsService;
import com.carlesso.pilatesapi.service.JwtService;
import com.carlesso.pilatesapi.service.UserService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@WebMvcTest(UserController.class)
@AutoConfigureMockMvc(addFilters = false)
class UserControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserService service;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService customUserDetailsService;

    @Autowired
    private ObjectMapper mapper;

    private UserResponseDTO response() {
        return new UserResponseDTO(1L, "João Silva", "joao@email.com", List.of(Role.RECEPCAO), true, null, null, null);
    }

    private Authentication adminAuth() {
        return new UsernamePasswordAuthenticationToken(
                "admin@email.com", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
    }

    private Authentication userAuth(String email) {
        return new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_RECEPCAO")));
    }

    @Test
    void criar_deveRetornar201ComLocation() throws Exception {
        var request = new UserRequestDTO("João Silva", "joao@email.com", "senha1234", Set.of(Role.RECEPCAO), null);
        when(service.criar(any())).thenReturn(response());

        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.email").value("joao@email.com"))
                .andExpect(jsonPath("$.roles[0]").value("RECEPCAO"))
                .andExpect(jsonPath("$.ativo").value(true));
    }

    @Test
    void criar_comEmailDuplicado_deveRetornar409() throws Exception {
        var request = new UserRequestDTO("João Silva", "joao@email.com", "senha1234", Set.of(Role.RECEPCAO), null);
        when(service.criar(any())).thenThrow(new ConflictException("E-mail já cadastrado"));

        mvc.perform(post("/users").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("E-mail já cadastrado"));
    }

    @Test
    // Security filters are disabled via @AutoConfigureMockMvc(addFilters = false); auth is covered by
    // SecurityIntegrationTest
    void listarRoles_deveRetornar200ComTodasAsRoles() throws Exception {
        var roles = List.of(new RoleResponseDTO("ADMIN", "Administrador"), new RoleResponseDTO("RECEPCAO", "Recepção"));
        when(service.listarRoles()).thenReturn(roles);

        mvc.perform(get("/users/roles"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(roles.size()))
                .andExpect(jsonPath("$[?(@.value == 'ADMIN')].label").value("Administrador"))
                .andExpect(jsonPath("$[?(@.value == 'RECEPCAO')].label").value("Recepção"));
    }

    @Test
    void listar_deveRetornar200ComPagina() throws Exception {
        var page = new PageImpl<>(List.of(response()), PageRequest.of(0, 10), 1);
        when(service.listar(any())).thenReturn(page);

        mvc.perform(get("/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value("joao@email.com"))
                .andExpect(jsonPath("$.content[0].ativo").value(true));
    }

    @Test
    void buscar_comIdExistente_deveRetornar200() throws Exception {
        when(service.buscarPorId(1L)).thenReturn(response());

        mvc.perform(get("/users/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.ativo").value(true));
    }

    @Test
    void buscar_comIdInexistente_deveRetornar404() throws Exception {
        when(service.buscarPorId(anyLong())).thenThrow(new ResourceNotFoundException("Usuário não encontrado: 99"));

        mvc.perform(get("/users/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Usuário não encontrado: 99"));
    }

    @Test
    void atualizar_comDadosValidos_deveRetornar200() throws Exception {
        var dto = new UserUpdateDTO("Novo Nome", null, null, null, null, null);
        var updated =
                new UserResponseDTO(1L, "Novo Nome", "joao@email.com", List.of(Role.RECEPCAO), true, null, null, null);
        when(service.atualizar(eq(1L), any(), anyString())).thenReturn(updated);

        mvc.perform(put("/users/1")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Novo Nome"));
    }

    @Test
    void atualizar_adminAlterandoProprioRole_deveRetornar422() throws Exception {
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(service.atualizar(eq(1L), any(), anyString()))
                .thenThrow(new BusinessException("Não é possível alterar o próprio perfil de acesso"));

        mvc.perform(put("/users/1")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não é possível alterar o próprio perfil de acesso"));
    }

    @Test
    void inativar_comIdValido_deveRetornar204() throws Exception {
        doNothing().when(service).inativar(eq(1L), anyString());

        mvc.perform(patch("/users/1/inativar").principal(adminAuth())).andExpect(status().isNoContent());

        verify(service).inativar(eq(1L), anyString());
    }

    @Test
    void inativar_contaPropriaAdmin_deveRetornar422() throws Exception {
        doThrow(new BusinessException("Não é possível inativar a própria conta"))
                .when(service)
                .inativar(eq(1L), anyString());

        mvc.perform(patch("/users/1/inativar").principal(adminAuth()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não é possível inativar a própria conta"));
    }

    @Test
    void inativar_comIdInexistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Usuário não encontrado: 99"))
                .when(service)
                .inativar(eq(99L), anyString());

        mvc.perform(patch("/users/99/inativar").principal(adminAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Usuário não encontrado: 99"));
    }

    @Test
    void inativar_ultimoAdmin_deveRetornar422() throws Exception {
        doThrow(new BusinessException("Não é possível inativar o último administrador ativo"))
                .when(service)
                .inativar(eq(2L), anyString());

        mvc.perform(patch("/users/2/inativar").principal(adminAuth()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não é possível inativar o último administrador ativo"));
    }

    @Test
    void inativarPorDelete_continuaRespondendo204() throws Exception {
        doNothing().when(service).inativar(eq(1L), anyString());

        mvc.perform(delete("/users/1").principal(adminAuth())).andExpect(status().isNoContent());

        verify(service).inativar(eq(1L), anyString());
    }

    @Test
    void inativarPorDelete_contaPropriaAdmin_deveRetornar422ComAMesmaMensagem() throws Exception {
        doThrow(new BusinessException("Não é possível inativar a própria conta"))
                .when(service)
                .inativar(eq(1L), anyString());

        mvc.perform(delete("/users/1").principal(adminAuth()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não é possível inativar a própria conta"));
    }

    @Test
    void ativar_comIdValido_deveRetornar204() throws Exception {
        doNothing().when(service).ativar(eq(1L), anyString());

        mvc.perform(patch("/users/1/ativar").principal(adminAuth())).andExpect(status().isNoContent());

        verify(service).ativar(eq(1L), anyString());
    }

    @Test
    void ativar_comIdInexistente_deveRetornar404() throws Exception {
        doThrow(new ResourceNotFoundException("Usuário não encontrado: 99"))
                .when(service)
                .ativar(eq(99L), anyString());

        mvc.perform(patch("/users/99/ativar").principal(adminAuth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Usuário não encontrado: 99"));
    }

    @Test
    void alterarSenha_comDadosValidos_deveRetornar204() throws Exception {
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "novaSenha123");
        doNothing().when(service).alterarSenha(eq("user@email.com"), any());

        mvc.perform(put("/users/me/senha")
                        .principal(userAuth("user@email.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isNoContent());

        verify(service).alterarSenha(eq("user@email.com"), any());
    }

    @Test
    void alterarSenha_comSenhaAtualIncorreta_deveRetornar422() throws Exception {
        var dto = new UserAlterarSenhaRequestDTO("errada1234", "novaSenha123", "novaSenha123");
        doThrow(new BusinessException("Senha atual incorreta")).when(service).alterarSenha(eq("user@email.com"), any());

        mvc.perform(put("/users/me/senha")
                        .principal(userAuth("user@email.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Senha atual incorreta"));
    }

    @Test
    void alterarSenha_comConfirmacaoDivergente_deveRetornar422() throws Exception {
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "outra123Senha");
        doThrow(new BusinessException("Confirmação de senha não confere"))
                .when(service)
                .alterarSenha(eq("user@email.com"), any());

        mvc.perform(put("/users/me/senha")
                        .principal(userAuth("user@email.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Confirmação de senha não confere"));
    }

    @Test
    void alterarSenha_reutilizandoSenhaAtual_deveRetornar422() throws Exception {
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "senhaAtual1", "senhaAtual1");
        doThrow(new BusinessException("A nova senha deve ser diferente da senha atual"))
                .when(service)
                .alterarSenha(eq("user@email.com"), any());

        mvc.perform(put("/users/me/senha")
                        .principal(userAuth("user@email.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("A nova senha deve ser diferente da senha atual"));
    }

    @Test
    void alterarSenha_comNovaSenhaCurta_deveRetornar400() throws Exception {
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "curta", "curta");

        mvc.perform(put("/users/me/senha")
                        .principal(userAuth("user@email.com"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isBadRequest());

        verify(service, never()).alterarSenha(anyString(), any());
    }

    @Test
    void atualizar_rebaixandoUltimoAdmin_deveRetornar422() throws Exception {
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(service.atualizar(eq(2L), any(), anyString()))
                .thenThrow(new BusinessException("Não é possível rebaixar o último administrador ativo"));

        mvc.perform(put("/users/2")
                        .principal(adminAuth())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(dto)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Não é possível rebaixar o último administrador ativo"));
    }
}
