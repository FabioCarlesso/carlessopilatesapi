package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.RoleResponseDTO;
import com.carlesso.pilatesapi.dto.UserAlterarSenhaRequestDTO;
import com.carlesso.pilatesapi.dto.UserProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.UserRequestDTO;
import com.carlesso.pilatesapi.dto.UserResponseDTO;
import com.carlesso.pilatesapi.dto.UserUpdateDTO;
import com.carlesso.pilatesapi.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

@Tag(
        name = "Usuários",
        description = "Dados do usuário autenticado e gestão administrativa de usuários. O CRUD exige role ADMIN.")
@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @Operation(
            summary = "Usuário autenticado",
            description =
                    "Requer autenticação JWT. Perfis USER e ADMIN podem acessar. Retorna dados seguros do usuário logado.")
    @GetMapping("/me")
    public ResponseEntity<UserResponseDTO> me(Authentication authentication) {
        return ResponseEntity.ok(service.buscarPorEmail(authentication.getName()));
    }

    @Operation(
            summary = "Trocar a própria senha",
            description =
                    "Requer autenticação JWT. Permite ao usuário autenticado trocar a própria senha informando a senha atual, a nova senha e a confirmação. A senha é armazenada com hash; tokens emitidos antes da troca deixam de autorizar rotas protegidas.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Senha alterada com sucesso"),
        @ApiResponse(responseCode = "400", description = "Payload inválido (campos obrigatórios ou tamanho mínimo)"),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido"),
        @ApiResponse(
                responseCode = "422",
                description = "Senha atual incorreta, confirmação não confere ou nova senha igual à atual")
    })
    @PutMapping("/me/senha")
    public ResponseEntity<Void> alterarSenha(
            @RequestBody @Valid UserAlterarSenhaRequestDTO dto, Authentication authentication) {
        service.alterarSenha(authentication.getName(), dto);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Criar usuário",
            description =
                    "Requer role ADMIN. Cria um usuário com perfil USER ou ADMIN e nunca retorna a senha. `profissionalId` opcional vincula o usuário PROFISSIONAL ao cadastro de profissional (#255).")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Usuário criado"),
        @ApiResponse(responseCode = "400", description = "Dados inválidos"),
        @ApiResponse(responseCode = "404", description = "Profissional não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description = "E-mail já cadastrado ou profissional já vinculado a outro usuário"),
        @ApiResponse(
                responseCode = "422",
                description = "Papel indisponível, vínculo sem o papel PROFISSIONAL ou profissional inativo")
    })
    @PostMapping
    public ResponseEntity<UserResponseDTO> criar(
            @RequestBody @Valid UserRequestDTO dto, UriComponentsBuilder uriBuilder) {
        UserResponseDTO response = service.criar(dto);
        var uri = uriBuilder.path("/users/{id}").buildAndExpand(response.id()).toUri();
        return ResponseEntity.status(HttpStatus.CREATED).location(uri).body(response);
    }

    @Operation(
            summary = "Listar usuários",
            description = "Requer role ADMIN. Lista usuários cadastrados com paginação, sem expor senhas.")
    @GetMapping
    public ResponseEntity<PagedModel<UserResponseDTO>> listar(
            @ParameterObject @SortDefault(sort = "name") Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(service.listar(pageable)));
    }

    @Operation(
            summary = "Listar roles disponíveis",
            description =
                    "Requer role ADMIN. Retorna todas as roles disponíveis no sistema com value e label, para uso em formulários administrativos.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista de roles retornada com sucesso"),
        @ApiResponse(responseCode = "401", description = "Token ausente ou inválido"),
        @ApiResponse(responseCode = "403", description = "Usuário sem role ADMIN")
    })
    @GetMapping("/roles")
    public ResponseEntity<List<RoleResponseDTO>> listarRoles() {
        return ResponseEntity.ok(service.listarRoles());
    }

    @Operation(
            summary = "Buscar usuário por ID",
            description = "Requer role ADMIN. Busca um usuário cadastrado sem expor senha.")
    @GetMapping("/{id}")
    public ResponseEntity<UserResponseDTO> buscar(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id) {
        return ResponseEntity.ok(service.buscarPorId(id));
    }

    @Operation(
            summary = "Atualizar usuário",
            description =
                    "Requer role ADMIN. Atualiza nome, e-mail, senha e perfil de acesso USER ou ADMIN. Admin não pode alterar o próprio role nem rebaixar o último administrador ativo. `profissionalId` vincula o usuário a um profissional (ausente: inalterado); remover o papel PROFISSIONAL remove o vínculo.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Usuário atualizado com sucesso"),
        @ApiResponse(responseCode = "400", description = "Dados inválidos"),
        @ApiResponse(responseCode = "404", description = "Usuário ou profissional não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "E-mail já cadastrado, profissional já vinculado a outro usuário, ou registro alterado por outra operação simultânea (concurrent-modification)"),
        @ApiResponse(
                responseCode = "422",
                description =
                        "Alteração do próprio perfil, rebaixamento do último administrador ativo, vínculo sem o papel PROFISSIONAL ou profissional inativo")
    })
    @PutMapping("/{id}")
    public ResponseEntity<UserResponseDTO> atualizar(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id,
            @RequestBody @Valid UserUpdateDTO dto,
            Authentication authentication) {
        return ResponseEntity.ok(service.atualizar(id, dto, authentication.getName()));
    }

    @Operation(
            summary = "Definir ou remover o profissional vinculado",
            description =
                    "Requer role ADMIN. Vincula o usuário PROFISSIONAL a um cadastro de profissional (#255), ou remove o vínculo com `profissionalId: null`. Um profissional tem no máximo um usuário.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Vínculo atualizado"),
        @ApiResponse(responseCode = "400", description = "Campo `profissionalId` ausente no corpo"),
        @ApiResponse(responseCode = "404", description = "Usuário ou profissional não encontrado"),
        @ApiResponse(responseCode = "409", description = "Profissional já vinculado a outro usuário"),
        @ApiResponse(responseCode = "422", description = "Usuário sem o papel PROFISSIONAL ou profissional inativo")
    })
    @PatchMapping("/{id}/profissional")
    public ResponseEntity<UserResponseDTO> definirProfissional(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id,
            @RequestBody UserProfissionalRequestDTO dto) {
        return ResponseEntity.ok(service.definirProfissional(id, dto.profissionalId()));
    }

    @Operation(
            summary = "Inativar usuário",
            description =
                    "Requer role ADMIN. Inativa (soft delete) um usuário cadastrado: o login passa a ser recusado e os tokens já emitidos deixam de autorizar rotas protegidas. Admin não pode inativar a própria conta nem o último administrador ativo. Inativar um usuário já inativo também responde 204.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Usuário inativado"),
        @ApiResponse(responseCode = "404", description = "Usuário não encontrado"),
        @ApiResponse(responseCode = "422", description = "Inativação da própria conta ou do último administrador ativo")
    })
    @PatchMapping("/{id}/inativar")
    public ResponseEntity<Void> inativar(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id,
            Authentication authentication) {
        service.inativar(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Reativar usuário",
            description =
                    "Requer role ADMIN. Reativa um usuário inativado, que volta a conseguir fazer login. É idempotente: reativar um usuário já ativo também responde 204.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Usuário ativo"),
        @ApiResponse(responseCode = "404", description = "Usuário não encontrado")
    })
    @PatchMapping("/{id}/ativar")
    public ResponseEntity<Void> ativar(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id,
            Authentication authentication) {
        service.ativar(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    /**
     * Mantida só por compatibilidade com clientes antigos.
     *
     * @deprecated use {@code PATCH /users/{id}/inativar}, que aplica as mesmas regras.
     */
    @Deprecated
    @Operation(
            summary = "Inativar usuário (deprecated)",
            deprecated = true,
            description =
                    "Deprecated: use PATCH /users/{id}/inativar, que tem as mesmas regras e respostas. Mantida por compatibilidade. Requer role ADMIN.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Usuário inativado"),
        @ApiResponse(responseCode = "404", description = "Usuário não encontrado"),
        @ApiResponse(responseCode = "422", description = "Inativação da própria conta ou do último administrador ativo")
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> inativarPorDelete(
            @Parameter(description = "ID do usuário", required = true) @PathVariable Long id,
            Authentication authentication) {
        return inativar(id, authentication);
    }
}
