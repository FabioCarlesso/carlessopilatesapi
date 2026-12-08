package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.DadosPlanoSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PacienteSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.PlanoSemCobranca;
import com.carlesso.pilatesapi.dto.RelatorioPlanosSemCobrancaDTO.TotaisSemCobranca;
import com.carlesso.pilatesapi.dto.SituacaoCobrancaPlano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class RelatorioPlanosSemCobrancaExporterServiceTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 12, 8);

    private final RelatorioPlanosSemCobrancaExporterService exporter = new RelatorioPlanosSemCobrancaExporterService();

    @Test
    void exportarXlsx_trazAsLinhasNaOrdemEOTotal() throws Exception {
        var relatorio = new RelatorioPlanosSemCobrancaDTO(
                15,
                new TotaisSemCobranca(3, 1, 1, 1, new BigDecimal("600.00")),
                List.of(
                        new PlanoSemCobranca(
                                new PacienteSemCobranca(1L, "Ana", null),
                                plano(TipoPagamento.TRIMESTRAL, null),
                                SituacaoCobrancaPlano.SEM_COBRANCA,
                                null,
                                null,
                                null,
                                null,
                                HOJE),
                        item(SituacaoCobrancaPlano.ENCERRADO, TipoPagamento.MENSAL, HOJE.minusDays(6), -6),
                        item(SituacaoCobrancaPlano.A_ENCERRAR, TipoPagamento.ANUAL, HOJE, 0)),
                HOJE.atTime(10, 0));

        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(exporter.exportarXlsx(relatorio)))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(texto(sheet, 0, 0)).isEqualTo("Paciente");
            assertThat(texto(sheet, 1, 0)).isEqualTo("Ana");
            assertThat(texto(sheet, 1, 1)).isEmpty();
            assertThat(texto(sheet, 1, 2)).startsWith("Trimestral 1x - ");
            assertThat(texto(sheet, 1, 4)).isEqualTo("Sem cobrança");
            assertThat(texto(sheet, 1, 5)).isEqualTo("-");
            assertThat(texto(sheet, 1, 6)).isEqualTo("-");
            assertThat(texto(sheet, 1, 9)).isEqualTo("08/12/2026");
            assertThat(texto(sheet, 2, 2)).startsWith("Mensal 1x - ").endsWith(" 08:00");
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(300);
            assertThat(texto(sheet, 2, 4)).isEqualTo("Período encerrado");
            assertThat(texto(sheet, 2, 5)).isEqualTo("02/12/2026");
            assertThat(sheet.getRow(2).getCell(6).getNumericCellValue()).isEqualTo(-6);
            assertThat(texto(sheet, 3, 4)).isEqualTo("A encerrar");
            assertThat(sheet.getRow(4).getCell(3).getNumericCellValue()).isEqualTo(600);
            assertThat(sheet.getLastRowNum()).isEqualTo(4);
        }
        assertThat(exporter.nomeArquivo(HOJE)).isEqualTo("relatorio-planos-sem-cobranca-2026-12-08.xlsx");
    }

    private static PlanoSemCobranca item(
            SituacaoCobrancaPlano situacao, TipoPagamento tipo, LocalDate fim, long diasRestantes) {
        return new PlanoSemCobranca(
                new PacienteSemCobranca(2L, "Bia", "4599"),
                plano(tipo, LocalTime.of(8, 0)),
                situacao,
                fim,
                diasRestantes,
                3L,
                4,
                fim.plusDays(1));
    }

    private static DadosPlanoSemCobranca plano(TipoPagamento tipo, LocalTime horario) {
        return new DadosPlanoSemCobranca(
                9L, tipo, FrequenciaSemanal.UMA_VEZ, List.of(DayOfWeek.MONDAY), horario, new BigDecimal("300.00"));
    }

    private static String texto(Sheet sheet, int linha, int coluna) {
        return sheet.getRow(linha).getCell(coluna).getStringCellValue();
    }
}
