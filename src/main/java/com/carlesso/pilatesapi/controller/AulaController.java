package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.AtendimentoRequestDTO;
import com.carlesso.pilatesapi.dto.AtendimentoResponseDTO;
import com.carlesso.pilatesapi.dto.AulaDetalhesRequestDTO;
import com.carlesso.pilatesapi.dto.AulaProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.AulaRemarcacaoRequestDTO;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.dto.ConfirmacaoAulaRequestDTO;
import com.carlesso.pilatesapi.dto.ConversaoReservaRequestDTO;
import com.carlesso.pilatesapi.dto.ConversaoReservaResponseDTO;
import com.carlesso.pilatesapi.service.AtendimentoService;
import com.carlesso.pilatesapi.service.AulaService;
import com.carlesso.pilatesapi.service.ConfirmacaoAulaService;
import com.carlesso.pilatesapi.service.PagamentoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PagedModel;
import org.springframework.data.web.SortDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Aulas", description = "Consulta e controle de presença nas aulas")
@RestController
@RequestMapping("/aulas")
public class AulaController {

    private final AulaService service;
    private final AtendimentoService atendimentoService;
    private final PagamentoService pagamentoService;
    private final ConfirmacaoAulaService confirmacaoService;

    public AulaController(
            AulaService service,
            AtendimentoService atendimentoService,
            PagamentoService pagamentoService,
            ConfirmacaoAulaService confirmacaoService) {
        this.service = service;
        this.atendimentoService = atendimentoService;
        this.pagamentoService = pagamentoService;
        this.confirmacaoService = confirmacaoService;
    }

    @Operation(
            summary = "Registrar confirmação ou ausência da aula",
            description =
                    """
                    Confirmação da aula pela recepção (#275). `CONFIRMADA` e `PENDENTE` (desfazer) mudam só a
                    confirmação. `NAO_VEM` exige `desfecho`: `REALIZADA` (ausência sem justificativa) marca a aula
                    realizada, com repasse e consumo do pacote, pela regra de `PATCH /aulas/{id}/realizar`;
                    `REPOSICAO` (justificada, sem antecedência mínima) mantém a aula não realizada e pendente de
                    reposição, sem prazo, até ser remarcada. Nos dois casos a vaga do horário fica livre. Voltar de
                    `NAO_VEM` + `REALIZADA` para outro status desfaz o realizado, sem conferir a vaga. Só `ADMIN` e
                    `RECEPCAO`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Confirmação registrada"),
        @ApiResponse(
                responseCode = "400",
                description =
                        "`status` ausente, `NAO_VEM` sem `desfecho`, `desfecho` em outro status ou observação longa"),
        @ApiResponse(responseCode = "404", description = "Aula inexistente ou de paciente inativo"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "Aula de feriado ou reservada; ausência em aula com atendimento ou já realizada; aula alterada por outra operação simultânea")
    })
    @PatchMapping("/{id}/confirmacao")
    public ResponseEntity<AulaResponseDTO> confirmar(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @RequestBody @Valid ConfirmacaoAulaRequestDTO dto,
            Authentication autenticacao) {
        return ResponseEntity.ok(confirmacaoService.confirmar(id, dto, autenticacao.getName()));
    }

    @Operation(
            summary = "Registrar modalidade e observação da aula",
            description =
                    """
                    Grava a modalidade (`PRESENCIAL`, `ONLINE` ou `DOMICILIAR`) e a observação curta da aula (#276),
                    as anotações que a recepção fazia na planilha. O corpo substitui os dois campos: `observacao`
                    ausente ou em branco apaga a atual. Vale em qualquer estado da aula e não mexe em vaga, repasse
                    nem confirmação. Os dois campos acompanham a aula no remarcar, na troca de profissional e na
                    conversão de reserva. Papéis da agenda: `ADMIN`, `RECEPCAO` e `PROFISSIONAL`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Detalhes gravados"),
        @ApiResponse(
                responseCode = "400",
                description = "`modalidade` ausente ou inválida, ou `observacao` acima de 200 caracteres"),
        @ApiResponse(responseCode = "404", description = "Aula inexistente ou de paciente inativo"),
        @ApiResponse(responseCode = "409", description = "Aula alterada por outra operação simultânea")
    })
    @PatchMapping("/{id}/detalhes")
    public ResponseEntity<AulaResponseDTO> atualizarDetalhes(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @RequestBody @Valid AulaDetalhesRequestDTO dto) {
        return ResponseEntity.ok(service.atualizarDetalhes(id, dto.modalidade(), dto.observacao()));
    }

