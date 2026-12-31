package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.support.ConfiguracaoFiscalFixture.dto;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.exception.RequisicaoInvalidaException;
import com.carlesso.pilatesapi.repository.ConfiguracaoFiscalRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ConfiguracaoFiscalServiceTest {

    @Mock
    ConfiguracaoFiscalRepository repository;

    @InjectMocks
    ConfiguracaoFiscalService service;

    @Test
    void buscar_semConfiguracao_retornaVazio() {
        assertThat(service.buscar()).isEmpty();
    }

    @Test
    void salvar_primeiroCadastro_criaComOsCamposNormalizados() {
        when(repository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        var salva = service.salvar(dto(Map.of(
                "cnpj", "12.abc.345/01de-35",
                "municipioUf", "sp",
                "inscricaoMunicipal", "  ",
                "codigoTributacaoNacional", "000001",
                "aliquotaSimplesNacional", 6.5)));

        assertThat(salva.cnpj()).isEqualTo("12ABC34501DE35");
        assertThat(salva.municipioUf()).isEqualTo("SP");
        assertThat(salva.inscricaoMunicipal()).isNull();
        assertThat(salva.codigoTributacaoNacional()).isEqualTo("000001");
        assertThat(salva.aliquotaSimplesNacional()).hasToString("6.50");
    }

    @Test
    void salvar_comVersaoAtual_atualizaOMesmoRegistro() {
        ConfiguracaoFiscal existente = existente(3L);
        when(repository.saveAndFlush(existente)).thenReturn(existente);

        assertThat(service.salvar(dto(Map.of("version", 3, "razaoSocial", "Nova Ltda")))
                        .razaoSocial())
                .isEqualTo("Nova Ltda");
    }

    @Test
    void salvar_comVersaoDesatualizada_lancaConflitoSemGravar() {
        existente(3L);

        assertThatThrownBy(() -> service.salvar(dto(Map.of("version", 2))))
                .isInstanceOf(OptimisticLockingFailureException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void salvar_semVersaoQuandoJaExiste_lancaConflitoSemGravar() {
        existente(0L);

        assertThatThrownBy(() -> service.salvar(dto(Map.of()))).isInstanceOf(OptimisticLockingFailureException.class);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void salvar_comVersaoSemConfiguracaoExistente_lancaConflito() {
        assertThatThrownBy(() -> service.salvar(dto(Map.of("version", 0))))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void salvar_primeiroCadastroSimultaneo_viraConflitoDeConcorrencia() {
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("pk"));

        assertThatThrownBy(() -> service.salvar(dto(Map.of()))).isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    void salvar_violacaoDeIntegridadeNaAtualizacao_naoEMascarada() {
        existente(0L);
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("outra"));

        assertThatThrownBy(() -> service.salvar(dto(Map.of("version", 0))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void salvar_informandoIbsCbs_exigeCstEClassificacao() {
        assertThat(camposRecusados(Map.of("informarIbsCbs", true)))
                .containsExactly("cstIbsCbs", "classificacaoTributariaIbsCbs");
        assertThat(camposRecusados(Map.of("informarIbsCbs", true, "cstIbsCbs", "000")))
                .containsExactly("classificacaoTributariaIbsCbs");
    }

    private List<String> camposRecusados(Map<String, ?> alteracoes) {
        var recusa = catchThrowableOfType(RequisicaoInvalidaException.class, () -> service.salvar(dto(alteracoes)));
        return recusa.getCampos().stream().map(CampoInvalido::campo).toList();
    }

    @Test
    void salvar_informandoIbsCbsCompleto_grava() {
        when(repository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        var salva = service.salvar(
                dto(Map.of("informarIbsCbs", true, "cstIbsCbs", "000", "classificacaoTributariaIbsCbs", "000001")));

        assertThat(salva.informarIbsCbs()).isTrue();
        assertThat(salva.classificacaoTributariaIbsCbs()).isEqualTo("000001");
    }

    @Test
    void descricaoServico_semConfiguracao_mantemOTextoPadrao() {
        assertThat(service.descricaoServico("04/2026")).isEqualTo("Aulas de Pilates - Competência 04/2026");
    }

    @Test
    void descricaoServico_comConfiguracao_aplicaOModeloEmTodasAsOcorrencias() {
        existente(0L).setModeloDescricaoServico("Serviço {competencia} (ref. {competencia})");

        assertThat(service.descricaoServico("04/2026")).isEqualTo("Serviço 04/2026 (ref. 04/2026)");
    }

    private ConfiguracaoFiscal existente(Long version) {
        ConfiguracaoFiscal configuracao = new ConfiguracaoFiscal();
        ReflectionTestUtils.setField(configuracao, "version", version);
        when(repository.findById(ConfiguracaoFiscal.ID_UNICO)).thenReturn(Optional.of(configuracao));
        return configuracao;
    }
}
