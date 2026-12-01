package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Confirmação durante o ajuste do pacote (#262). O {@code Pagamento} não tem versão: se a confirmação lesse a cobrança
 * sem lock, o UPDATE dela sobrescreveria o ajuste feito ao mesmo tempo e as aulas sairiam do pacote antigo.
 */
@SpringBootTest
class PagamentoAjustePacoteConcurrencyIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private PagamentoService pagamentoService;

    @Autowired
    private PagamentoRepository pagamentoRepository;

    @Autowired
    private AulaRepository aulaRepository;

    @Autowired
    private PlanoRepository planoRepository;

    @Autowired
    private PacienteRepository pacienteRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private Paciente paciente;
    private Plano plano;
    private Pagamento pagamento;

    @BeforeEach
    void setUp() {
        paciente = new Paciente();
        paciente.setNome("Paciente Ajuste Pacote");
        paciente.setEmail("concorrencia-pacote@email.com");
        paciente.setCpf("90000000262");
        paciente = pacienteRepository.save(paciente);

        plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("200.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.MONDAY));
        plano.setDataInicio(LocalDate.of(2026, 1, 5));
        plano = planoRepository.save(plano);

        pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal("200.00"));
        pagamento.setDataVencimento(LocalDate.of(2026, 1, 15));
        pagamento.setPeriodoInicio(LocalDate.of(2026, 1, 5));
        pagamento.setPeriodoFim(LocalDate.of(2026, 1, 26));
        pagamento = pagamentoRepository.save(pagamento);
    }

    // Os dados comitam de verdade: sem limpar, vazariam para os demais testes que compartilham o container.
    @AfterEach
    void tearDown() {
        aulaRepository.deleteAll(aulaRepository.findAll().stream()
                .filter(a -> a.getPagamento().getId().equals(pagamento.getId()))
                .toList());
        pagamentoRepository.deleteById(pagamento.getId());
        planoRepository.deleteById(plano.getId());
        pacienteRepository.deleteById(paciente.getId());
    }

    @Test
    void confirmarDuranteAjuste_esperaOCommitEGeraAsAulasDoPacoteAjustado() throws Exception {
        CountDownLatch ajusteComLock = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var ajuste = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Pagamento emAjuste =
                        pagamentoRepository.findByIdForUpdate(pagamento.getId()).orElseThrow();
                emAjuste.setAulasPacote(2);
                emAjuste.setValor(new BigDecimal("100.00"));
                emAjuste.setPeriodoFim(LocalDate.of(2026, 1, 12));
                ajusteComLock.countDown();
                // Segura o lock tempo bastante para a confirmação chegar à leitura do pagamento e ficar esperando.
                dormir(500);
            }));
            var confirmacao = executor.submit(() -> {
                assertThat(ajusteComLock.await(5, TimeUnit.SECONDS)).isTrue();
                return pagamentoService.pagar(pagamento.getId(), LocalDate.of(2026, 1, 5), null);
            });

            ajuste.get(10, TimeUnit.SECONDS);
            assertThat(confirmacao.get(10, TimeUnit.SECONDS).aulasPacote()).isEqualTo(2);
        }

        Pagamento confirmado = pagamentoRepository.findById(pagamento.getId()).orElseThrow();
        assertThat(confirmado.getStatus()).isEqualTo(StatusPagamento.PAGO);
        assertThat(confirmado.getAulasPacote()).isEqualTo(2);
        assertThat(confirmado.getValor()).isEqualByComparingTo("100.00");
        assertThat(aulaRepository.findAll().stream()
                        .filter(a -> a.getPagamento().getId().equals(pagamento.getId()))
                        .map(Aula::getData))
                .containsExactlyInAnyOrder(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 12));
    }

    private static void dormir(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
