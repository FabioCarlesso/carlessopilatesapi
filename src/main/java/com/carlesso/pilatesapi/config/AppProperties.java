package com.carlesso.pilatesapi.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(@Valid Cobranca cobranca) {

    public record Cobranca(
            @NotBlank @Pattern(
                            regexp = "^(\\S+\\s){5}\\S+$",
                            message = "Deve ser uma cron expression com 6 campos (s m h dom mon dow)")
                    String cronVencidos,
            /**
             * Cron da geração automática de cobranças futuras. {@code -} ({@code Scheduled.CRON_DISABLED}) a desliga:
             * desde a #271 é o padrão, e a renovação é lançada à mão quando o pacote acaba.
             */
            @NotBlank @Pattern(
                            regexp = "^-$|^(\\S+\\s){5}\\S+$",
                            message =
                                    "Deve ser uma cron expression com 6 campos (s m h dom mon dow) ou - para desligar")
                    String cronCobrancasFuturas,
            @Min(1) int vencimentoDias,
            /**
             * Percentual do valor da sessão cobrado por aula reservada na ausência do paciente (#263). Cada cobrança
             * guarda o percentual com que foi criada.
             */
            @DefaultValue("70")
                    @DecimalMin(value = "1", message = "percentual-reserva deve estar entre 1 e 100") @DecimalMax(value = "100", message = "percentual-reserva deve estar entre 1 e 100") BigDecimal percentualReserva) {

        @ConstructorBinding
        public Cobranca {}

        /** A geração automática de cobranças futuras está ligada: o cron dela não é {@code -} (#271). */
        public boolean geracaoAutomaticaLigada() {
            return !Scheduled.CRON_DISABLED.equals(cronCobrancasFuturas);
        }

        /** Configuração com o percentual de reserva padrão (70%). */
        public Cobranca(String cronVencidos, String cronCobrancasFuturas, int vencimentoDias) {
            this(cronVencidos, cronCobrancasFuturas, vencimentoDias, new BigDecimal("70"));
        }
    }
}
