package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.DadosPlanoSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PlanoSemCobranca;
import com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.stream.Collectors;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

/** Exportação em XLSX do relatório de planos sem cobrança vigente (#292): as mesmas linhas e ordem do JSON. */
@Service
public class RelatorioPlanosSemCobrancaExporterService {

    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final int COLUNA_VALOR = 3;
    private static final String[] CABECALHO = {
        "Paciente",
        "Telefone",
        "Plano",
        "Valor do plano",
        "Situação",
        "Período coberto até",
        "Dias restantes",
        "Aulas realizadas",
        "Aulas do pacote",
        "Início sugerido"
    };

    public String nomeArquivo(LocalDate data) {
        return "relatorio-planos-sem-cobranca-" + data + ".xlsx";
    }

    public byte[] exportarXlsx(RelatorioPlanosSemCobrancaDTO relatorio) {
        try (Workbook workbook = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle destaque = workbook.createCellStyle();
            Font negrito = workbook.createFont();
            negrito.setBold(true);
            destaque.setFont(negrito);
            destaque.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            destaque.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            CellStyle moeda = workbook.createCellStyle();
            moeda.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00"));

            Sheet sheet = workbook.createSheet("Planos sem cobrança");
            Row cabecalho = sheet.createRow(0);
            for (int i = 0; i < CABECALHO.length; i++) {
                Cell celula = cabecalho.createCell(i);
                celula.setCellValue(CABECALHO[i]);
                celula.setCellStyle(destaque);
            }
            int linha = 1;
            for (PlanoSemCobranca item : relatorio.planos()) {
                preencher(sheet.createRow(linha++), item, moeda);
            }
            Row total = sheet.createRow(linha);
            Cell rotulo = total.createCell(0);
            rotulo.setCellValue("Valor não lançado (sem cobrança e encerrados)");
            rotulo.setCellStyle(destaque);
            valor(total, relatorio.totais().valorNaoLancado().doubleValue(), moeda);

            for (int i = 0; i < CABECALHO.length; i++) {
                sheet.autoSizeColumn(i);
            }
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao gerar XLSX do relatório", e);
        }
    }

    private static void preencher(Row row, PlanoSemCobranca item, CellStyle moeda) {
        row.createCell(0).setCellValue(item.paciente().nome());
        row.createCell(1).setCellValue(item.paciente().telefone());
        row.createCell(2).setCellValue(plano(item.plano()));
        valor(row, item.plano().valor().doubleValue(), moeda);
        row.createCell(4).setCellValue(situacao(item.situacao()));
        row.createCell(5).setCellValue(data(item.periodoFim()));
        numero(row, 6, item.diasRestantes());
        numero(row, 7, item.aulasRealizadas());
        numero(row, 8, item.aulasPacote());
        row.createCell(9).setCellValue(data(item.periodoInicioSugerido()));
    }

    private static void valor(Row row, double valor, CellStyle moeda) {
        Cell celula = row.createCell(COLUNA_VALOR);
        celula.setCellValue(valor);
        celula.setCellStyle(moeda);
    }

    private static void numero(Row row, int coluna, Number valor) {
        if (valor == null) {
            row.createCell(coluna).setCellValue("-");
        } else {
            row.createCell(coluna).setCellValue(valor.doubleValue());
        }
    }

    private static String plano(DadosPlanoSemCobranca plano) {
        String tipo =
                switch (plano.tipo()) {
                    case MENSAL -> "Mensal";
                    case TRIMESTRAL -> "Trimestral";
                    case ANUAL -> "Anual";
                };
        String dias = plano.diasSemana().stream()
                .map(dia -> dia.getDisplayName(TextStyle.SHORT, PT_BR))
                .collect(Collectors.joining(", "));
        String horario = plano.horario() == null ? "" : " " + plano.horario().format(HORA);
        return tipo + " " + plano.frequenciaSemanal().getVezesPorSemana() + "x - " + dias + horario;
    }

    private static String situacao(SituacaoCobrancaPlano situacao) {
        return switch (situacao) {
            case SEM_COBRANCA -> "Sem cobrança";
            case ENCERRADO -> "Período encerrado";
            case A_ENCERRAR -> "A encerrar";
        };
    }

    private static String data(LocalDate data) {
        return data == null ? "-" : data.format(DATA);
    }
}
