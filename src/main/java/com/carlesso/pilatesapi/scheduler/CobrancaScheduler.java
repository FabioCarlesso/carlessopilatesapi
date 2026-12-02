package com.carlesso.pilatesapi.scheduler;

import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.service.PagamentoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class CobrancaScheduler {

    private static final Logger log = LoggerFactory.getLogger(CobrancaScheduler.class);

    private final PagamentoService pagamentoService;
    private final AppProperties appProperties;

    public CobrancaScheduler(PagamentoService pagamentoService, AppProperties appProperties) {
        this.pagamentoService = pagamentoService;
        this.appProperties = appProperties;
    }

    /**
     * Diz na subida se a geração automática de cobranças futuras está ligada (#271). Desligada, o {@code @Scheduled}
     * abaixo não é registrado e nada aparece no log das 07:00; sem este aviso, ninguém saberia por que a renovação não
     * veio.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void informarGeracaoAutomatica() {
        var cobranca = appProperties.cobranca();
        if (cobranca.geracaoAutomaticaLigada()) {
            log.info("Geração automática de cobranças futuras LIGADA: cron={}", cobranca.cronCobrancasFuturas());
        } else {
            log.warn("Geração automática de cobranças futuras DESLIGADA (app.cobranca.cron-cobrancas-futuras=-):"
                    + " as renovações são lançadas à mão. Para religar, defina APP_COBRANCA_CRON_COBRANCAS_FUTURAS");
        }
    }

    @Scheduled(cron = "${app.cobranca.cron-vencidos}")
    public void atualizarPagamentosVencidos() {
        int total = pagamentoService.atualizarVencidos();
        log.info("Pagamentos marcados como VENCIDO: {}", total);
    }

    @Scheduled(cron = "${app.cobranca.cron-cobrancas-futuras}")
    public void gerarCobrancasFuturas() {
        int total = pagamentoService.gerarCobrancasFuturas();
        log.info("Cobranças futuras geradas: {}", total);
    }
}
