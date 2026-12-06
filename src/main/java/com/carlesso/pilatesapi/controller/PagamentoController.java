package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.ContatoCobrancaRequestDTO;
import com.carlesso.pilatesapi.dto.ContatoCobrancaResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoCorrecaoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoCorrecaoResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoPagarRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.service.ContatoCobrancaService;
import com.carlesso.pilatesapi.service.PagamentoCobrancaExporterService;
import com.carlesso.pilatesapi.service.PagamentoCorrecaoService;
import com.carlesso.pilatesapi.service.PagamentoExclusaoService;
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
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

@Tag(name = "Pagamentos", description = "Gerenciamento de pagamentos e cobranças")
@RestController
@RequestMapping("/pagamentos")
public class PagamentoController {

    private static final MediaType XLSX_MEDIA_TYPE =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final PagamentoService service;
    private final ContatoCobrancaService contatoCobrancaService;
    private final PagamentoCobrancaExporterService cobrancaExporter;
    private final PagamentoCorrecaoService correcaoService;
    private final PagamentoExclusaoService exclusaoService;

    public PagamentoController(
            PagamentoService service,
            ContatoCobrancaService contatoCobrancaService,
            PagamentoCobrancaExporterService cobrancaExporter,
            PagamentoCorrecaoService correcaoService,
            PagamentoExclusaoService exclusaoService) {
        this.service = service;
        this.contatoCobrancaService = contatoCobrancaService;
        this.cobrancaExporter = cobrancaExporter;
        this.correcaoService = correcaoService;
        this.exclusaoService = exclusaoService;
    }

    @Operation(
            summary = "Listar pagamentos (gestão de inadimplência)",
            description =
                    """
                    Listagem global paginada, restrita a `ADMIN`. Todos os filtros são opcionais e combináveis:
                    `status` aceita mais de um valor (`?status=PENDENTE&status=VENCIDO`) e a faixa de vencimento é
                    inclusiva nas duas pontas. A ordenação padrão é `dataVencimento` crescente — os mais atrasados
                    primeiro; `sort` aceita `dataVencimento`, `valor`, `status` e `paciente.nome`. `formaPagamento` só
                    encontra pagamentos confirmados com a forma registrada: os anteriores à #215 e os em aberto não
                    têm forma.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página retornada com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Faixa de vencimento invertida, status, forma de pagamento ou data inválidos, ou campo de"
                        + " ordenação não aceito"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN")
    })
    @GetMapping
    public ResponseEntity<PagedModel<PagamentoResponseDTO>> listar(
            @Parameter(description = "Filtra por status; pode ser repetido") @RequestParam(required = false)
                    List<StatusPagamento> status,
            @Parameter(description = "Vencimento a partir de (`yyyy-MM-dd`, inclusivo)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate vencimentoDe,
            @Parameter(description = "Vencimento até (`yyyy-MM-dd`, inclusivo)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate vencimentoAte,
            @Parameter(description = "ID do paciente") @RequestParam(required = false) Long pacienteId,
            @Parameter(description = "Forma de pagamento registrada na confirmação") @RequestParam(required = false)
                    FormaPagamento formaPagamento,
            @ParameterObject @SortDefault(sort = "dataVencimento") Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(
                service.listar(status, vencimentoDe, vencimentoAte, pacienteId, formaPagamento, pageable)));
    }

    @Operation(
            summary = "Exportar cobranças em XLSX",
            description =
                    """
                    Mesma consulta da listagem global (`GET /pagamentos`), com os mesmos filtros, validação e
                    ordenação (`sort`, padrão `dataVencimento` crescente com `id` como desempate), mas sem paginação:
                    a planilha traz todas as linhas do filtro, até 5000. Colunas: paciente, telefone, valor,
                    vencimento, dias em atraso (0 para pagos e a vencer), status, período, quantidade de contatos de
                    cobrança e data do último contato, com uma linha de total. Restrito a `ADMIN`.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Planilha gerada (`Content-Disposition: attachment`)"),
        @ApiResponse(
                responseCode = "400",
                description = "Faixa de vencimento invertida, filtro ou ordenação inválidos, ou mais de 5000"
                        + " pagamentos no filtro"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN")
    })
    @GetMapping("/xlsx")
    public ResponseEntity<byte[]> exportarXlsx(
            @Parameter(description = "Filtra por status; pode ser repetido") @RequestParam(required = false)
                    List<StatusPagamento> status,
            @Parameter(description = "Vencimento a partir de (`yyyy-MM-dd`, inclusivo)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate vencimentoDe,
            @Parameter(description = "Vencimento até (`yyyy-MM-dd`, inclusivo)")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate vencimentoAte,
            @Parameter(description = "ID do paciente") @RequestParam(required = false) Long pacienteId,
            @Parameter(description = "Forma de pagamento registrada na confirmação") @RequestParam(required = false)
                    FormaPagamento formaPagamento,
            // @ParameterObject publica o sort como na listagem (lista opcional de `campo,direção`); sem ele, o
            // springdoc expunha um objeto Sort obrigatório e o "Try it out" do Swagger recebia 400.
            @ParameterObject @SortDefault(sort = "dataVencimento") Sort sort) {
        var pagamentos =
                service.listarParaExportacao(status, vencimentoDe, vencimentoAte, pacienteId, formaPagamento, sort);
        return ResponseEntity.ok()
                .contentType(XLSX_MEDIA_TYPE)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(cobrancaExporter.nomeArquivo())
                                .build()
                                .toString())
                .body(cobrancaExporter.exportarXlsx(pagamentos));
    }

