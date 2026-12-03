package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.BloqueioAgendaOcorrenciaDTO;
import com.carlesso.pilatesapi.dto.BloqueioAgendaRequestDTO;
import com.carlesso.pilatesapi.dto.BloqueioAgendaResponseDTO;
import com.carlesso.pilatesapi.service.BloqueioAgendaService;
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
        name = "Bloqueios de agenda",
        description = "Feriados, manutenções e eventos em que o estúdio não funciona, e horários bloqueados na agenda"
                + " de um profissional (#274), avulsos ou semanais. O bloqueio é informativo: avisa a agenda, não"
                + " impede a geração de aulas nem o agendamento de sessões")
@RestController
@RequestMapping("/bloqueios")
public class BloqueioAgendaController {

    private final BloqueioAgendaService service;

    public BloqueioAgendaController(BloqueioAgendaService service) {
        this.service = service;
    }

    @Operation(
            summary = "Cadastrar bloqueio de agenda",
            description =
                    """
                    Registra um período em que o estúdio não funciona ou, com `profissionalId`, em que a agenda desse
                    profissional está bloqueada (motivo opcional). Omitir `horaInicio` e `horaFim` bloqueia o dia
                    inteiro; informar as duas bloqueia apenas a faixa de horário, em cada dia do período.
                    Com `diasSemana`, o bloqueio se repete só nesses dias, e `dataFim` pode faltar (sem fim).
                    Bloqueio do estúdio: só `ADMIN`. Bloqueio de profissional: `ADMIN`, `RECEPCAO` ou o próprio
                    `PROFISSIONAL` (só a agenda dele).""")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Bloqueio criado com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Motivo vazio no bloqueio do estúdio, período invertido, avulso sem dataFim, faixa de"
                        + " horário inválida, hora informada pela metade, ou FERIADO de profissional ou recorrente"),
        @ApiResponse(
                responseCode = "403",
                description = "Bloqueio do estúdio sem perfil ADMIN, ou profissional bloqueando a agenda de outro"),
        @ApiResponse(responseCode = "404", description = "Profissional não encontrado")
    })
    @PostMapping
    public ResponseEntity<BloqueioAgendaResponseDTO> criar(
            @RequestBody @Valid BloqueioAgendaRequestDTO dto,
            UriComponentsBuilder uriBuilder,
            Authentication autenticacao) {
        BloqueioAgendaResponseDTO response = service.criar(dto, autenticacao);
        var uri =
                uriBuilder.path("/bloqueios/{id}").buildAndExpand(response.id()).toUri();
        return ResponseEntity.created(uri).body(response);
    }

    @Operation(
            summary = "Listar bloqueios por período",
            description =
                    """
                    Retorna os bloqueios que intersectam o período, ordenados por data de início — inclusive os que
                    começam antes de `inicio` ou terminam depois de `fim`. O período é obrigatório e fechado nas duas
                    pontas, limitado a 366 dias — teto maior que os 92 dias de `GET /aulas` porque feriados são
                    conferidos para o ano inteiro de uma vez. Período sem bloqueios retorna lista vazia. O bloqueio
                    recorrente vem uma vez só, com `diasSemana`; para os dias efetivamente bloqueados, use
                    `GET /bloqueios/ocorrencias`. `profissionalId` filtra os bloqueios da agenda desse profissional.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Período ausente, invertido (início posterior ao fim) ou acima de 366 dias")
    })
    @GetMapping
    public ResponseEntity<List<BloqueioAgendaResponseDTO>> listarPorPeriodo(
            @Parameter(description = "Data inicial do período (inclusive)", required = true) @RequestParam
                    LocalDate inicio,
            @Parameter(description = "Data final do período (inclusive)", required = true) @RequestParam LocalDate fim,
            @Parameter(description = "Só os bloqueios da agenda deste profissional") @RequestParam(required = false)
                    Long profissionalId) {
        return ResponseEntity.ok(service.listarPorPeriodo(inicio, fim, profissionalId));
    }

    @Operation(
            summary = "Listar os dias bloqueados no período",
            description =
                    """
                    Um item por dia efetivamente bloqueado (#274): o bloqueio avulso de vários dias vira um item por
                    dia, e o recorrente, um item por dia da semana listado dentro da vigência. Ordenado por data e
                    hora. Com `profissionalId`, traz os bloqueios do estúdio e os desse profissional — tudo o que
                    tira um horário da agenda dele. Mesmo limite de período de `GET /bloqueios` (366 dias).""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Período ausente, invertido (início posterior ao fim) ou acima de 366 dias")
    })
    @GetMapping("/ocorrencias")
    public ResponseEntity<List<BloqueioAgendaOcorrenciaDTO>> listarOcorrencias(
            @Parameter(description = "Data inicial do período (inclusive)", required = true) @RequestParam
                    LocalDate inicio,
            @Parameter(description = "Data final do período (inclusive)", required = true) @RequestParam LocalDate fim,
            @Parameter(description = "Bloqueios do estúdio e os deste profissional") @RequestParam(required = false)
                    Long profissionalId) {
        return ResponseEntity.ok(service.listarOcorrencias(inicio, fim, profissionalId));
    }

    @Operation(summary = "Buscar bloqueio por ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Bloqueio encontrado"),
        @ApiResponse(responseCode = "404", description = "Bloqueio não encontrado")
    })
    @GetMapping("/{id}")
    public ResponseEntity<BloqueioAgendaResponseDTO> buscar(
            @Parameter(description = "ID do bloqueio") @PathVariable Long id) {
        return ResponseEntity.ok(service.buscarPorId(id));
    }

    @Operation(
            summary = "Atualizar bloqueio de agenda",
            description = "Substituição completa: a faixa de horário é removida se `horaInicio`/`horaFim` vierem "
                    + "ausentes, voltando o bloqueio para dia inteiro. Encerrar um bloqueio recorrente é informar"
                    + " `dataFim`. Mesmas regras de papel do cadastro, aplicadas ao bloqueio antes e depois da edição.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Bloqueio atualizado com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Motivo vazio no bloqueio do estúdio, período invertido, avulso sem dataFim, faixa de"
                        + " horário inválida, hora informada pela metade, ou FERIADO de profissional ou recorrente"),
        @ApiResponse(
                responseCode = "403",
                description = "Bloqueio do estúdio sem perfil ADMIN, ou profissional alterando a agenda de outro"),
        @ApiResponse(responseCode = "404", description = "Bloqueio ou profissional não encontrado")
    })
    @PutMapping("/{id}")
    public ResponseEntity<BloqueioAgendaResponseDTO> atualizar(
            @Parameter(description = "ID do bloqueio") @PathVariable Long id,
            @RequestBody @Valid BloqueioAgendaRequestDTO dto,
            Authentication autenticacao) {
        return ResponseEntity.ok(service.atualizar(id, dto, autenticacao));
    }

    @Operation(
            summary = "Excluir bloqueio de agenda",
            description = "Remove o bloqueio permanentemente. Não afeta aulas ou sessões já registradas no período — "
                    + "o bloqueio nunca as impediu. Mesmas regras de papel do cadastro.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Bloqueio excluído com sucesso"),
        @ApiResponse(
                responseCode = "403",
                description = "Bloqueio do estúdio sem perfil ADMIN, ou profissional excluindo bloqueio de outro"),
        @ApiResponse(responseCode = "404", description = "Bloqueio não encontrado")
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(
            @Parameter(description = "ID do bloqueio") @PathVariable Long id, Authentication autenticacao) {
        service.excluir(id, autenticacao);
        return ResponseEntity.noContent().build();
    }
}
