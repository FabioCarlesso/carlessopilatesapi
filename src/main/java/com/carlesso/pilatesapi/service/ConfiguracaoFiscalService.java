package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalRequestDTO;
import com.carlesso.pilatesapi.dto.ConfiguracaoFiscalResponseDTO;
import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.exception.RequisicaoInvalidaException;
import com.carlesso.pilatesapi.repository.ConfiguracaoFiscalRepository;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Dados fiscais do estúdio, sugestão inicial de cada NFS-e (#302). */
@Service
public class ConfiguracaoFiscalService {

    static final String MARCADOR_COMPETENCIA = "{competencia}";

    /** Descrição usada enquanto a configuração fiscal não foi cadastrada. */
    static final String MODELO_DESCRICAO_PADRAO = "Aulas de Pilates - Competência " + MARCADOR_COMPETENCIA;

    private final ConfiguracaoFiscalRepository repository;

    public ConfiguracaoFiscalService(ConfiguracaoFiscalRepository repository) {
        this.repository = repository;
    }

    /** Vazio antes do primeiro cadastro. */
    @Transactional(readOnly = true)
    public Optional<ConfiguracaoFiscalResponseDTO> buscar() {
        return repository.findById(ConfiguracaoFiscal.ID_UNICO).map(ConfiguracaoFiscalResponseDTO::from);
    }

    /**
     * Cria no primeiro save e substitui nos seguintes. Diferente do modo legado do {@code VersaoGuard}, a versão é
     * exigida quando já há configuração: sem ela, quem abriu a tela ainda vazia sobrescreveria em silêncio o cadastro
     * feito por outra pessoa nesse meio-tempo.
     */
    @Transactional
    public ConfiguracaoFiscalResponseDTO salvar(ConfiguracaoFiscalRequestDTO dto) {
        validarIbsCbs(dto);
        ConfiguracaoFiscal configuracao =
                repository.findById(ConfiguracaoFiscal.ID_UNICO).orElseGet(ConfiguracaoFiscal::new);
        if (!Objects.equals(dto.version(), configuracao.getVersion())) {
            throw conflito(null);
        }
        boolean nova = configuracao.getVersion() == null;
        preencher(configuracao, dto);
        try {
            return ConfiguracaoFiscalResponseDTO.from(repository.saveAndFlush(configuracao));
        } catch (DataIntegrityViolationException e) {
            // Dois primeiros cadastros simultâneos: o segundo colide na chave do registro único.
            throw nova ? conflito(e) : e;
        }
    }

    /** Descrição do serviço na competência {@code MM/AAAA}, pelo modelo configurado ou, sem ele, pelo padrão. */
    @Transactional(readOnly = true)
    public String descricaoServico(String competencia) {
        return descricaoServico(repository.findById(ConfiguracaoFiscal.ID_UNICO).orElse(null), competencia);
    }

    static String descricaoServico(ConfiguracaoFiscal configuracao, String competencia) {
        String modelo = configuracao == null ? MODELO_DESCRICAO_PADRAO : configuracao.getModeloDescricaoServico();
        return modelo.replace(MARCADOR_COMPETENCIA, competencia);
    }

    private static void validarIbsCbs(ConfiguracaoFiscalRequestDTO dto) {
        if (!dto.informarIbsCbs()) {
            return;
        }
        List<CampoInvalido> campos = new ArrayList<>();
        if (dto.cstIbsCbs() == null) {
            campos.add(new CampoInvalido("cstIbsCbs", "é obrigatório ao informar IBS/CBS"));
        }
        if (dto.classificacaoTributariaIbsCbs() == null) {
            campos.add(new CampoInvalido("classificacaoTributariaIbsCbs", "é obrigatória ao informar IBS/CBS"));
        }
        if (!campos.isEmpty()) {
            throw new RequisicaoInvalidaException(campos);
        }
    }

    private static ObjectOptimisticLockingFailureException conflito(Throwable causa) {
        return new ObjectOptimisticLockingFailureException(
                ConfiguracaoFiscal.class, (Object) ConfiguracaoFiscal.ID_UNICO, causa);
    }

    private static void preencher(ConfiguracaoFiscal configuracao, ConfiguracaoFiscalRequestDTO dto) {
        configuracao.setCnpj(dto.cnpj());
        configuracao.setRazaoSocial(dto.razaoSocial());
        configuracao.setInscricaoMunicipal(dto.inscricaoMunicipal());
        configuracao.setMunicipioNome(dto.municipioNome());
        configuracao.setMunicipioUf(dto.municipioUf());
        configuracao.setMunicipioCodigoIbge(dto.municipioCodigoIbge());
        configuracao.setOpcaoSimplesNacional(dto.opcaoSimplesNacional());
        configuracao.setRegimeApuracaoSimplesNacional(dto.regimeApuracaoSimplesNacional());
        configuracao.setRegimeEspecialTributacao(dto.regimeEspecialTributacao());
        configuracao.setCodigoTributacaoNacional(dto.codigoTributacaoNacional());
        configuracao.setCodigoTributacaoMunicipal(dto.codigoTributacaoMunicipal());
        configuracao.setCodigoNbs(dto.codigoNbs());
        configuracao.setTributacaoIssqn(dto.tributacaoIssqn());
        configuracao.setRetencaoIssqn(dto.retencaoIssqn());
        configuracao.setCstPisCofins(dto.cstPisCofins());
        configuracao.setRetencaoPisCofins(dto.retencaoPisCofins());
        configuracao.setInformarIbsCbs(dto.informarIbsCbs());
        configuracao.setCstIbsCbs(dto.cstIbsCbs());
        configuracao.setClassificacaoTributariaIbsCbs(dto.classificacaoTributariaIbsCbs());
        configuracao.setIndicadorOperacaoIbsCbs(dto.indicadorOperacaoIbsCbs());
        configuracao.setIndicadorDestinatario(dto.indicadorDestinatario());
        configuracao.setAliquotaSimplesNacional(
                dto.aliquotaSimplesNacional() == null
                        ? null
                        : dto.aliquotaSimplesNacional().setScale(2, RoundingMode.UNNECESSARY));
        configuracao.setModeloDescricaoServico(dto.modeloDescricaoServico());
    }
}
