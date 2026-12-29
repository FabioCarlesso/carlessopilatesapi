package com.carlesso.pilatesapi.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentoFiscalTest {

    @ParameterizedTest
    @ValueSource(strings = {"12345678909", "11144477735"})
    void cpfValido(String cpf) {
        assertThat(DocumentoFiscal.cpfValido(cpf)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345678900", "12345678919", "11111111111", "1234567890", "123.456.789-09", ""})
    void cpfInvalido(String cpf) {
        assertThat(DocumentoFiscal.cpfValido(cpf)).isFalse();
    }

    /** O segundo é o exemplo de CNPJ alfanumérico divulgado pela Receita. */
    @ParameterizedTest
    @ValueSource(strings = {"11222333000181", "12ABC34501DE35"})
    void cnpjValido(String cnpj) {
        assertThat(DocumentoFiscal.cnpjValido(cnpj)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"11222333000180", "11222333000191", "12ABC34501DE36", "12abc34501de35", "00000000000000"})
    void cnpjInvalido(String cnpj) {
        assertThat(DocumentoFiscal.cnpjValido(cnpj)).isFalse();
    }

    @Test
    void nulo_ehInvalido() {
        assertThat(DocumentoFiscal.cpfValido(null)).isFalse();
        assertThat(DocumentoFiscal.cnpjValido(null)).isFalse();
    }
}
