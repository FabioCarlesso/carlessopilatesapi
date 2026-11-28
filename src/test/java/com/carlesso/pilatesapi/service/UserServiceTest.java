package com.carlesso.pilatesapi.service;

import static java.util.List.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carlesso.pilatesapi.dto.RoleResponseDTO;
import com.carlesso.pilatesapi.dto.UserAlterarSenhaRequestDTO;
import com.carlesso.pilatesapi.dto.UserRequestDTO;
import com.carlesso.pilatesapi.dto.UserResponseDTO;
import com.carlesso.pilatesapi.dto.UserUpdateDTO;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.UserRepository;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository repository;

    @Mock
    private ProfissionalRepository profissionalRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService service;

    private User usuario(Long id, String email, Role role) {
        User u = new User();
        u.setName("Usuário Teste");
        u.setEmail(email);
        u.setPassword("hash");
        u.setRoles(Set.of(role));
        setId(u, id);
        return u;
    }

    private void setId(User u, Long id) {
        try {
            var field = User.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(u, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void listarRoles_deveOmitirPapelPacienteReservado() {
        assertThat(service.listarRoles())
                .extracting(RoleResponseDTO::value)
                .containsExactly("ADMIN", "PROFISSIONAL", "RECEPCAO", "FINANCEIRO");
    }

    @Test
    void criar_comEmailNovo_deveRetornarResponseDTO() {
        var dto = new UserRequestDTO("Ana", "ana@email.com", "senha123", Set.of(Role.RECEPCAO), null);
        User saved = usuario(1L, "ana@email.com", Role.RECEPCAO);
        when(repository.existsByEmail("ana@email.com")).thenReturn(false);
        when(passwordEncoder.encode("senha123")).thenReturn("hash");
        when(repository.saveAndFlush(any())).thenReturn(saved);

        UserResponseDTO response = service.criar(dto);

        assertThat(response.email()).isEqualTo("ana@email.com");
        assertThat(response.roles()).containsExactly(Role.RECEPCAO);
        assertThat(response.ativo()).isTrue();
    }

    @Test
    void criar_comEmailDuplicado_deveLancarConflictException() {
        var dto = new UserRequestDTO("Ana", "ana@email.com", "senha123", Set.of(Role.RECEPCAO), null);
        when(repository.existsByEmail("ana@email.com")).thenReturn(true);

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(ConflictException.class)
                .hasMessage("E-mail já cadastrado");
    }

    @Test
    void criar_deveNormalizarEmail() {
        var dto = new UserRequestDTO("Ana", "ANA@EMAIL.COM", "senha123", Set.of(Role.RECEPCAO), null);
        User saved = usuario(1L, "ana@email.com", Role.RECEPCAO);
        when(repository.existsByEmail("ana@email.com")).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("hash");
        when(repository.saveAndFlush(any())).thenReturn(saved);

        service.criar(dto);

        verify(repository).existsByEmail("ana@email.com");
    }

    @Test
    void buscarPorId_comIdExistente_deveRetornarResponseDTO() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        when(repository.findById(1L)).thenReturn(Optional.of(u));

        UserResponseDTO response = service.buscarPorId(1L);

        assertThat(response.id()).isEqualTo(1L);
    }

    @Test
    void buscarPorId_comIdInexistente_deveLancarResourceNotFoundException() {
        when(repository.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void atualizar_comDadosValidos_deveRetornarResponseAtualizado() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        var dto = new UserUpdateDTO("Novo Nome", null, null, null, null, null);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(repository.saveAndFlush(any())).thenReturn(u);

        UserResponseDTO response = service.atualizar(1L, dto, "admin@email.com");

        assertThat(response.name()).isEqualTo("Novo Nome");
    }

    @Test
    void atualizar_adminAlterandoProprioRole_deveLancarBusinessException() {
        User admin = usuario(1L, "admin@email.com", Role.ADMIN);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(repository.findById(1L)).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.atualizar(1L, dto, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Não é possível alterar o próprio perfil de acesso");
    }

    @Test
    void ativar_usuarioInativo_deveSetarAtivoTrue() {
        User u = usuario(2L, "user@email.com", Role.RECEPCAO);
        u.setAtivo(false);
        when(repository.findById(2L)).thenReturn(Optional.of(u));
        when(repository.save(any())).thenReturn(u);

        service.ativar(2L, "admin@email.com");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().isAtivo()).isTrue();
    }

    @Test
    void ativar_usuarioJaAtivo_deveTerminarSemErroESemSalvar() {
        User u = usuario(2L, "user@email.com", Role.RECEPCAO);
        when(repository.findById(2L)).thenReturn(Optional.of(u));

        service.ativar(2L, "admin@email.com");

        assertThat(u.isAtivo()).isTrue();
        verify(repository, never()).save(any());
    }

    @Test
    void ativar_comIdInexistente_deveLancarResourceNotFoundException() {
        when(repository.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ativar(99L, "admin@email.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Usuário não encontrado: 99");
    }

    @Test
    void ativar_naoDeveRevogarTokens() {
        User u = usuario(2L, "user@email.com", Role.RECEPCAO);
        u.setAtivo(false);
        long tokenVersionAntes = u.getTokenVersion();
        when(repository.findById(2L)).thenReturn(Optional.of(u));

        service.ativar(2L, "admin@email.com");

        assertThat(u.getTokenVersion()).isEqualTo(tokenVersionAntes);
    }

    @Test
    void inativar_comIdValido_deveSetarAtivoFalse() {
        User u = usuario(2L, "user@email.com", Role.RECEPCAO);
        when(repository.findById(2L)).thenReturn(Optional.of(u));
        when(repository.save(any())).thenReturn(u);

        service.inativar(2L, "admin@email.com");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().isAtivo()).isFalse();
    }

    @Test
    void inativar_contaPropriaAdmin_deveLancarBusinessException() {
        User admin = usuario(1L, "admin@email.com", Role.ADMIN);
        when(repository.findById(1L)).thenReturn(Optional.of(admin));

        assertThatThrownBy(() -> service.inativar(1L, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Não é possível inativar a própria conta");

        verify(repository, never()).save(any());
    }

    @Test
    void inativar_comIdInexistente_deveLancarResourceNotFoundException() {
        when(repository.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.inativar(99L, "admin@email.com"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void inativar_usuarioJaInativo_deveSetarAtivoFalseNovamente() {
        User u = usuario(2L, "user@email.com", Role.RECEPCAO);
        u.setAtivo(false);
        when(repository.findById(2L)).thenReturn(Optional.of(u));
        when(repository.save(any())).thenReturn(u);

        service.inativar(2L, "admin@email.com");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().isAtivo()).isFalse();
    }

    @Test
    void inativar_ultimoAdmin_deveLancarBusinessException() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.findActiveByRoleForUpdate(Role.ADMIN)).thenReturn(of(admin));

        assertThatThrownBy(() -> service.inativar(2L, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Não é possível inativar o último administrador ativo");

        verify(repository, never()).save(any());
    }

    @Test
    void inativar_adminComOutroAdminAtivo_deveInativar() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        User outroAdmin = usuario(3L, "admin3@email.com", Role.ADMIN);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.findActiveByRoleForUpdate(Role.ADMIN)).thenReturn(of(admin, outroAdmin));
        when(repository.save(any())).thenReturn(admin);

        service.inativar(2L, "admin@email.com");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().isAtivo()).isFalse();
    }

    @Test
    void inativar_adminJaInativo_naoDeveValidarUltimoAdminAtivo() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        admin.setAtivo(false);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.save(any())).thenReturn(admin);

        service.inativar(2L, "admin@email.com");

        verify(repository, never()).findActiveByRoleForUpdate(Role.ADMIN);
        verify(repository).save(any());
    }

    @Test
    void atualizar_rebaixandoUltimoAdmin_deveLancarBusinessException() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.findActiveByRoleForUpdate(Role.ADMIN)).thenReturn(of(admin));

        assertThatThrownBy(() -> service.atualizar(2L, dto, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Não é possível rebaixar o último administrador ativo");

        verify(repository, never()).save(any());
    }

    @Test
    void atualizar_tirandoAdminDeUltimoAdminComOutroPapel_deveLancarBusinessException() {
        // Continuar com FINANCEIRO não conta: o que importa é o ADMIN sair do conjunto.
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        admin.setRoles(Set.of(Role.ADMIN, Role.FINANCEIRO));
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.FINANCEIRO), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.findActiveByRoleForUpdate(Role.ADMIN)).thenReturn(of(admin));

        assertThatThrownBy(() -> service.atualizar(2L, dto, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Não é possível rebaixar o último administrador ativo");
    }

    @Test
    void atualizar_acrescentandoPapelAoUltimoAdmin_naoDeveValidarRebaixamento() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.ADMIN, Role.PROFISSIONAL), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.saveAndFlush(any())).thenReturn(admin);

        service.atualizar(2L, dto, "admin@email.com");

        assertThat(admin.getRoles()).containsExactlyInAnyOrder(Role.ADMIN, Role.PROFISSIONAL);
        verify(repository, never()).findActiveByRoleForUpdate(Role.ADMIN);
    }

    @Test
    void atualizar_comPapelReservado_deveLancarBusinessException() {
        User user = usuario(2L, "user@email.com", Role.RECEPCAO);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO, Role.PACIENTE), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.atualizar(2L, dto, "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Papel indisponível para cadastro: PACIENTE");
        assertThat(user.getRoles()).containsExactly(Role.RECEPCAO);
    }

    @Test
    void criar_comPapelReservado_deveLancarBusinessException() {
        var dto = new UserRequestDTO("Paciente", "paciente@email.com", "senha123", Set.of(Role.PACIENTE), null);
        when(repository.existsByEmail("paciente@email.com")).thenReturn(false);

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Papel indisponível para cadastro: PACIENTE");
        verify(repository, never()).save(any());
    }

    @Test
    void atualizar_rebaixandoAdminComOutroAdminAtivo_deveAtualizar() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        User outroAdmin = usuario(3L, "admin3@email.com", Role.ADMIN);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.findActiveByRoleForUpdate(Role.ADMIN)).thenReturn(of(admin, outroAdmin));
        when(repository.saveAndFlush(any())).thenReturn(admin);

        UserResponseDTO response = service.atualizar(2L, dto, "admin@email.com");

        assertThat(response).isNotNull();
        verify(repository).saveAndFlush(any());
    }

    @Test
    void alterarSenha_comDadosValidos_devePersistirNovaSenhaCriptografada() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        u.setPassword("hash-atual");
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "novaSenha123");
        when(repository.findByEmail("user@email.com")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("senhaAtual1", "hash-atual")).thenReturn(true);
        when(passwordEncoder.matches("novaSenha123", "hash-atual")).thenReturn(false);
        when(passwordEncoder.encode("novaSenha123")).thenReturn("hash-novo");
        when(repository.save(any())).thenReturn(u);

        service.alterarSenha("user@email.com", dto);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getPassword()).isEqualTo("hash-novo");
        assertThat(captor.getValue().getTokenVersion()).isEqualTo(1);
    }

    @Test
    void alterarSenha_comEmailNormalizado_deveBuscarUsuario() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        u.setPassword("hash-atual");
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "novaSenha123");
        when(repository.findByEmail("user@email.com")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("senhaAtual1", "hash-atual")).thenReturn(true);
        when(passwordEncoder.matches("novaSenha123", "hash-atual")).thenReturn(false);
        when(passwordEncoder.encode("novaSenha123")).thenReturn("hash-novo");
        when(repository.save(any())).thenReturn(u);

        service.alterarSenha("USER@EMAIL.COM", dto);

        verify(repository).findByEmail("user@email.com");
    }

    @Test
    void alterarSenha_comSenhaAtualIncorreta_deveLancarBusinessException() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        u.setPassword("hash-atual");
        var dto = new UserAlterarSenhaRequestDTO("errada1234", "novaSenha123", "novaSenha123");
        when(repository.findByEmail("user@email.com")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("errada1234", "hash-atual")).thenReturn(false);

        assertThatThrownBy(() -> service.alterarSenha("user@email.com", dto))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Senha atual incorreta");

        verify(repository, never()).save(any());
    }

    @Test
    void alterarSenha_comConfirmacaoDivergente_deveLancarBusinessException() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        u.setPassword("hash-atual");
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "outraSenha123");
        when(repository.findByEmail("user@email.com")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("senhaAtual1", "hash-atual")).thenReturn(true);

        assertThatThrownBy(() -> service.alterarSenha("user@email.com", dto))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Confirmação de senha não confere");

        verify(repository, never()).save(any());
    }

    @Test
    void alterarSenha_reutilizandoSenhaAtual_deveLancarBusinessException() {
        User u = usuario(1L, "user@email.com", Role.RECEPCAO);
        u.setPassword("hash-atual");
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "senhaAtual1", "senhaAtual1");
        when(repository.findByEmail("user@email.com")).thenReturn(Optional.of(u));
        when(passwordEncoder.matches("senhaAtual1", "hash-atual")).thenReturn(true);

        assertThatThrownBy(() -> service.alterarSenha("user@email.com", dto))
                .isInstanceOf(BusinessException.class)
                .hasMessage("A nova senha deve ser diferente da senha atual");

        verify(repository, never()).save(any());
    }

    @Test
    void alterarSenha_comUsuarioInexistente_deveLancarResourceNotFoundException() {
        var dto = new UserAlterarSenhaRequestDTO("senhaAtual1", "novaSenha123", "novaSenha123");
        when(repository.findByEmail(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.alterarSenha("ghost@email.com", dto))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(repository, never()).save(any());
    }

    @Test
    void atualizar_rebaixandoAdminInativo_deveAtualizarSemValidarUltimoAdminAtivo() {
        User admin = usuario(2L, "admin2@email.com", Role.ADMIN);
        admin.setAtivo(false);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(repository.findById(2L)).thenReturn(Optional.of(admin));
        when(repository.saveAndFlush(any())).thenReturn(admin);

        UserResponseDTO response = service.atualizar(2L, dto, "admin@email.com");

        assertThat(response).isNotNull();
        verify(repository, never()).findActiveByRoleForUpdate(Role.ADMIN);
        verify(repository).saveAndFlush(any());
    }

    // ---- Vínculo com o profissional (#255) ----------------------------------

    private Profissional profissional(Long id, boolean ativo) {
        Profissional profissional = new Profissional();
        profissional.setId(id);
        profissional.setNome("Camila");
        profissional.setAtivo(ativo);
        return profissional;
    }

    @Test
    void criar_comProfissionalId_deveVincularEDevolverNoDTO() {
        var dto = new UserRequestDTO("Camila", "camila@email.com", "senha123", Set.of(Role.PROFISSIONAL), 7L);
        when(repository.existsByEmail("camila@email.com")).thenReturn(false);
        when(passwordEncoder.encode("senha123")).thenReturn("hash");
        when(profissionalRepository.findById(7L)).thenReturn(Optional.of(profissional(7L, true)));
        when(repository.existsByProfissionalIdAndIdNot(7L, null)).thenReturn(false);
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDTO response = service.criar(dto);

        assertThat(response.profissionalId()).isEqualTo(7L);
        assertThat(response.profissionalNome()).isEqualTo("Camila");
    }

    @Test
    void criar_comProfissionalIdSemPapelProfissional_deveLancarBusinessException() {
        var dto = new UserRequestDTO("Ana", "ana@email.com", "senha123", Set.of(Role.RECEPCAO), 7L);
        when(repository.existsByEmail("ana@email.com")).thenReturn(false);
        when(passwordEncoder.encode("senha123")).thenReturn("hash");

        assertThatThrownBy(() -> service.criar(dto))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("PROFISSIONAL");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void definirProfissional_inexistente_deveLancarResourceNotFoundException() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(profissionalRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.definirProfissional(1L, 99L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void definirProfissional_inativo_deveLancarBusinessException() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(profissionalRepository.findById(7L)).thenReturn(Optional.of(profissional(7L, false)));

        assertThatThrownBy(() -> service.definirProfissional(1L, 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("inativo");
    }

    @Test
    void definirProfissional_jaVinculadoAOutroUsuario_deveLancarConflictException() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(profissionalRepository.findById(7L)).thenReturn(Optional.of(profissional(7L, true)));
        when(repository.existsByProfissionalIdAndIdNot(7L, 1L)).thenReturn(true);

        assertThatThrownBy(() -> service.definirProfissional(1L, 7L)).isInstanceOf(ConflictException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void definirProfissional_null_deveRemoverOVinculo() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        u.setProfissional(profissional(7L, true));
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDTO response = service.definirProfissional(1L, null);

        assertThat(response.profissionalId()).isNull();
        assertThat(response.profissionalNome()).isNull();
    }

    @Test
    void definirProfissional_mesmoProfissional_naoConsultaNemRevalida() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        u.setProfissional(profissional(7L, false));
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDTO response = service.definirProfissional(1L, 7L);

        assertThat(response.profissionalId()).isEqualTo(7L);
        verify(profissionalRepository, never()).findById(anyLong());
    }

    @Test
    void atualizar_removendoPapelProfissional_deveRemoverOVinculo() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        u.setProfissional(profissional(7L, true));
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), null, null);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDTO response = service.atualizar(1L, dto, "admin@email.com");

        assertThat(response.profissionalId()).isNull();
    }

    @Test
    void atualizar_semProfissionalId_deveManterOVinculo() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        u.setProfissional(profissional(7L, true));
        var dto = new UserUpdateDTO("Camila N.", null, null, null, null, null);
        when(repository.findById(1L)).thenReturn(Optional.of(u));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDTO response = service.atualizar(1L, dto, "admin@email.com");

        assertThat(response.profissionalId()).isEqualTo(7L);
    }

    @Test
    void atualizar_comProfissionalIdEPapelRemovido_deveLancarBusinessException() {
        User u = usuario(1L, "camila@email.com", Role.PROFISSIONAL);
        var dto = new UserUpdateDTO(null, null, null, Set.of(Role.RECEPCAO), 7L, null);
        when(repository.findById(1L)).thenReturn(Optional.of(u));

        assertThatThrownBy(() -> service.atualizar(1L, dto, "admin@email.com")).isInstanceOf(BusinessException.class);
    }
}