    @Operation(
            summary = "Listar reposições pendentes",
            description =
                    """
                    Aulas de pacientes ativos marcadas `NAO_VEM` + `REPOSICAO` e ainda não remarcadas (#275), da mais
                    antiga para a mais nova. Remarcar a aula a tira da lista: ela volta a `PENDENTE`, com
                    `reposicao = true`.""")
    @ApiResponse(responseCode = "200", description = "Lista retornada, possivelmente vazia")
    @GetMapping("/reposicoes-pendentes")
    public ResponseEntity<List<AulaResponseDTO>> reposicoesPendentes(
            @Parameter(description = "Filtra por paciente") @RequestParam(required = false) Long pacienteId) {
        return ResponseEntity.ok(confirmacaoService.reposicoesPendentes(pacienteId));
    }

    @Operation(
            summary = "Listar aulas por período",
            description =
                    """
                    Agenda do estúdio: todas as aulas de pacientes ativos entre `inicio` e `fim` (ambos inclusive),
                    ordenadas por data e horário (aulas sem horário no fim do dia). O período é obrigatório e limitado a 92 dias, e a resposta a 5000 registros.
                    Os filtros opcionais são combináveis entre si. Período sem registros retorna lista vazia.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description =
                        "Período ausente, inválido (início posterior ao fim), acima de 92 dias, ou resultado acima de 5000 registros")
    })
    @GetMapping
    public ResponseEntity<List<AulaResponseDTO>> listarPorPeriodo(
            @Parameter(description = "Data inicial do período (inclusive)", required = true) @RequestParam
                    LocalDate inicio,
            @Parameter(description = "Data final do período (inclusive)", required = true) @RequestParam LocalDate fim,
            @Parameter(description = "Filtrar pelo profissional que ministrou/ministrará a aula")
                    @RequestParam(required = false)
                    Long profissionalId,
            @Parameter(description = "Filtrar pelo paciente da aula") @RequestParam(required = false) Long pacienteId,
            @Parameter(description = "Filtrar por aulas realizadas (true) ou pendentes (false)")
                    @RequestParam(required = false)
                    Boolean realizada) {
        return ResponseEntity.ok(service.listarPorPeriodo(inicio, fim, profissionalId, pacienteId, realizada));
    }

    @Operation(summary = "Buscar aula por ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Aula encontrada"),
        @ApiResponse(responseCode = "404", description = "Aula não encontrada")
    })
    @GetMapping("/{id}")
    public ResponseEntity<AulaResponseDTO> buscar(@Parameter(description = "ID da aula") @PathVariable Long id) {
        return ResponseEntity.ok(service.buscarPorId(id));
    }

    @Operation(
            summary = "Listar aulas do paciente",
            description =
                    "Retorna uma página das aulas de um paciente ativo. Ordenação padrão: `data` desc; aceita `data`, `horario` e `realizada` (nulos no fim), sempre com `id` como desempate.")
    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
    @GetMapping("/paciente/{pacienteId}")
    public ResponseEntity<PagedModel<AulaResponseDTO>> listarPorPaciente(
            @Parameter(description = "ID do paciente") @PathVariable Long pacienteId,
            @ParameterObject @SortDefault(sort = "data", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(service.buscarPorPaciente(pacienteId, pageable)));
    }

    @Operation(summary = "Listar aulas de um pagamento")
    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
    @GetMapping("/pagamento/{pagamentoId}")
    public ResponseEntity<List<AulaResponseDTO>> listarPorPagamento(
            @Parameter(description = "ID do pagamento") @PathVariable Long pagamentoId) {
        return ResponseEntity.ok(service.buscarPorPagamento(pagamentoId));
    }

    @Operation(
            summary = "Marcar aula como realizada",
            description =
                    "Sem `profissionalId`, o profissional já atribuído à aula é preservado; com `profissionalId`, o vínculo é sobrescrito.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Aula marcada como realizada"),
        @ApiResponse(responseCode = "404", description = "Aula ou profissional não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description = "Aula já marcada como realizada, ou alterada por outra operação simultânea"),
        @ApiResponse(responseCode = "422", description = "Profissional inativo")
    })
    @PatchMapping("/{id}/realizar")
    public ResponseEntity<AulaResponseDTO> realizar(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @Parameter(description = "ID do profissional que ministrou a aula") @RequestParam(required = false)
                    Long profissionalId) {
        return ResponseEntity.ok(service.realizarAula(id, profissionalId));
    }

    @Operation(
            summary = "Atribuir profissional à aula",
            description =
                    """
                    Vincula um profissional a uma aula ainda não realizada, viabilizando a agenda futura.
                    `profissionalId` nulo no corpo desvincula o profissional; omitir o campo é recusado com
                    `400`, para que um corpo incompleto nunca apague o vínculo em silêncio. Aulas já
                    realizadas só mudam de profissional por `PATCH /aulas/{id}/realizar`. Se a aula tem horário,
                    o profissional precisa ter vaga nele: cada um atende até `app.agenda.capacidade-por-horario`
                    aulas cujos inícios distem menos que `app.agenda.duracao-aula-minutos`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Profissional atribuído ou desvinculado"),
        @ApiResponse(responseCode = "400", description = "Corpo ausente ou sem o campo `profissionalId`"),
        @ApiResponse(responseCode = "404", description = "Aula ou profissional não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "Aula já realizada, profissional sem vaga no horário da aula, ou aula alterada por outra operação simultânea"),
        @ApiResponse(responseCode = "422", description = "Profissional inativo")
    })
    @PatchMapping("/{id}/profissional")
    public ResponseEntity<AulaResponseDTO> atribuirProfissional(
            @Parameter(description = "ID da aula") @PathVariable Long id, @RequestBody AulaProfissionalRequestDTO dto) {
        return ResponseEntity.ok(service.atribuirProfissional(id, dto.profissionalId()));
    }

