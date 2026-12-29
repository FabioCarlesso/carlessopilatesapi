package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.support.ConfiguracaoFiscalFixture.dto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.repository.ConfiguracaoFiscalRepository;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Configuração fiscal contra o schema real da V66 (#302): registro único, versão e auditoria. */
@SpringBootTest
class ConfiguracaoFiscalIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private ConfiguracaoFiscalService service;

    @Autowired
    private ConfiguracaoFiscalRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    /** As transações aqui são reais: a linha vazaria para o relatório de NFSE de outras classes. */
    @AfterEach
    void limpar() {
        repository.deleteAll();
    }

    @Test
    void tabelaNasceVazia_eOsSavesIncrementamAVersao() {
        assertThat(service.buscar()).isEmpty();

        var criada = service.salvar(dto(Map.of("codigoNbs", "000000001")));
        assertThat(criada.version()).isZero();

        var atualizada = service.salvar(dto(Map.of("version", 0, "razaoSocial", "Nova Ltda")));
        assertThat(atualizada.version()).isEqualTo(1L);
        assertThat(service.buscar()).contains(atualizada);
        assertThat(atualizada.codigoNbs()).isNull();

        ConfiguracaoFiscal salva =
                repository.findById(ConfiguracaoFiscal.ID_UNICO).orElseThrow();
        assertThat(salva.getDataCriacao()).isNotNull();
        assertThat(salva.getCriadoPor()).isEqualTo("system");
        assertThat(salva.getAlteradoPor()).isEqualTo("system");

        assertThatThrownBy(() -> service.salvar(dto(Map.of("version", 0))))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void segundoRegistro_eRecusadoPeloBanco() {
        service.salvar(dto(Map.of()));

        assertThatThrownBy(() -> jdbc.update("UPDATE configuracao_fiscal SET id = 2"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void primeirosCadastrosSimultaneos_soUmGravaEOOutroRecebeConflito() throws Exception {
        CountDownLatch largada = new CountDownLatch(1);
        Callable<Boolean> cadastrar = () -> {
            largada.await();
            try {
                service.salvar(dto(Map.of()));
                return true;
            } catch (OptimisticLockingFailureException e) {
                return false;
            }
        };

        List<Boolean> resultados = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> tarefas = List.of(executor.submit(cadastrar), executor.submit(cadastrar));
            largada.countDown();
            for (Future<Boolean> tarefa : tarefas) {
                resultados.add(tarefa.get());
            }
        }

        assertThat(resultados).containsExactlyInAnyOrder(true, false);
        assertThat(repository.count()).isEqualTo(1);
    }
}
