package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.NotaFiscalDadosDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmissaoUpdateDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmitirRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResponseDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPendenciaDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalRascunhoRequestDTO;
import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.entity.Endereco;
import com.carlesso.pilatesapi.entity.NotaFiscalEmitida;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Tomador;
import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.CamposInvalidosException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.ConfiguracaoFiscalRepository;
import com.carlesso.pilatesapi.repository.NotaFiscalEmitidaRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.util.CompetenciaUtils;
import com.carlesso.pilatesapi.util.VersaoGuard;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nota de cada pagamento confirmado (#303): nasce como proposta, montada do cadastro e da configuração fiscal e nunca
 * gravada pela consulta; vira rascunho quando alguém a salva; e, marcada como emitida, não aceita mais mudança nos dados
 * fiscais. A emissão em si continua fora do sistema.
 *
 * <p>As gravações leem o pagamento com lock de escrita, como a confirmação e a correção: dois salvamentos simultâneos
 * da mesma nota viram fila, e o segundo é recusado pela versão em vez de colidir no índice único.
 */
@Service
public class NotaFiscalPagamentoService {

    static final String NOTA_COM_PENDENCIAS = "A nota tem campos obrigatórios em branco ou inválidos";

    private static final Logger log = LoggerFactory.getLogger(NotaFiscalPagamentoService.class);

    private final NotaFiscalEmitidaRepository repository;
    private final PagamentoRepository pagamentoRepository;
    private final ConfiguracaoFiscalRepository configuracaoRepository;
    private final Clock relogio;

    @Autowired
    public NotaFiscalPagamentoService(
            NotaFiscalEmitidaRepository repository,
            PagamentoRepository pagamentoRepository,
            ConfiguracaoFiscalRepository configuracaoRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(repository, pagamentoRepository, configuracaoRepository, Clock.system(ZoneId.of(fusoHorario)));
    }

    NotaFiscalPagamentoService(
            NotaFiscalEmitidaRepository repository,
            PagamentoRepository pagamentoRepository,
            ConfiguracaoFiscalRepository configuracaoRepository,
            Clock relogio) {
        this.repository = repository;
        this.pagamentoRepository = pagamentoRepository;
        this.configuracaoRepository = configuracaoRepository;
        this.relogio = relogio;
    }

    /** Pagamentos confirmados no mês (pela data do pagamento), de pacientes ativos ou não, por nome do paciente. */
    @Transactional(readOnly = true)
    public List<NotaFiscalPagamentoResumoDTO> listar(String mesPagamento, SituacaoNotaFiscal situacao) {
        YearMonth mes = CompetenciaUtils.parse(mesPagamento);
        List<Pagamento> pagamentos = pagamentoRepository.findPagamentosConfirmadosParaRelatorioNfse(
                StatusPagamento.PAGO, mes.atDay(1), mes.atEndOfMonth());
        return montar(pagamentos).stream()
                .filter(nota -> situacao == null || nota.situacao() == situacao)
                .map(NotaFiscalPagamentoResumoDTO::from)
                .toList();
    }

    /** A nota salva ou, se não houver, a proposta. Não grava nada. */
    @Transactional(readOnly = true)
    public NotaFiscalPagamentoResponseDTO buscar(Long pagamentoId) {
        Pagamento pagamento = pagamentoRepository
                .findById(pagamentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + pagamentoId));
        exigirPago(pagamento);
        return montar(List.of(pagamento)).getFirst();
    }

    @Transactional
    public NotaFiscalPagamentoResponseDTO salvarRascunho(Long pagamentoId, NotaFiscalRascunhoRequestDTO dto) {
        Pagamento pagamento = travarPago(pagamentoId);
        NotaFiscalEmitida nota = notaEditavel(pagamento, dto.version());
        preencher(nota, dto.dados());
        nota.setSituacao(SituacaoNotaFiscal.RASCUNHO);
        return salvar(nota, "Rascunho de NFSE salvo");
    }

    /** Volta para a proposta. Sem rascunho não há o que descartar, e a operação não falha. */
    @Transactional
    public void descartarRascunho(Long pagamentoId, Long version) {
        Pagamento pagamento = travarPago(pagamentoId);
        repository.findByPagamentoId(pagamento.getId()).ifPresent(nota -> {
            exigirNaoEmitida(nota);
            VersaoGuard.exigirVersaoAtual(version, nota.getVersion(), NotaFiscalEmitida.class, nota.getId());
            repository.delete(nota);
            log.info("Rascunho de NFSE descartado: id={}, pagamentoId={}", nota.getId(), pagamentoId);
        });
    }

    /** Registra que a nota foi emitida, com os dados enviados; todas as pendências saem juntas no {@code 422}. */
    @Transactional
    public NotaFiscalPagamentoResponseDTO emitir(Long pagamentoId, NotaFiscalEmitirRequestDTO dto) {
        Pagamento pagamento = travarPago(pagamentoId);
        NotaFiscalEmitida nota = notaEditavel(pagamento, dto.version());

        List<CampoInvalido> campos = new ArrayList<>(validarEmissao(dto.numeroNota(), dto.dataEmissao()));
        LocalDate emissao = dto.dataEmissao() == null ? hoje() : dto.dataEmissao();
        NotaFiscalValidador.pendencias(dto.dados(), emissao)
                .forEach(p -> campos.add(new CampoInvalido(p.campo(), p.mensagem())));
        recusarSeHouver(campos);

        preencher(nota, dto.dados());
        nota.setSituacao(SituacaoNotaFiscal.EMITIDA);
        preencherEmissao(nota, dto.numeroNota(), dto.dataEmissao(), dto.linkArquivo(), dto.observacoes());
        return salvar(nota, "NFSE marcada como emitida");
    }

    /** Corrige o registro da emissão; os dados fiscais da nota emitida não mudam mais. */
    @Transactional
    public NotaFiscalPagamentoResponseDTO corrigirEmissao(Long pagamentoId, NotaFiscalEmissaoUpdateDTO dto) {
        Pagamento pagamento = travarPago(pagamentoId);
        NotaFiscalEmitida nota = repository
                .findByPagamentoId(pagamento.getId())
                .filter(n -> n.getSituacao() == SituacaoNotaFiscal.EMITIDA)
                .orElseThrow(() -> new BusinessException("A nota deste pagamento ainda não foi marcada como emitida"));
        exigirVersao(dto.version(), nota);

        List<CampoInvalido> campos = new ArrayList<>(validarEmissao(dto.numeroNota(), dto.dataEmissao()));
        if (campos.isEmpty() && dto.dataEmissao().isBefore(nota.getDados().dataCompetencia())) {
            campos.add(new CampoInvalido("dataEmissao", "não pode ser anterior à data de competência"));
        }
        recusarSeHouver(campos);

        preencherEmissao(nota, dto.numeroNota(), dto.dataEmissao(), dto.linkArquivo(), dto.observacoes());
        return salvar(nota, "Emissão de NFSE corrigida");
    }

    private Pagamento travarPago(Long pagamentoId) {
        Pagamento pagamento = pagamentoRepository
                .findByIdForUpdate(pagamentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + pagamentoId));
        exigirPago(pagamento);
        return pagamento;
    }

    private static void exigirPago(Pagamento pagamento) {
        if (pagamento.getStatus() != StatusPagamento.PAGO) {
            throw new BusinessException("Só pagamento confirmado tem nota fiscal");
        }
    }

    private static void exigirNaoEmitida(NotaFiscalEmitida nota) {
        if (nota.getSituacao() == SituacaoNotaFiscal.EMITIDA) {
            throw new ConflictException("A nota deste pagamento já foi emitida, e os dados fiscais não mudam mais");
        }
    }

    /** O rascunho existente ou uma nota nova, com a versão conferida. */
    private NotaFiscalEmitida notaEditavel(Pagamento pagamento, Long version) {
        NotaFiscalEmitida nota = repository.findByPagamentoId(pagamento.getId()).orElseGet(() -> {
            NotaFiscalEmitida nova = new NotaFiscalEmitida();
            nova.setPagamento(pagamento);
            nova.setPaciente(pagamento.getPaciente());
            nova.setSituacao(SituacaoNotaFiscal.RASCUNHO);
            return nova;
        });
        exigirNaoEmitida(nota);
        exigirVersao(version, nota);
        return nota;
    }

    /**
     * Sem o modo legado do {@code VersaoGuard}: quem abriu a proposta (sem versão) não sobrescreve o rascunho salvo por
     * outra pessoa nesse meio-tempo, nem recria o que foi descartado.
     */
    private static void exigirVersao(Long version, NotaFiscalEmitida nota) {
        if (!Objects.equals(version, nota.getVersion())) {
            throw new ObjectOptimisticLockingFailureException(NotaFiscalEmitida.class, (Object) nota.getId());
        }
    }

    private List<CampoInvalido> validarEmissao(String numeroNota, LocalDate dataEmissao) {
        List<CampoInvalido> campos = new ArrayList<>();
        if (numeroNota == null || numeroNota.isBlank()) {
            campos.add(new CampoInvalido("numeroNota", "é obrigatório"));
        }
        if (dataEmissao == null) {
            campos.add(new CampoInvalido("dataEmissao", "é obrigatória"));
        } else if (dataEmissao.isAfter(hoje())) {
            campos.add(new CampoInvalido("dataEmissao", "não pode ser futura"));
        }
        return campos;
    }

    private static void recusarSeHouver(List<CampoInvalido> campos) {
        if (!campos.isEmpty()) {
            throw new CamposInvalidosException(NOTA_COM_PENDENCIAS, campos);
        }
    }

    private static void preencher(NotaFiscalEmitida nota, NotaFiscalDadosDTO dados) {
        nota.setDados(dados.toEntity());
        nota.setValor(dados.valor());
        // A coluna é obrigatória e alimenta notaAnteriorEmitida; o rascunho sem data fica no mês do período pago.
        LocalDate competencia =
                dados.dataCompetencia() == null ? nota.getPagamento().getPeriodoInicio() : dados.dataCompetencia();
        nota.setCompetencia(competencia.withDayOfMonth(1));
    }

    private static void preencherEmissao(
            NotaFiscalEmitida nota, String numeroNota, LocalDate dataEmissao, String linkArquivo, String observacoes) {
        nota.setNumeroNota(numeroNota.trim());
        nota.setDataEmissao(dataEmissao);
        nota.setLinkArquivo(NotaFiscalEmitidaService.normalizarLink(linkArquivo));
        nota.setObservacoes(observacoes);
    }

    private NotaFiscalPagamentoResponseDTO salvar(NotaFiscalEmitida nota, String evento) {
        NotaFiscalEmitida salva = repository.saveAndFlush(nota);
        // Sem CPF, endereço nem link: a nota tem dados pessoais.
        log.info(
                "{}: id={}, pagamentoId={}",
                evento,
                salva.getId(),
                salva.getPagamento().getId());
        return montar(List.of(salva.getPagamento())).getFirst();
    }

    /** Monta a nota salva ou a proposta de cada pagamento, com uma consulta de cada tipo para a lista toda. */
    private List<NotaFiscalPagamentoResponseDTO> montar(List<Pagamento> pagamentos) {
        if (pagamentos.isEmpty()) {
            return List.of();
        }
        Map<Long, NotaFiscalEmitida> notas =
                repository
                        .findByPagamentoIdIn(
                                pagamentos.stream().map(Pagamento::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(n -> n.getPagamento().getId(), Function.identity()));
        ConfiguracaoFiscal configuracao =
                configuracaoRepository.findById(ConfiguracaoFiscal.ID_UNICO).orElse(null);
        Set<NotaManual> manuais = notasManuais(pagamentos);
        return pagamentos.stream()
                .map(p -> montar(p, notas.get(p.getId()), configuracao, manuais))
                .toList();
    }

    private NotaFiscalPagamentoResponseDTO montar(
            Pagamento pagamento, NotaFiscalEmitida nota, ConfiguracaoFiscal configuracao, Set<NotaManual> manuais) {
        SituacaoNotaFiscal situacao = nota == null ? SituacaoNotaFiscal.PENDENTE : nota.getSituacao();
        NotaFiscalDadosDTO dados = nota == null ? propor(pagamento, configuracao) : NotaFiscalDadosDTO.from(nota);
        boolean emitida = situacao == SituacaoNotaFiscal.EMITIDA;
        return new NotaFiscalPagamentoResponseDTO(
                pagamento.getId(),
                pagamento.getPaciente().getId(),
                pagamento.getPaciente().getNome(),
                pagamento.getDataPagamento(),
                pagamento.getValor(),
                situacao,
                dados,
                nota == null ? null : nota.getNumeroNota(),
                nota == null ? null : nota.getDataEmissao(),
                nota == null ? null : nota.getLinkArquivo(),
                nota == null ? null : nota.getObservacoes(),
                emitida ? List.of() : NotaFiscalValidador.pendencias(dados, hoje()),
                emitida ? List.of() : avisos(pagamento, dados, manuais),
                nota == null ? null : nota.getVersion());
    }

    private static List<NotaFiscalPendenciaDTO> avisos(
            Pagamento pagamento, NotaFiscalDadosDTO dados, Set<NotaManual> manuais) {
        List<NotaFiscalPendenciaDTO> avisos = new ArrayList<>(NotaFiscalValidador.avisos(dados));
        if (dados.valor() != null && dados.valor().compareTo(pagamento.getValor()) != 0) {
            avisos.add(new NotaFiscalPendenciaDTO(
                    NotaFiscalValidador.PREFIXO + "valor", "difere do valor atual do pagamento"));
        }
        competenciasPossiveis(pagamento)
                .filter(mes ->
                        manuais.contains(new NotaManual(pagamento.getPaciente().getId(), mes)))
                .findFirst()
                .ifPresent(mes -> avisos.add(new NotaFiscalPendenciaDTO(
                        null,
                        "já há uma nota registrada sem pagamento para o paciente em %s; confira para não emitir duas vezes"
                                .formatted(CompetenciaUtils.format(YearMonth.from(mes))))));
        return avisos;
    }

    /** Nota do registro manual, que não diz de qual pagamento é. */
    private record NotaManual(Long pacienteId, LocalDate competencia) {}

    private Set<NotaManual> notasManuais(Collection<Pagamento> pagamentos) {
        Set<Long> pacientes =
                pagamentos.stream().map(p -> p.getPaciente().getId()).collect(Collectors.toSet());
        Set<LocalDate> competencias = pagamentos.stream()
                .flatMap(NotaFiscalPagamentoService::competenciasPossiveis)
                .collect(Collectors.toSet());
        return repository.findByPagamentoIsNullAndPacienteIdInAndCompetenciaIn(pacientes, competencias).stream()
                .map(n -> new NotaManual(n.getPaciente().getId(), n.getCompetencia()))
                .collect(Collectors.toSet());
    }

    /** O registro manual segue o relatório, pelo mês do pagamento; a proposta segue o período pago. */
    private static Stream<LocalDate> competenciasPossiveis(Pagamento pagamento) {
        return Stream.of(pagamento.getDataPagamento(), pagamento.getPeriodoInicio())
                .map(data -> data.withDayOfMonth(1))
                .distinct();
    }

    /**
     * Sugestão inicial, com o que existir no cadastro e na configuração. O tomador segue a mesma regra do relatório de
     * NFSE: só entra quando o paciente deseja CPF na nota, e é o tomador vinculado ou, sem ele, o próprio paciente.
     */
    private static NotaFiscalDadosDTO propor(Pagamento pagamento, ConfiguracaoFiscal configuracao) {
        // Sem configuração, um registro vazio deixa os campos dela em branco.
        ConfiguracaoFiscal c = configuracao == null ? new ConfiguracaoFiscal() : configuracao;
        LocalDate competencia = pagamento.getPeriodoInicio();
        Paciente paciente = pagamento.getPaciente();
        DadosTomador tomador = DadosTomador.de(paciente);
        Endereco endereco = tomador.endereco() == null ? new Endereco() : tomador.endereco();
        return new NotaFiscalDadosDTO(
                competencia,
                c.getCnpj(),
                c.getRazaoSocial(),
                c.getInscricaoMunicipal(),
                c.getOpcaoSimplesNacional(),
                c.getRegimeApuracaoSimplesNacional(),
                c.getRegimeEspecialTributacao(),
                tomador.cpfCnpj(),
                tomador.nome(),
                tomador.email(),
                tomador.telefone(),
                endereco.getCep(),
                endereco.getLogradouro(),
                endereco.getNumero(),
                null,
                endereco.getBairro(),
                endereco.getCidade(),
                endereco.getUf(),
                endereco.getMunicipioCodigoIbge(),
                c.getMunicipioNome(),
                c.getMunicipioUf(),
                c.getMunicipioCodigoIbge(),
                c.getCodigoTributacaoNacional(),
                c.getCodigoTributacaoMunicipal(),
                c.getCodigoNbs(),
                ConfiguracaoFiscalService.descricaoServico(
                        configuracao, CompetenciaUtils.format(YearMonth.from(competencia))),
                pagamento.getValor(),
                c.getTributacaoIssqn(),
                c.getRetencaoIssqn(),
                c.getCstPisCofins(),
                c.getRetencaoPisCofins(),
                configuracao == null ? null : c.isInformarIbsCbs(),
                c.getCstIbsCbs(),
                c.getClassificacaoTributariaIbsCbs(),
                c.getIndicadorOperacaoIbsCbs(),
                c.getIndicadorDestinatario(),
                c.getAliquotaSimplesNacional());
    }

    private record DadosTomador(String cpfCnpj, String nome, String email, String telefone, Endereco endereco) {

        static DadosTomador de(Paciente paciente) {
            if (!paciente.isCpfNaNota()) {
                return new DadosTomador(null, null, null, null, null);
            }
            Tomador t = paciente.getTomador();
            return t != null
                    ? new DadosTomador(t.getCpfCnpj(), t.getNome(), t.getEmail(), t.getTelefone(), t.getEndereco())
                    : new DadosTomador(
                            paciente.getCpf(),
                            paciente.getNome(),
                            paciente.getEmail(),
                            paciente.getTelefone(),
                            paciente.getEndereco());
        }
    }

    private LocalDate hoje() {
        return LocalDate.now(relogio);
    }
}
