package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.support.NotaFiscalFixture.dados;
import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.dto.NotaFiscalRascunhoRequestDTO;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Dois salvamentos simultâneos da nota do mesmo pagamento (#303), com transações reais. */
@SpringBootTest
class NotaFiscalPagamentoConcurrencyIntegrationTest extends PostgresTestcontainerSupport {

    @Autowired
    private NotaFiscalPagamentoService service;

    @Autowired
    private JdbcTemplate jdbc;

    private Long pacienteId;
    private Long planoId;
    private Long pagamentoId;

    @BeforeEach
    void setUp() {
        pacienteId =
                id("INSERT INTO pacientes (nome, email) VALUES ('Ana', 'nota-concorrente@email.com') RETURNING id");
        planoId = id("INSERT INTO planos (paciente_id, tipo, valor, frequencia_semanal, horario, data_inicio, ativo)"
                + " VALUES (" + pacienteId + ", 'MENSAL', 250, 'UMA_VEZ', '14:00', '2026-04-01', true) RETURNING id");
        pagamentoId = id(
                "INSERT INTO pagamentos (paciente_id, plano_id, valor, status, data_pagamento, data_vencimento,"
                        + " periodo_inicio, periodo_fim, aulas_pacote, tipo) VALUES (" + pacienteId + ", " + planoId
                        + ", 250, 'PAGO', '2026-04-05', '2026-04-10', '2026-04-01', '2026-04-30', 4, 'PACOTE') RETURNING id");
    }

    @AfterEach
    void limpar() {
        jdbc.update("DELETE FROM notas_fiscais_emitidas WHERE paciente_id = ?", pacienteId);
        jdbc.update("DELETE FROM pagamentos WHERE id = ?", pagamentoId);
        jdbc.update("DELETE FROM planos WHERE id = ?", planoId);
        jdbc.update("DELETE FROM pacientes WHERE id = ?", pacienteId);
    }

    @Test
    void primeirosSalvamentosSimultaneos_soUmGravaEOOutroRecebeConflito() throws Exception {
        assertThat(salvarDuasVezes(null)).containsExactlyInAnyOrder(true, false);
        assertThat(notas()).isEqualTo(1);
    }

    @Test
    void salvamentosSimultaneosDoMesmoRascunho_soUmGravaEOOutroRecebeConflito() throws Exception {
        service.salvarRascunho(pagamentoId, new NotaFiscalRascunhoRequestDTO(dados(Map.of()), null));

        assertThat(salvarDuasVezes(0L)).containsExactlyInAnyOrder(true, false);
        assertThat(service.buscar(pagamentoId).version()).isEqualTo(1L);
    }

    private List<Boolean> salvarDuasVezes(Long version) throws Exception {
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<Boolean>> tarefas = new ArrayList<>();
        List<Boolean> resultados = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            for (String nome : List.of("A", "B")) {
                Callable<Boolean> salvar = () -> {
                    largada.await();
                    try {
                        service.salvarRascunho(
                                pagamentoId,
                                new NotaFiscalRascunhoRequestDTO(dados(Map.of("tomadorNome", nome)), version));
                        return true;
                    } catch (OptimisticLockingFailureException e) {
                        return false;
                    }
                };
                tarefas.add(executor.submit(salvar));
            }
            largada.countDown();
            for (Future<Boolean> tarefa : tarefas) {
                resultados.add(tarefa.get());
            }
        }
        return resultados;
    }

    private Integer notas() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM notas_fiscais_emitidas WHERE pagamento_id = ?", Integer.class, pagamentoId);
    }

    private Long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