    @Operation(
            summary = "Remarcar aula para outra data ou horário",
            description =
                    """
                    Troca a data e, opcionalmente, o horário de uma aula ainda não realizada, preservando o
                    paciente e o pagamento de origem. `horario` ausente ou nulo mantém o horário atual. A nova data
                    **não** precisa cair dentro de `periodoInicio`/`periodoFim` do pagamento e pode estar no
                    passado, para que a recepção registre reposições já ocorridas. Remarcar para a data e o horário
                    atuais da aula é no-op e retorna `200`. Com profissional atribuído, o novo horário precisa ter
                    vaga na agenda dele. A confirmação volta a `PENDENTE` (#275); a aula pendente de reposição passa
                    a ser a reposição (`reposicao = true`) e não pode cair num dia de aula do plano depois do fim do
                    pacote, que é do pacote seguinte.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Aula remarcada"),
        @ApiResponse(responseCode = "400", description = "`data` ausente ou inválida, ou `horario` inválido"),
        @ApiResponse(responseCode = "404", description = "Aula não encontrada"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "Aula já realizada, paciente já possui aula na data informada, profissional sem vaga no novo horário, reposição num dia do próximo pacote, ou aula alterada por outra operação simultânea")
    })
    @PatchMapping("/{id}/remarcar")
    public ResponseEntity<AulaResponseDTO> remarcar(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @RequestBody @Valid AulaRemarcacaoRequestDTO dto) {
        return ResponseEntity.ok(service.remarcar(id, dto.data(), dto.horario()));
    }

    @Operation(
            summary = "Converter aula reservada em aula normal",
            description =
                    """
                    O paciente ausente voltou antes e quer usar um horário reservado (#263). A aula volta a ser normal
                    e pendente, e nasce uma cobrança COMPLEMENTO, PENDENTE, com a diferença para a aula cheia:
                    `valor base da aula × (100 − percentual da reserva) ÷ percentual` (R$ 35 a 70% → R$ 15), ou o
                    `valorComplemento` informado. A capacidade do horário é conferida de novo. Área de cobrança:
                    `ADMIN`, `RECEPCAO` e `FINANCEIRO`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Aula convertida e cobrança complementar criada"),
        @ApiResponse(responseCode = "400", description = "valorComplemento menor ou igual a zero"),
        @ApiResponse(responseCode = "404", description = "Aula não encontrada ou de paciente inativo"),
        @ApiResponse(responseCode = "409", description = "Aula não está reservada ou o horário não tem mais vaga")
    })
    @PatchMapping("/{id}/converter-reserva")
    public ResponseEntity<ConversaoReservaResponseDTO> converterReserva(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @RequestBody(required = false) @Valid ConversaoReservaRequestDTO dto) {
        return ResponseEntity.ok(pagamentoService.converterReserva(id, dto != null ? dto.valorComplemento() : null));
    }

