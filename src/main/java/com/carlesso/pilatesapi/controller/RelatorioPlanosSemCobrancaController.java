package com.carlesso.pilatesapi.controller;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO;
import com.carlesso.pilatesapi.service.RelatorioPlanosSemCobrancaExporterService;
import com.carlesso.pilatesapi.service.RelatorioPlanosSemCobrancaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Relatórios", description = "Relatórios financeiros e fiscais")
@RestController
@RequestMapping("/api/relatorios/planos-sem-cobranca")
public class RelatorioPlanosSemCobrancaController {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String DIAS_PADRAO = "15";
    private static final String DIAS = "Antecedência em dias, de 0 a 60";
    private static final String DIAS_INVALIDO = "Antecedência inválida ou fora de 0 a 60";

    private final RelatorioPlanosSemCobrancaService service;
    private final RelatorioPlanosSemCobrancaExporterService exporter;

    public RelatorioPlanosSemCobrancaController(
            RelatorioPlanosSemCobrancaService service, RelatorioPlanosSemCobrancaExporterService exporter) {
        this.service = service;
        this.exporter = exporter;
    }

    @Operation(
            summary = "Listar os planos ativos sem cobrança vigente",
            description =
                    "Planos ativos de pacientes ativos sem nenhuma cobrança de pacote, com o último período cobrado"
                            + " encerrado ou terminando dentro da antecedência. Cobrança em aberto conta como lançada, e a de"
                            + " outro plano do paciente também cobre o período. Restrito a ADMIN, RECEPCAO e FINANCEIRO.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Relatório gerado com sucesso"),
        @ApiResponse(responseCode = "400", description = DIAS_INVALIDO)
    })
    @GetMapping
    public ResponseEntity<RelatorioPlanosSemCobrancaDTO> gerar(
            @Parameter(description = DIAS) @RequestParam(defaultValue = DIAS_PADRAO) int dias) {
        return ResponseEntity.ok(service.gerar(dias));
    }

    @Operation(
            summary = "Exportar os planos sem cobrança vigente em Excel",
            description = "Mesmas linhas e ordem do JSON, em XLSX.")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "XLSX gerado com sucesso",
                content = @Content(mediaType = XLSX)),
        @ApiResponse(responseCode = "400", description = DIAS_INVALIDO)
    })
    @GetMapping(value = "/xlsx", produces = XLSX)
    public ResponseEntity<byte[]> exportarXlsx(
            @Parameter(description = DIAS) @RequestParam(defaultValue = DIAS_PADRAO) int dias) {
        RelatorioPlanosSemCobrancaDTO relatorio = service.gerar(dias);
        byte[] xlsx = exporter.exportarXlsx(relatorio);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(XLSX))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(exporter.nomeArquivo(
                                        relatorio.geradoEm().toLocalDate()))
                                .build()
                                .toString())
                .contentLength(xlsx.length)
                .body(xlsx);
    }
}
