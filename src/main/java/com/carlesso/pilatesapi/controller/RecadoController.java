package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.RecadoRequestDTO;
import com.carlesso.pilatesapi.dto.RecadoResponseDTO;
import com.carlesso.pilatesapi.dto.SituacaoRecado;
import com.carlesso.pilatesapi.service.RecadoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

@Tag(
        name = "Recados",
        description = "Recados da equipe (#277), com destinatário, paciente e lembrete opcionais. Toda a equipe lê,"
                + " cria, edita e resolve; só o autor ou o ADMIN exclui")
@RestController
@RequestMapping("/recados")
public class RecadoController {

    private final RecadoService service;

    public RecadoController(RecadoService service) {
        this.service = service;
    }

    @Operation(
            summary = "Listar recados",
            description =
                    """
                    Abertos primeiro; dentro de cada situação, os de lembrete mais próximo e depois os mais novos.
                    `situacao` ausente vale `ABERTO`. `profissionalId` traz só os recados desse destinatário, sem os
                    gerais. `data` traz os recados sem lembrete e os com lembrete até essa data, inclusive: o recado
                    "Gabi retorna 09/12" com lembrete em 09/12 aparece a partir de 09/12.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada, possivelmente vazia"),
        @ApiResponse(responseCode = "400", description = "`situacao` ou `data` inválida")
    })
    @GetMapping
    public ResponseEntity<List<RecadoResponseDTO>> listar(
            @Parameter(description = "ABERTO (padrão), RESOLVIDO ou TODOS") @RequestParam(required = false)
                    SituacaoRecado situacao,
            @Parameter(description = "Só os recados deste destinatário") @RequestParam(required = false)
                    Long profissionalId,
            @Parameter(description = "Só os recados deste paciente") @RequestParam(required = false) Long pacienteId,
            @Parameter(description = "Recados sem lembrete e com lembrete até esta data")
                    @RequestParam(required = false)
                    LocalDate data) {
        return ResponseEntity.ok(service.listar(situacao, profissionalId, pacienteId, data));
    }

    @Operation(summary = "Buscar recado por ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Recado encontrado"),
        @ApiResponse(responseCode = "404", description = "Recado não encontrado")
    })
    @GetMapping("/{id}")
    public ResponseEntity<RecadoResponseDTO> buscar(@Parameter(description = "ID do recado") @PathVariable Long id) {
        return ResponseEntity.ok(service.buscarPorId(id));
    }

    @Operation(summary = "Criar recado", description = "Nasce aberto. O autor é o usuário autenticado.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Recado criado"),
        @ApiResponse(responseCode = "400", description = "`texto` vazio ou acima de 500 caracteres"),
        @ApiResponse(responseCode = "404", description = "Profissional ou paciente não encontrado")
    })
    @PostMapping
    public ResponseEntity<RecadoResponseDTO> criar(
            @RequestBody @Valid RecadoRequestDTO dto, UriComponentsBuilder uriBuilder) {
        RecadoResponseDTO response = service.criar(dto);
        var uri = uriBuilder.path("/recados/{id}").buildAndExpand(response.id()).toUri();
        return ResponseEntity.created(uri).body(response);
    }

    @Operation(
            summary = "Editar recado",
            description = "Substituição completa do texto, do destinatário, do paciente e do lembrete: o campo ausente"
                    + " é apagado. Não muda a resolução.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Recado atualizado"),
        @ApiResponse(responseCode = "400", description = "`texto` vazio ou acima de 500 caracteres"),
        @ApiResponse(responseCode = "404", description = "Recado, profissional ou paciente não encontrado"),
        @ApiResponse(responseCode = "409", description = "Recado alterado por outra operação simultânea")
    })
    @PutMapping("/{id}")
    public ResponseEntity<RecadoResponseDTO> atualizar(
            @Parameter(description = "ID do recado") @PathVariable Long id, @RequestBody @Valid RecadoRequestDTO dto) {
        return ResponseEntity.ok(service.atualizar(id, dto));
    }

    @Operation(summary = "Resolver recado", description = "Grava quem resolveu e quando.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Recado resolvido"),
        @ApiResponse(responseCode = "404", description = "Recado não encontrado"),
        @ApiResponse(responseCode = "409", description = "Recado já resolvido, ou alterado ao mesmo tempo")
    })
    @PatchMapping("/{id}/resolver")
    public ResponseEntity<RecadoResponseDTO> resolver(
            @Parameter(description = "ID do recado") @PathVariable Long id, Authentication autenticacao) {
        return ResponseEntity.ok(service.resolver(id, autenticacao.getName()));
    }

    @Operation(summary = "Reabrir recado", description = "Volta a aberto e limpa quem resolveu e quando.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Recado reaberto"),
        @ApiResponse(responseCode = "404", description = "Recado não encontrado"),
        @ApiResponse(responseCode = "409", description = "Recado já aberto, ou alterado ao mesmo tempo")
    })
    @PatchMapping("/{id}/reabrir")
    public ResponseEntity<RecadoResponseDTO> reabrir(@Parameter(description = "ID do recado") @PathVariable Long id) {
        return ResponseEntity.ok(service.reabrir(id));
    }

    @Operation(summary = "Excluir recado", description = "Exclusão física, só pelo autor ou pelo ADMIN.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Recado excluído"),
        @ApiResponse(responseCode = "403", description = "Quem exclui não é o autor nem ADMIN"),
        @ApiResponse(responseCode = "404", description = "Recado não encontrado")
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(
            @Parameter(description = "ID do recado") @PathVariable Long id, Authentication autenticacao) {
        service.excluir(id, autenticacao);
        return ResponseEntity.noContent().build();
    }
}
