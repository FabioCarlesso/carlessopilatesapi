package com.carlesso.pilatesapi.service;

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
import com.carlesso.pilatesapi.util.EmailNormalizer;
import com.carlesso.pilatesapi.util.LogMasker;
import com.carlesso.pilatesapi.util.VersaoGuard;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository repository;
    private final ProfissionalRepository profissionalRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(
            UserRepository repository, ProfissionalRepository profissionalRepository, PasswordEncoder passwordEncoder) {
        this.repository = repository;
        this.profissionalRepository = profissionalRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponseDTO criar(UserRequestDTO dto) {
        String email = EmailNormalizer.normalizar(dto.email());
        if (repository.existsByEmail(email)) {
            throw new ConflictException("E-mail já cadastrado");
        }

        validarPapeisDisponiveis(dto.roles());

        User user = new User();
        user.setName(dto.name());
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(dto.password()));
        user.setRoles(dto.roles());
        if (dto.profissionalId() != null) {
            vincularProfissional(user, dto.profissionalId());
        }

        User salvo = salvarComVinculo(user);
        log.info(
                "Usuário criado: userId={}, email={}, roles={}",
                salvo.getId(),
                LogMasker.email(email),
                salvo.getRoles());
        return UserResponseDTO.from(salvo);
    }

    @Transactional(readOnly = true)
    public Page<UserResponseDTO> listar(Pageable pageable) {
        return repository.findAll(pageable).map(UserResponseDTO::from);
    }

    public List<RoleResponseDTO> listarRoles() {
        return Arrays.stream(Role.values())
                .filter(Role::isVisivel)
                .map(RoleResponseDTO::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserResponseDTO buscarPorId(Long id) {
        return UserResponseDTO.from(encontrar(id));
    }

    @Transactional(readOnly = true)
    public UserResponseDTO buscarPorEmail(String email) {
        return UserResponseDTO.from(repository
                .findByEmail(EmailNormalizer.normalizar(email))
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado")));
    }

    @Transactional
    public UserResponseDTO atualizar(Long id, UserUpdateDTO dto, String currentEmail) {
        User user = encontrar(id);
        VersaoGuard.exigirVersaoAtual(dto.version(), user.getVersion(), User.class, id);

        if (dto.roles() != null) {
            validarPapeisDisponiveis(dto.roles());
            if (user.getEmail().equals(currentEmail) && !dto.roles().equals(user.getRoles())) {
                throw new BusinessException("Não é possível alterar o próprio perfil de acesso");
            }
            if (!dto.roles().contains(Role.ADMIN)) {
                validarRemocaoDeAdminAtivo(user, "Não é possível rebaixar o último administrador ativo");
            }
        }

        if (dto.email() != null) {
            String email = EmailNormalizer.normalizar(dto.email());
            if (repository.existsByEmailAndIdNot(email, id)) {
                throw new ConflictException("E-mail já cadastrado");
            }
            user.setEmail(email);
        }
        if (dto.name() != null) user.setName(dto.name());
        if (dto.password() != null) {
            aplicarNovaSenha(user, dto.password());
        }
        if (dto.roles() != null) user.setRoles(dto.roles());
        if (dto.profissionalId() != null) {
            vincularProfissional(user, dto.profissionalId());
        } else if (!user.hasRole(Role.PROFISSIONAL)) {
            // Sem o papel PROFISSIONAL o vínculo não tem sentido: removido o papel, o vínculo sai junto.
            user.setProfissional(null);
        }

        return UserResponseDTO.from(salvarComVinculo(user));
    }

    /**
     * Define ({@code profissionalId} preenchido) ou remove ({@code null}) o profissional vinculado ao usuário (#255).
     * O PUT é parcial e não distingue "ausente" de "remover"; por isso a remoção tem rota própria.
     */
    @Transactional
    public UserResponseDTO definirProfissional(Long id, Long profissionalId) {
        User user = encontrar(id);
        if (profissionalId == null) {
            user.setProfissional(null);
        } else {
            vincularProfissional(user, profissionalId);
        }
        return UserResponseDTO.from(salvarComVinculo(user));
    }

    @Transactional
    public void alterarSenha(String currentEmail, UserAlterarSenhaRequestDTO dto) {
        User user = repository
                .findByEmail(EmailNormalizer.normalizar(currentEmail))
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado"));

        if (!passwordEncoder.matches(dto.senhaAtual(), user.getPassword())) {
            throw new BusinessException("Senha atual incorreta");
        }
        if (!dto.novaSenha().equals(dto.confirmacaoNovaSenha())) {
            throw new BusinessException("Confirmação de senha não confere");
        }
        if (passwordEncoder.matches(dto.novaSenha(), user.getPassword())) {
            throw new BusinessException("A nova senha deve ser diferente da senha atual");
        }

        aplicarNovaSenha(user, dto.novaSenha());
        repository.save(user);
        log.info("Senha alterada pelo próprio usuário: userId={}", user.getId());
    }

    /**
     * Aplica uma nova senha ao usuário (encode + invalidação de JWTs emitidos
     * antes da troca via incremento de token_version), sem persistir; o
     * chamador decide quando salvar. Reaproveitado por {@code alterarSenha},
     * {@code atualizar} e pelo fluxo de redefinição de senha.
     */
    public void aplicarNovaSenha(User user, String novaSenhaPlana) {
        user.setPassword(passwordEncoder.encode(novaSenhaPlana));
        user.incrementarTokenVersion();
    }

    @Transactional
    public void inativar(Long id, String currentEmail) {
        User user = encontrar(id);
        if (user.getEmail().equals(currentEmail)) {
            throw new BusinessException("Não é possível inativar a própria conta");
        }
        validarRemocaoDeAdminAtivo(user, "Não é possível inativar o último administrador ativo");
        user.setAtivo(false);
        repository.save(user);
        log.info("Usuário inativado: userId={}, por={}", user.getId(), LogMasker.email(currentEmail));
    }

    /**
     * Reativa um usuário inativado. É idempotente: um usuário já ativo não é tocado e a chamada termina sem erro.
     * Não mexe em {@code token_version} (#211 deixou a revogação fora de escopo): enquanto o usuário esteve inativo
     * os tokens foram recusados por {@code isEnabled()}, e os que ainda não expiraram voltam a valer na reativação.
     */
    @Transactional
    public void ativar(Long id, String currentEmail) {
        User user = encontrar(id);
        if (user.isAtivo()) {
            return;
        }
        user.setAtivo(true);
        repository.save(user);
        log.info("Usuário reativado: userId={}, por={}", user.getId(), LogMasker.email(currentEmail));
    }

    private void vincularProfissional(User user, Long profissionalId) {
        if (!user.hasRole(Role.PROFISSIONAL)) {
            throw new BusinessException("Só usuário com o papel PROFISSIONAL pode ser vinculado a um profissional");
        }
        Profissional atual = user.getProfissional();
        if (atual != null && profissionalId.equals(atual.getId())) {
            return;
        }
        Profissional profissional = profissionalRepository
                .findById(profissionalId)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado: " + profissionalId));
        if (!profissional.isAtivo()) {
            throw new BusinessException("Profissional inativo não pode ser vinculado a um usuário: " + profissionalId);
        }
        if (repository.existsByProfissionalIdAndIdNot(profissionalId, user.getId())) {
            throw new ConflictException("Profissional já vinculado a outro usuário: " + profissionalId);
        }
        user.setProfissional(profissional);
    }

    // A unicidade parcial da V54 é a garantia final: dois vínculos simultâneos ao mesmo profissional passam pela
    // checagem acima, e o segundo cai aqui. Outras violações (ex.: e-mail) seguem para o handler global.
    private User salvarComVinculo(User user) {
        try {
            return repository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            String mensagem = e.getMostSpecificCause().getMessage();
            if (mensagem != null && mensagem.contains("uk_users_profissional_id")) {
                throw new ConflictException("Profissional já vinculado a outro usuário");
            }
            throw e;
        }
    }

    private void validarRemocaoDeAdminAtivo(User user, String mensagem) {
        if (user.isAtivo()
                && user.hasRole(Role.ADMIN)
                && repository.findActiveByRoleForUpdate(Role.ADMIN).size() <= 1) {
            throw new BusinessException(mensagem);
        }
    }

    // PACIENTE e futuros papéis reservados ficam fora de GET /users/roles; aceitá-los aqui criaria pela
    // porta dos fundos um acesso que o formulário administrativo não oferece.
    private void validarPapeisDisponiveis(Set<Role> roles) {
        roles.stream().filter(role -> !role.isVisivel()).findFirst().ifPresent(role -> {
            throw new BusinessException("Papel indisponível para cadastro: " + role.name());
        });
    }

    private User encontrar(Long id) {
        return repository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuário não encontrado: " + id));
    }
}
