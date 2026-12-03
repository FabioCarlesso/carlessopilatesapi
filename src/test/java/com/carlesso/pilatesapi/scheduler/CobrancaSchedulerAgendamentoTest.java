package com.carlesso.pilatesapi.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.service.PagamentoService;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

/** Geração automática de cobranças futuras desligada por padrão (#271), sem desligar o job de VENCIDO. */
@ExtendWith(OutputCaptureExtension.class)
class CobrancaSchedulerAgendamentoTest {

    @EnableScheduling
    @EnableConfigurationProperties(AppProperties.class)
    static class Config {}

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(Config.class)
            .withBean(PagamentoService.class, () -> mock(PagamentoService.class))
            .withBean(CobrancaScheduler.class)
            .withPropertyValues("app.cobranca.cron-vencidos=0 0 6 * * *", "app.cobranca.vencimento-dias=10");

    @Test
    void padraoDoApplicationProperties_desligaAGeracaoAutomatica() throws Exception {
        // O application.properties de src/test sobrepõe o de produção no classpath; lê-se o de produção pelo arquivo.
        Properties producao = PropertiesLoaderUtils.loadProperties(
                new FileSystemResource("src/main/resources/application.properties"));
        assertThat(producao.getProperty("app.cobranca.cron-cobrancas-futuras"))
                .isEqualTo("${APP_COBRANCA_CRON_COBRANCAS_FUTURAS:-}");
    }

    @Test
    void cronTraco_naoAgendaAGeracaoMasMantemOJobDeVencidos(CapturedOutput saida) {
        contextRunner
                .withPropertyValues("app.cobranca.cron-cobrancas-futuras=-")
                .run(context -> {
                    assertThat(metodosAgendados(context.getBean(ScheduledTaskHolder.class)))
                            .anySatisfy(m -> assertThat(m).contains("atualizarPagamentosVencidos"))
                            .noneSatisfy(m -> assertThat(m).contains("gerarCobrancasFuturas"));

                    context.getBean(CobrancaScheduler.class).informarGeracaoAutomatica();
                    assertThat(saida).contains("Geração automática de cobranças futuras DESLIGADA");
                });
    }

    @Test
    void cronDefinido_agendaAGeracao(CapturedOutput saida) {
        contextRunner
                .withPropertyValues("app.cobranca.cron-cobrancas-futuras=0 0 7 * * *")
                .run(context -> {
                    assertThat(metodosAgendados(context.getBean(ScheduledTaskHolder.class)))
                            .anySatisfy(m -> assertThat(m).contains("gerarCobrancasFuturas"));

                    context.getBean(CobrancaScheduler.class).informarGeracaoAutomatica();
                    assertThat(saida).contains("Geração automática de cobranças futuras LIGADA: cron=0 0 7 * * *");
                });
    }

    private static List<String> metodosAgendados(ScheduledTaskHolder holder) {
        return holder.getScheduledTasks().stream()
                .map(ScheduledTask::getTask)
                .map(task -> task.getRunnable().toString())
                .toList();
    }
}
