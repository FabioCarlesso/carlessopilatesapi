package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.support.NotaFiscalFixture.dados;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.enderecoTomador;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.vazia;
import static org.assertj.core.api.Assertions.assertThat;

import com.carlesso.pilatesapi.dto.NotaFiscalPendenciaDTO;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NotaFiscalValidadorTest {

    private static final LocalDate EMISSAO = LocalDate.of(2026, 4, 15);

    @Test
    void notaMinimaSemTomador_naoTemPendenciaNemAviso() {
        assertThat(pendencias(Map.of())).isEmpty();
        assertThat(avisos(Map.of())).isEmpty();
    }

    @Test
    void notaEmBranco_listaTodosOsObrigatoriosDeUmaVez() {
        assertThat(nomes(NotaFiscalValidador.pendencias(vazia(), EMISSAO)))
                .containsExactly(
                        "dataCompetencia",
                        "prestadorCnpj",
                        "opcaoSimplesNacional",
                        "regimeEspecialTributacao",
                        "municipioPrestacaoCodigoIbge",
                        "codigoTributacaoNacional",
                        "descricaoServico",
                        "valor",
                        "tributacaoIssqn",
                        "retencaoIssqn",
                        "informarIbsCbs");
    }

    /** Colunas: alterações {@code campo=valor} separadas por {@code ;} e os campos que devem virar pendência. */
    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "dataCompetencia=2026-04-16                                       | dataCompetencia",
                "dataCompetencia=2026-04-15                                       | ",
                "prestadorCnpj=11222333000180                                     | prestadorCnpj",
                "opcaoSimplesNacional=3                                           | regimeApuracaoSimplesNacional",
                "opcaoSimplesNacional=3;regimeApuracaoSimplesNacional=1           | ",
                "regimeApuracaoSimplesNacional=1                                  | regimeApuracaoSimplesNacional",
                "opcaoSimplesNacional=3;regimeApuracaoSimplesNacional=1;regimeEspecialTributacao=5 | regimeEspecialTributacao",
                "opcaoSimplesNacional=3;regimeApuracaoSimplesNacional=2;regimeEspecialTributacao=5 | ",
                "opcaoSimplesNacional=2;codigoTributacaoMunicipal=001             | codigoTributacaoMunicipal",
                "codigoTributacaoMunicipal=1                                      | codigoTributacaoMunicipal",
                "aliquotaSimplesNacional=6.00                                     | aliquotaSimplesNacional",
                "opcaoSimplesNacional=3;regimeApuracaoSimplesNacional=1;aliquotaSimplesNacional=6.00  | ",
                "opcaoSimplesNacional=3;regimeApuracaoSimplesNacional=1;aliquotaSimplesNacional=-1.00 | aliquotaSimplesNacional",
                "valor=0                                                          | valor",
                "valor=-10                                                        | valor",
                "informarIbsCbs=true                                              | cstIbsCbs classificacaoTributariaIbsCbs",
                "informarIbsCbs=true;cstIbsCbs=000;classificacaoTributariaIbsCbs=000001 | ",
                "cstPisCofins=48                                                  | cstPisCofins",
                "codigoNbs=1;indicadorOperacaoIbsCbs=1;indicadorDestinatario=2    | codigoNbs indicadorOperacaoIbsCbs indicadorDestinatario",
                "tomadorNome=Ana                                                  | tomadorCpfCnpj",
                "tomadorComplemento=Sala 1                                        | tomadorCpfCnpj",
                "tomadorCpfCnpj=12345678909                                       | tomadorNome",
                "tomadorCpfCnpj=12345678900;tomadorNome=Ana                       | tomadorCpfCnpj",
                "tomadorCpfCnpj=12345678909;tomadorNome=Ana                       | ",
                "tomadorCpfCnpj=12345678909;tomadorNome=Ana;tomadorCep=123;tomadorEmail=ana;tomadorTelefone=123;tomadorMunicipioUf=XX | tomadorEmail tomadorTelefone tomadorCep tomadorMunicipioUf",
                "tomadorCpfCnpj=11222333000181;tomadorNome=Empresa                | tomadorCep tomadorLogradouro tomadorNumero tomadorBairro tomadorMunicipioCodigoIbge",
            })
    void regras(String alteracoes, String esperados) {
        Map<String, String> campos = new HashMap<>();
        Arrays.stream(alteracoes.trim().split(";")).map(p -> p.split("=")).forEach(p -> campos.put(p[0], p[1]));

        assertThat(pendencias(campos)).isEqualTo(esperados == null ? List.of() : List.of(esperados.split(" ")));
    }

    @Test
    void issqnRetidoPeloTomador_exigeDocumentoEEndereco() {
        assertThat(pendencias(Map.of("retencaoIssqn", "2"))).contains("tomadorCpfCnpj", "tomadorCep");

        Map<String, Object> completo = enderecoTomador();
        completo.putAll(Map.of("retencaoIssqn", "2", "tomadorCpfCnpj", "12345678909", "tomadorNome", "Ana"));
        assertThat(pendencias(completo)).isEmpty();
    }

    @Test
    void enderecoAusenteComCpf_ehAvisoENaoBloqueia() {
        Map<String, String> tomador = Map.of("tomadorCpfCnpj", "123.456.789-09", "tomadorNome", "Ana");

        assertThat(pendencias(tomador)).isEmpty();
        assertThat(avisos(tomador)).contains("tomadorCep", "tomadorMunicipioCodigoIbge");
    }

    @Test
    void meEppSemAliquota_ehAviso() {
        var campos = Map.of("opcaoSimplesNacional", "3", "regimeApuracaoSimplesNacional", "1");

        assertThat(pendencias(campos)).isEmpty();
        assertThat(avisos(campos)).containsExactly("aliquotaSimplesNacional");
    }

    private static List<String> pendencias(Map<String, ?> alteracoes) {
        return nomes(NotaFiscalValidador.pendencias(dados(alteracoes), EMISSAO));
    }

    private static List<String> avisos(Map<String, ?> alteracoes) {
        return nomes(NotaFiscalValidador.avisos(dados(alteracoes)));
    }

    private static List<String> nomes(List<NotaFiscalPendenciaDTO> itens) {
        assertThat(itens).allSatisfy(i -> assertThat(i.campo()).startsWith("dados."));
        return itens.stream().map(i -> i.campo().substring("dados.".length())).toList();
    }
}
