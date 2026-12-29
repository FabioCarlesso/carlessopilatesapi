package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalRequestDTO;
import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalResponseDTO;
import com.carlesso.pilatesapi.service.ConfiguracaoFiscalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Configuração fiscal", description = "Dados fiscais do estúdio, sugestão inicial de cada NFS-e")
@RestController
@RequestMapping("/api/configuracao-fiscal")
public class ConfiguracaoFiscalController {

    private final ConfiguracaoFiscalService service;

    public ConfiguracaoFiscalController(ConfiguracaoFiscalService service) {
        this.service = service;
    }

    @Operation(
            summary = "Consultar a configuração fiscal",
            description = "ADMIN e FINANCEIRO. Antes do primeiro cadastro responde 204, sem corpo.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Configuração cadastrada"),
        @ApiResponse(responseCode = "204", description = "Ainda não há configuração fiscal", content = @Content),
        @ApiResponse(responseCode = "403", description = "Papel sem acesso à área fiscal")
    })
    @GetMapping
    public ResponseEntity<ConfiguracaoFiscalResponseDTO> buscar() {
        return service.buscar().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent()
                .build());
    }

    @Operation(
            summary = "Salvar a configuração fiscal",
            description =
                    "Só ADMIN. Cria no primeiro save (sem version) e substitui todos os campos nos seguintes, com a version recebida.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Configuração salva"),
        @ApiResponse(responseCode = "400", description = "Campo obrigatório ausente ou fora do leiaute da DPS"),
        @ApiResponse(responseCode = "403", description = "Só ADMIN altera a configuração"),
        @ApiResponse(
                responseCode = "409",
                description =
                        "version ausente ou desatualizada para a configuração existente (concurrent-modification): recarregue e reaplique a edição")
    })
    @PutMapping
    public ResponseEntity<ConfiguracaoFiscalResponseDTO> salvar(@RequestBody @Valid ConfiguracaoFiscalRequestDTO dto) {
        return ResponseEntity.ok(service.salvar(dto));
    }
}