    @Operation(
            summary = "Registrar o atendimento da aula",
            description =
                    """
                    Registra o atendimento a partir da aula (#246). Cria a sessão vinculada à aula — paciente, data e
                    horário da aula, profissional informado ou o da aula, tipo `PILATES` por padrão, status
                    `REALIZADA` — ou reaproveita a que já existe: chamar de novo nunca cria a segunda. Marca a aula
                    como realizada, se ainda não estiver, com a regra de `PATCH /aulas/{id}/realizar` (o profissional
                    informado sobrescreve o da aula, sem conferir a capacidade); a aula já realizada não muda de
                    profissional. Com `evolucao`, registra a evolução da sessão (`dataHoraRegistro` ausente vale o
                    horário atual do estúdio); se a sessão já tem evolução, a edição é por
                    `PUT /evolucoes-sessao/{id}`. O corpo é opcional. Só `ADMIN` e `PROFISSIONAL`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Atendimento registrado; devolve aula, sessão e evolução"),
        @ApiResponse(responseCode = "400", description = "`dorAntes`/`dorDepois` fora de 0–10 ou corpo malformado"),
        @ApiResponse(
                responseCode = "404",
                description = "Aula inexistente ou de paciente inativo, ou profissional inexistente"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "A sessão da aula já tem evolução e o corpo traz outra, a sessão vinculada está cancelada, ou a aula foi alterada por outra operação simultânea"),
        @ApiResponse(responseCode = "422", description = "Aula de feriado ou profissional inativo")
    })
    @PostMapping("/{id}/atendimento")
    public ResponseEntity<AtendimentoResponseDTO> registrarAtendimento(
            @Parameter(description = "ID da aula") @PathVariable Long id,
            @RequestBody(required = false) @Valid AtendimentoRequestDTO dto) {
        return ResponseEntity.ok(atendimentoService.registrar(id, dto));
    }

    @Operation(
            summary = "Buscar o atendimento da aula",
            description =
                    "Aula, sessão vinculada e evolução da sessão (nula se ainda não houver). Só `ADMIN` e `PROFISSIONAL`.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Atendimento encontrado"),
        @ApiResponse(
                responseCode = "404",
                description = "Aula inexistente, de paciente inativo, ou sem atendimento registrado")
    })
    @GetMapping("/{id}/atendimento")
    public ResponseEntity<AtendimentoResponseDTO> buscarAtendimento(
            @Parameter(description = "ID da aula") @PathVariable Long id) {
        return ResponseEntity.ok(atendimentoService.buscar(id));
    }
}
