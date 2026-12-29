package com.carlesso.pilatesapi.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** V67 sobre um banco que já tem notas (#303), num schema à parte. */
@PostgresDataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NotaFiscalPorPagamentoMigrationTest extends PostgresTestcontainerSupport {

    private static final String SCHEMA = "migracao_v67";

    @Autowired
    DataSource dataSource;

    @AfterEach
    void limpar() throws SQLException {
        executar("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }

    @Test
    void notasExistentes_viramEmitidasSemPagamento_eSeguemUnicasPorCompetencia() throws SQLException {
        flyway("66").migrate();
        executar("INSERT INTO " + SCHEMA + ".pacientes (id, nome, email) VALUES (1, 'Ana', 'ana@email.com')");
        executar(inserirNota("NF-1"));

        flyway("67").migrate();

        try (Connection conexao = dataSource.getConnection();
                Statement comando = conexao.createStatement();
                var linhas = comando.executeQuery("SELECT * FROM " + SCHEMA + ".notas_fiscais_emitidas")) {
            assertThat(linhas.next()).isTrue();
            assertThat(linhas.getString("numero_nota")).isEqualTo("NF-1");
            assertThat(linhas.getString("situacao")).isEqualTo("EMITIDA");
            assertThat(linhas.getObject("pagamento_id")).isNull();
            assertThat(linhas.getLong("version")).isZero();
            assertThat(linhas.next()).isFalse();
        }
        assertThatThrownBy(() -> executar(inserirNota("NF-2")))
                .hasMessageContaining("uk_notas_fiscais_paciente_competencia_manual");
    }

    private static String inserirNota(String numero) {
        return "INSERT INTO " + SCHEMA + ".notas_fiscais_emitidas"
                + " (paciente_id, competencia, numero_nota, data_emissao, data_criacao)"
                + " VALUES (1, '2026-04-01', '" + numero + "', '2026-04-10', now())";
    }

    private Flyway flyway(String versao) {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .locations("classpath:db/migration")
                .target(versao)
                .load();
    }

    private void executar(String sql) throws SQLException {
        try (Connection conexao = dataSource.getConnection();
                Statement comando = conexao.createStatement()) {
            comando.execute(sql);
        }
    }
}
