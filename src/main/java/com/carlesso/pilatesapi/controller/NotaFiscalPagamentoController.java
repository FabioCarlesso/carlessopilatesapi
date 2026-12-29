package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.NotaFiscalEmissaoUpdateDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmitirRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResponseDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalRascunhoRequestDTO;
import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import com.carlesso.pilatesapi.service.NotaFiscalPagamentoService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(
        name = "NFSE por pagamento",
        description = "Conferência da nota de cada pagamento confirmado; a emissão continua no portal nacional")
@RestController
@RequestMapping("/api/nfse/pagamentos")
public class NotaFiscalPagamentoController {

    private final NotaFiscalPagamentoService service;

    public NotaFiscalPagamentoController(NotaFiscalPagamentoService service) {
        this.service = service;
    }

    @Operation(
            summary = "Listar as notas do mês",
            description =
                    "Um item por pagamento PAGO no mês, com a situação da nota, as pendências e os avisos. Ordenado pelo nome do paciente, sem paginação.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Lista retornada, vazia se não houver pagamentos"),
        @ApiResponse(responseCode = "400", description = "Mês ausente ou fora do formato, ou situação inválida")
    })
    @GetMapping
    public ResponseEntity<List<NotaFiscalPagamentoResumoDTO>> listar(
            @Parameter(description = "Mês da data do pagamento, em MM/AAAA", example = "04/2026") @RequestParam
                    String mesPagamento,
            @RequestParam(required = false) SituacaoNotaFiscal situacao) {
        return ResponseEntity.ok(service.listar(mesPagamento, situacao));
    }

    @Operation(
            summary = "Consultar a nota do pagamento",
            description =
                    "A nota salva ou, enquanto PENDENTE, a proposta montada do cadastro e da configuração fiscal. Não grava nada.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Nota ou proposta"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "422", description = "Pagamento não confirmado")
    })
    @GetMapping("/{pagamentoId}")
    public ResponseEntity<NotaFiscalPagamentoResponseDTO> buscar(@PathVariable Long pagamentoId) {
        return ResponseEntity.ok(service.buscar(pagamentoId));
    }

    @Operation(
            summary = "Salvar o rascunho da nota",
            description =
                    "Cria ou substitui os dados. Aceita campos em branco ou ainda inválidos, que saem em pendencias. Não altera paciente, tomador nem configuração.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Rascunho salvo"),
        @ApiResponse(responseCode = "400", description = "Campo maior que o permitido"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description = "Nota já emitida, ou version ausente ou desatualizada (concurrent-modification)"),
        @ApiResponse(responseCode = "422", description = "Pagamento não confirmado")
    })
    @PutMapping("/{pagamentoId}/rascunho")
    public ResponseEntity<NotaFiscalPagamentoResponseDTO> salvarRascunho(
            @PathVariable Long pagamentoId, @RequestBody @Valid NotaFiscalRascunhoRequestDTO dto) {
        return ResponseEntity.ok(service.salvarRascunho(pagamentoId, dto));
    }

    @Operation(
            summary = "Descartar o rascunho",
            description =
                    "Restaura os dados originais: a próxima consulta refaz a proposta. Sem rascunho, responde 204.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Rascunho descartado"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "409", description = "Nota já emitida ou version desatualizada"),
        @ApiResponse(responseCode = "422", description = "Pagamento não confirmado")
    })
    @DeleteMapping("/{pagamentoId}/rascunho")
    public ResponseEntity<Void> descartarRascunho(
            @PathVariable Long pagamentoId,
            @Parameter(description = "Versão recebida no GET; ausente, descarta sem checar")
                    @RequestParam(required = false)
                    Long version) {
        service.descartarRascunho(pagamentoId, version);
        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Marcar a nota como emitida",
            description =
                    "Registra a nota já emitida no portal, com os dados enviados, que não mudam mais. Com ou sem rascunho salvo antes.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Nota marcada como emitida"),
        @ApiResponse(responseCode = "400", description = "Campo maior que o permitido ou link inválido"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(
                responseCode = "409",
                description = "Nota já emitida, ou version ausente ou desatualizada (concurrent-modification)"),
        @ApiResponse(
                responseCode = "422",
                description = "Pagamento não confirmado, ou campos em branco ou inválidos, todos listados em campos")
    })
    @PostMapping("/{pagamentoId}/emitir")
    public ResponseEntity<NotaFiscalPagamentoResponseDTO> emitir(
            @PathVariable Long pagamentoId, @RequestBody @Valid NotaFiscalEmitirRequestDTO dto) {
        return ResponseEntity.ok(service.emitir(pagamentoId, dto));
    }

    @Operation(
            summary = "Corrigir o registro da emissão",
            description =
                    "Número, data, link do arquivo e observações de uma nota emitida; os dados fiscais não mudam.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Registro corrigido"),
        @ApiResponse(responseCode = "400", description = "Campo maior que o permitido ou link inválido"),
        @ApiResponse(responseCode = "404", description = "Pagamento não encontrado"),
        @ApiResponse(responseCode = "409", description = "version ausente ou desatualizada (concurrent-modification)"),
        @ApiResponse(responseCode = "422", description = "Nota ainda não emitida, ou número ou data inválidos")
    })
    @PutMapping("/{pagamentoId}/emissao")
    public ResponseEntity<NotaFiscalPagamentoResponseDTO> corrigirEmissao(
            @PathVariable Long pagamentoId, @RequestBody @Valid NotaFiscalEmissaoUpdateDTO dto) {
        return ResponseEntity.ok(service.corrigirEmissao(pagamentoId, dto));
    }
}
