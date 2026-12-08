package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.RelatorioAulasSemEvolucaoDTO;
import com.carlesso.pilatesapi.dto.SituacaoAulaSemEvolucao;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

/** Exportação em XLSX do relatório de aulas sem evolução (#234, #293): abas Resumo e Aulas. */
@Service
public class RelatorioAulasSemEvolucaoExporterService {

    private static final String TITULO = "Aulas sem evolução";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String[] CABECALHO = {
        "Data", "Horário", "Paciente", "Profissional", "Situação", "Dias de atraso"
    };

    private static final String[] CABECALHO_RESUMO = {
        "Profissional", "Pendentes", "Não marcadas", "Realizadas sem evolução", "Com evolução", "Total", "Em dia"
    };

    public String nomeArquivo(LocalDate inicio, LocalDate fim) {
        return "relatorio-aulas-sem-evolucao-" + inicio + "-" + fim + ".xlsx";
    }

    public byte[] exportarXlsx(RelatorioAulasSemEvolucaoDTO relatorio) {
        try (Workbook workbook = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            CellStyle headerStyle = workbook.createCellStyle();
            org.apache.poi.ss.usermodel.Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            preencherResumo(workbook.createSheet("Resumo"), relatorio, headerStyle);
            preencherAulas(workbook.createSheet("Aulas"), relatorio, headerStyle);

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao gerar XLSX do relatório", e);
        }
    }

    private void preencherResumo(Sheet sheet, RelatorioAulasSemEvolucaoDTO relatorio, CellStyle headerStyle) {
        int rowIndex = 0;
        Cell tituloCell = sheet.createRow(rowIndex++).createCell(0);
        tituloCell.setCellValue(TITULO);
        tituloCell.setCellStyle(headerStyle);
        rowIndex++;

        rowIndex = chaveValor(
                sheet,
                rowIndex,
                "Período",
                relatorio.periodo().inicio().format(DATE) + " até "
                        + relatorio.periodo().fim().format(DATE));
        rowIndex = chaveValor(sheet, rowIndex, "Profissional", filtroProfissional(relatorio));
        rowIndex = chaveValor(sheet, rowIndex, "Situação", filtroSituacao(relatorio));
        rowIndex = chaveValor(sheet, rowIndex, "Gerado em", relatorio.geradoEm().format(DATE_TIME));
        RelatorioAulasSemEvolucaoDTO.Resumo resumo = relatorio.resumo();
        rowIndex = chaveValor(sheet, rowIndex, "Pendentes", String.valueOf(resumo.totalAulas()));
        rowIndex = chaveValor(sheet, rowIndex, "Não marcadas", String.valueOf(resumo.naoMarcadas()));
        rowIndex =
                chaveValor(sheet, rowIndex, "Realizadas sem evolução", String.valueOf(resumo.realizadasSemEvolucao()));
        rowIndex = chaveValor(sheet, rowIndex, "Em dia", emDia(resumo));
        rowIndex++;

        cabecalho(sheet.createRow(rowIndex++), CABECALHO_RESUMO, headerStyle);
        for (RelatorioAulasSemEvolucaoDTO.TotalPorProfissional total : resumo.porProfissional()) {
            Row row = sheet.createRow(rowIndex++);
            row.createCell(0).setCellValue(total.profissionalNome());
            row.createCell(1).setCellValue(total.quantidade());
            row.createCell(2).setCellValue(total.naoMarcadas());
            row.createCell(3).setCellValue(total.realizadasSemEvolucao());
            row.createCell(4).setCellValue(total.comEvolucao());
            row.createCell(5).setCellValue(total.totalConsideradas());
            row.createCell(6).setCellValue(percentual(total.percentualEmDia()));
        }

        for (int i = 0; i < CABECALHO_RESUMO.length; i++) {
            sheet.autoSizeColumn(i);
        }
    }

    private void preencherAulas(Sheet sheet, RelatorioAulasSemEvolucaoDTO relatorio, CellStyle headerStyle) {
        cabecalho(sheet.createRow(0), CABECALHO, headerStyle);

        int rowIndex = 1;
        for (RelatorioAulasSemEvolucaoDTO.AulaSemEvolucao aula : relatorio.aulas()) {
            Row row = sheet.createRow(rowIndex++);
            row.createCell(0).setCellValue(aula.data().format(DATE));
            row.createCell(1).setCellValue(horario(aula.horario()));
            row.createCell(2).setCellValue(aula.pacienteNome());
            row.createCell(3)
                    .setCellValue(
                            aula.profissionalNome() == null
                                    ? RelatorioAulasSemEvolucaoService.SEM_PROFISSIONAL
                                    : aula.profissionalNome());
            row.createCell(4).setCellValue(situacao(aula.situacao()));
            row.createCell(5).setCellValue(aula.diasAtraso());
        }
        // As linhas, e não o resumo: o filtro de situação só vale para elas.
        int quantidade = relatorio.aulas().size();
        Cell rotulo = sheet.createRow(rowIndex).createCell(0);
        rotulo.setCellValue("Total (" + quantidade + (quantidade == 1 ? " aula)" : " aulas)"));
        rotulo.setCellStyle(headerStyle);

        for (int i = 0; i < CABECALHO.length; i++) {
            sheet.autoSizeColumn(i);
        }
    }

    private static void cabecalho(Row row, String[] titulos, CellStyle estilo) {
        for (int i = 0; i < titulos.length; i++) {
            Cell cell = row.createCell(i);
            cell.setCellValue(titulos[i]);
            cell.setCellStyle(estilo);
        }
    }

    private static int chaveValor(Sheet sheet, int rowIndex, String chave, String valor) {
        Row row = sheet.createRow(rowIndex);
        row.createCell(0).setCellValue(chave);
        row.createCell(1).setCellValue(valor);
        return rowIndex + 1;
    }

    private static String filtroProfissional(RelatorioAulasSemEvolucaoDTO relatorio) {
        var filtros = relatorio.filtros();
        if (filtros.profissionalId() == null) {
            return "todos";
        }
        return filtros.profissionalNome() == null ? "#" + filtros.profissionalId() : filtros.profissionalNome();
    }

    private static String filtroSituacao(RelatorioAulasSemEvolucaoDTO relatorio) {
        SituacaoAulaSemEvolucao situacao = relatorio.filtros().situacao();
        return situacao == null ? "todas" : situacao(situacao);
    }

    private static String situacao(SituacaoAulaSemEvolucao situacao) {
        return switch (situacao) {
            case NAO_MARCADA -> "Não marcada";
            case REALIZADA_SEM_EVOLUCAO -> "Realizada sem evolução";
        };
    }

    private static String emDia(RelatorioAulasSemEvolucaoDTO.Resumo resumo) {
        if (resumo.percentualEmDia() == null) {
            return "-";
        }
        return resumo.comEvolucao() + " de " + resumo.totalConsideradas() + " (" + percentual(resumo.percentualEmDia())
                + ")";
    }

    private static String percentual(Integer valor) {
        return valor == null ? "-" : valor + "%";
    }

    private static String horario(LocalTime horario) {
        return horario == null ? "-" : horario.format(TIME);
    }
}