    @Operation(
            summary = "Criar pagamento",
            description =
                    """
                    Cria um novo pagamento com status PENDENTE. `aulasPacote` ausente usa o pacote do plano; menor, faz
                    a cobrança proporcional do mês (#262), e `valor` ausente usa o proporcional (valor do plano ×
                    aulasPacote ÷ pacote do plano, em 2 casas). Com `reservaInicio`/`reservaFim` (#263), as datas do
                    pacote no período de ausência viram aulas reservadas, e o valor sugerido cobra o percentual da
                    reserva por elas. O período termina na última aula do pacote.""")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Pagamento criado com sucesso"),
        @ApiResponse(
                responseCode = "400",
                description = "Dados inválidos, aulasPacote fora de 1..pacote do plano ou valor abaixo do plano com o"
                        + " pacote cheio"),
        @ApiResponse(responseCode = "404", description = "Paciente ou plano não encontrado"),
        @ApiResponse(responseCode = "409", description = "Pagamento duplicado para o período"),
        @ApiResponse(
                responseCode = "422",
                description = "Paciente inativo ou período de ausência sem nenhuma aula do pacote")
    })
    @PostMapping
    public ResponseEntity<PagamentoResponseDTO> criar(
            @RequestBody @Valid PagamentoRequestDTO dto, UriComponentsBuilder uriBuilder) {
        PagamentoResponseDTO response = service.criar(dto);
        var uri = uriBuilder
                .path("/pagamentos/{id}")
                .buildAndExpand(response.id())
                .toUri();
        return ResponseEntity.created(uri).body(response);
    }

    @Operation(summary = "Buscar pagamento por ID")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pagamento encontrado"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado")
    })
    @GetMapping("/{id}")
    public ResponseEntity<PagamentoResponseDTO> buscar(
            @Parameter(description = "ID do pagamento") @PathVariable Long id) {
        return ResponseEntity.ok(service.buscarPorId(id));
    }

    @Operation(
            summary = "Listar pagamentos do paciente",
            description =
                    "Retorna uma página dos pagamentos do paciente. Ordenação padrão: `dataVencimento` desc; aceita `dataVencimento`, `valor` e `status`, sempre com `id` como desempate.")
    @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso")
    @GetMapping("/paciente/{pacienteId}")
    public ResponseEntity<PagedModel<PagamentoResponseDTO>> listarPorPaciente(
            @Parameter(description = "ID do paciente") @PathVariable Long pacienteId,
            @ParameterObject @SortDefault(sort = "dataVencimento", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(new PagedModel<>(service.listarPorPaciente(pacienteId, pageable)));
    }

    @Operation(
            summary = "Confirmar pagamento",
            description =
                    """
                    Marca o pagamento como PAGO. As aulas já nasceram com a cobrança (#284) e não mudam; só a cobrança
                    anterior a essa regra, ainda sem aulas, as gera aqui. O corpo é opcional:
                    `dataPagamento` ausente usa a data atual, e `formaPagamento` ausente confirma o pagamento sem forma
                    registrada.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pagamento confirmado"),
        @ApiResponse(responseCode = "400", description = "Corpo malformado, data ou forma de pagamento inválidas"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "409", description = "Pagamento já confirmado"),
        @ApiResponse(responseCode = "422", description = "Cobrança ainda sem aulas e paciente inativo")
    })
    @PatchMapping("/{id}/pagar")
    public ResponseEntity<PagamentoResponseDTO> pagar(
            @Parameter(description = "ID do pagamento") @PathVariable Long id,
            @RequestBody(required = false) PagamentoPagarRequestDTO dto) {
        if (dto == null) {
            return ResponseEntity.ok(service.pagar(id, null, null));
        }
        return ResponseEntity.ok(service.pagar(id, dto.dataPagamento(), dto.formaPagamento()));
    }

    @Operation(
            summary = "Ajustar o pacote da cobrança",
            description =
                    """
                    Muda as aulas do pacote de uma cobrança ainda não paga (#262) — o mês com menos sessões, como o do
                    paciente que vai viajar. `aulasPacote` vai de 1 até o pacote do plano; `valor` ausente usa o
                    proporcional (valor do plano × aulasPacote ÷ pacote do plano, em 2 casas). O `periodoFim` é
                    recalculado para a última aula do novo pacote. Só vale para a cobrança mais recente do plano. É
                    substituição completa: `reservaInicio`/`reservaFim` (#263) definem a reserva, e sem eles a cobrança
                    fica sem reserva. As aulas já geradas acompanham o pacote novo (#284).""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pacote ajustado"),
        @ApiResponse(
                responseCode = "400",
                description = "aulasPacote ausente, menor que 1 ou maior que o pacote do plano, ou valor inválido ou"
                        + " abaixo do plano com o pacote cheio"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "Pagamento já confirmado, com aula convertida de reservada, ou o ajuste mexeria em aula já"
                                + " realizada, confirmada ou com sessão"),
        @ApiResponse(
                responseCode = "422",
                description = "Não é a cobrança mais recente do plano, é complemento, ou o período de ausência não"
                        + " contém aula do pacote")
    })
    @PatchMapping("/{id}/pacote")
    public ResponseEntity<PagamentoResponseDTO> ajustarPacote(
            @Parameter(description = "ID do pagamento") @PathVariable Long id,
            @RequestBody @Valid PagamentoPacoteRequestDTO dto) {
        return ResponseEntity.ok(service.ajustarPacote(id, dto));
    }

    @Operation(
            summary = "Excluir pagamento em aberto",
            description =
                    """
                    Apaga um pagamento `PENDENTE` ou `VENCIDO` lançado por engano (#272), junto com os contatos de
                    cobrança e as aulas dele (#284). Havendo aula já realizada, de feriado, confirmada ou com sessão,
                    nada é apagado. Pagamento pago não é excluído: valor e pacote dele se mudam pela correção.""")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Pagamento excluído"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description = "Pagamento já pago, ou com aula já realizada, de feriado, confirmada ou com sessão"),
        @ApiResponse(responseCode = "422", description = "Cobrança complementar de aula convertida")
    })
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> excluir(
            @Parameter(description = "ID do pagamento") @PathVariable Long id, Authentication authentication) {
        exclusaoService.excluir(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Corrigir pagamento já pago",
            description =
                    """
                    Corrige o valor e, opcionalmente, reduz o pacote de um pagamento `PAGO` (#267), restrito a `ADMIN`.
                    `motivo` é obrigatório e a correção fica no histórico (`GET /pagamentos/{id}/correcoes`), com o
                    antes e o depois e o autor. Com `aulasPacote`, ficam as primeiras aulas do pagamento e as demais são
                    removidas — recusado com `409` se alguma delas foi realizada, é de feriado, tem sessão, foi
                    convertida ou é reservada com data passada; o `periodoFim` passa a ser a última aula do novo pacote,
                    e só a cobrança mais recente do plano aceita isso. O valor é repartido de novo entre as aulas que
                    ficam, base do repasse. Sem `aulasPacote`, só o valor muda.""")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Pagamento corrigido"),
        @ApiResponse(
                responseCode = "400",
                description = "Valor ausente ou não positivo, motivo ausente ou longo demais, ou aulasPacote fora de"
                        + " 1..pacote atual"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "409", description = "Aula a remover não pode sair do pacote"),
        @ApiResponse(
                responseCode = "422",
                description = "Pagamento não está pago, é complemento de aula convertida, ou a redução não é na"
                        + " cobrança mais recente do plano")
    })
    @PatchMapping("/{id}/correcao")
    public ResponseEntity<PagamentoResponseDTO> corrigir(
            @Parameter(description = "ID do pagamento") @PathVariable Long id,
            @RequestBody @Valid PagamentoCorrecaoRequestDTO dto,
            Authentication authentication) {
        return ResponseEntity.ok(correcaoService.corrigir(id, dto, authentication.getName()));
    }

    @Operation(
            summary = "Histórico de correções do pagamento",
            description = "Correções registradas (#267), da mais recente para a mais antiga. Restrito a `ADMIN`.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Histórico retornado"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado")
    })
    @GetMapping("/{id}/correcoes")
    public ResponseEntity<List<PagamentoCorrecaoResponseDTO>> listarCorrecoes(
            @Parameter(description = "ID do pagamento") @PathVariable Long id) {
        return ResponseEntity.ok(correcaoService.listar(id));
    }

    @Operation(
            summary = "Registrar contato de cobrança",
            description =
                    """
                    Registra um contato de cobrança sobre o pagamento, restrito a `ADMIN`. `registradoPor` e
                    `registradoEm` são definidos pelo servidor a partir do usuário autenticado; valores enviados no
                    corpo são ignorados. Pagamento `PAGO` não aceita novos contatos.""")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Contato registrado com sucesso"),
        @ApiResponse(responseCode = "400", description = "Data ausente ou futura, ou observação vazia/longa demais"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "422", description = "Pagamento já confirmado")
    })
    @PostMapping("/{id}/cobrancas")
    public ResponseEntity<ContatoCobrancaResponseDTO> registrarCobranca(
            @Parameter(description = "ID do pagamento") @PathVariable Long id,
            @RequestBody @Valid ContatoCobrancaRequestDTO dto,
            Authentication authentication,
            UriComponentsBuilder uriBuilder) {
        ContatoCobrancaResponseDTO response = contatoCobrancaService.registrar(id, dto, authentication.getName());
        var uri = uriBuilder
                .path("/pagamentos/{id}/cobrancas/{contatoId}")
                .buildAndExpand(id, response.id())
                .toUri();
        return ResponseEntity.created(uri).body(response);
    }

    @Operation(
            summary = "Listar contatos de cobrança do pagamento",
            description = "Histórico do pagamento, do contato mais recente para o mais antigo. Restrito a `ADMIN`.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada com sucesso"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado")
    })
    @GetMapping("/{id}/cobrancas")
    public ResponseEntity<List<ContatoCobrancaResponseDTO>> listarCobrancas(
            @Parameter(description = "ID do pagamento") @PathVariable Long id) {
        return ResponseEntity.ok(contatoCobrancaService.listar(id));
    }

    @Operation(
            summary = "Buscar contato de cobrança por ID",
            description = "Recupera o contato apontado pelo `Location` devolvido no registro. Restrito a `ADMIN`.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Contato encontrado"),
        @ApiResponse(responseCode = "403", description = "Usuário sem papel ADMIN"),
        @ApiResponse(responseCode = "404", description = "Contato não encontrado neste pagamento")
    })
    @GetMapping("/{id}/cobrancas/{contatoId}")
    public ResponseEntity<ContatoCobrancaResponseDTO> buscarCobranca(
            @Parameter(description = "ID do pagamento") @PathVariable Long id,
            @Parameter(description = "ID do contato") @PathVariable Long contatoId) {
        return ResponseEntity.ok(contatoCobrancaService.buscarPorId(id, contatoId));
    }
}
