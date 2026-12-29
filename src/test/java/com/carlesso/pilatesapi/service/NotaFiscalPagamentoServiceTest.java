package com.carlesso.pilatesapi.service;

import static com.carlesso.pilatesapi.support.NotaFiscalFixture.dados;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.enderecoTomador;
import static com.carlesso.pilatesapi.support.NotaFiscalFixture.vazia;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import com.carlesso.pilatesapi.dto.NotaFiscalDadosDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmissaoUpdateDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmitidaRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmitirRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalPendenciaDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalRascunhoRequestDTO;
import com.carlesso.pilatesapi.entity.ConfiguracaoFiscal;
import com.carlesso.pilatesapi.entity.Endereco;
import com.carlesso.pilatesapi.entity.NotaFiscalEmitida;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Tomador;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.SituacaoNotaFiscal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.CamposInvalidosException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.ConfiguracaoFiscalRepository;
import com.carlesso.pilatesapi.repository.NotaFiscalEmitidaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.support.ConfiguracaoFiscalFixture;
import com.carlesso.pilatesapi.support.PostgresDataJpaTest;
import com.carlesso.pilatesapi.support.PostgresTestcontainerSupport;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;

/** Nota por pagamento (#303) sobre o PostgreSQL real, com as migrations até a V67. */
@PostgresDataJpaTest
class NotaFiscalPagamentoServiceTest extends PostgresTestcontainerSupport {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final LocalDate HOJE = LocalDate.of(2026, 4, 20);
    private static final LocalDate EMISSAO = LocalDate.of(2026, 4, 15);

    @Autowired
    NotaFiscalEmitidaRepository repository;

    @Autowired
    PagamentoRepository pagamentoRepository;

    @Autowired
    PacienteRepository pacienteRepository;

    @Autowired
    ConfiguracaoFiscalRepository configuracaoRepository;

    @Autowired
    TestEntityManager em;

    NotaFiscalPagamentoService service;
    NotaFiscalEmitidaService registroManual;
    ConfiguracaoFiscalService configuracaoService;

    private int sequencial;

    @BeforeEach
    void setUp() {
        Clock relogio = Clock.fixed(HOJE.atTime(12, 0).atZone(FUSO).toInstant(), FUSO);
        service = new NotaFiscalPagamentoService(repository, pagamentoRepository, configuracaoRepository, relogio);
        registroManual = new NotaFiscalEmitidaService(repository, pacienteRepository);
        registroManual.setSelf(registroManual);
        configuracaoService = new ConfiguracaoFiscalService(configuracaoRepository);
    }

    // ---- proposta

    @Test
    void proposta_semCpfNaNota_vemComAConfiguracaoESemTomador_eNaoGravaNada() {
        configurar();
        Paciente ana = paciente("Ana");
        ana.setEndereco(endereco());
        Pagamento pagamento = pagamento(ana, "250.00");

        var nota = service.buscar(pagamento.getId());

        assertThat(nota.situacao()).isEqualTo(SituacaoNotaFiscal.PENDENTE);
        assertThat(nota.version()).isNull();
        assertThat(nota.pacienteNome()).isEqualTo("Ana");
        assertThat(nota.pendencias()).isEmpty();
        assertThat(nota.avisos()).isEmpty();
        assertThat(nota.dados())
                .isEqualTo(dados(Map.ofEntries(
                        Map.entry("prestadorRazaoSocial", "Estúdio Exemplo Ltda"),
                        Map.entry("prestadorInscricaoMunicipal", "123"),
                        Map.entry("municipioPrestacaoNome", "São Paulo"),
                        Map.entry("municipioPrestacaoUf", "SP"),
                        Map.entry("codigoTributacaoMunicipal", "001"),
                        Map.entry("codigoNbs", "000000001"),
                        Map.entry("cstPisCofins", "08"),
                        Map.entry("retencaoPisCofins", "2"),
                        Map.entry("cstIbsCbs", "200"),
                        Map.entry("classificacaoTributariaIbsCbs", "200001"),
                        Map.entry("indicadorOperacaoIbsCbs", "030101"),
                        Map.entry("indicadorDestinatario", "0"),
                        Map.entry("descricaoServico", "Serviço de exemplo - 04/2026"))));
        em.flush();
        assertThat(repository.count()).isZero();
    }

    @Test
    void proposta_comCpfNaNota_usaOPacienteEAvisaOEnderecoQueFalta() {
        configurar();
        Paciente ana = paciente("Ana");
        ana.setCpfNaNota(true);
        ana.setTelefone("(11) 99999-0000");
        ana.setEndereco(endereco());
        ana.getEndereco().setMunicipioCodigoIbge(null);

        var nota = service.buscar(pagamento(ana, "250.00").getId());

        assertThat(nota.dados().tomadorCpfCnpj()).isEqualTo("12345678909");
        assertThat(nota.dados().tomadorNome()).isEqualTo("Ana");
        assertThat(nota.dados().tomadorEmail()).isEqualTo(ana.getEmail());
        assertThat(nota.dados().tomadorTelefone()).isEqualTo("11999990000");
        assertThat(nota.dados().tomadorCep()).isEqualTo("01001000");
        assertThat(nota.dados().tomadorLogradouro()).isEqualTo("Rua A");
        assertThat(nota.dados().tomadorNumero()).isEqualTo("10");
        assertThat(nota.dados().tomadorBairro()).isEqualTo("Centro");
        assertThat(nota.dados().tomadorMunicipioNome()).isEqualTo("São Paulo");
        assertThat(nota.dados().tomadorMunicipioUf()).isEqualTo("SP");
        assertThat(nota.pendencias()).isEmpty();
        assertThat(campos(nota.avisos())).containsExactly("dados.tomadorMunicipioCodigoIbge");
    }

    @Test
    void proposta_pacienteSemCpfQuePediuCpf_deixaEmBrancoEAponta() {
        configurar();
        Paciente ana = paciente("Ana");
        ana.setCpfNaNota(true);
        ana.setCpf(null);

        var nota = service.buscar(pagamento(ana, "250.00").getId());

        assertThat(nota.dados().tomadorCpfCnpj()).isNull();
        assertThat(campos(nota.pendencias())).containsExactly("dados.tomadorCpfCnpj");
    }

    @Test
    void proposta_comTomadorCnpj_usaOsDadosDeleEExigeEndereco() {
        configurar();
        Tomador empresa = new Tomador();
        empresa.setNome("Empresa Ltda");
        empresa.setCpfCnpj("11222333000181");
        em.persist(empresa);
        Paciente ana = paciente("Ana");
        ana.setCpfNaNota(true);
        ana.setTomador(empresa);
        Long pagamento = pagamento(ana, "250.00").getId();

        var semEndereco = service.buscar(pagamento);
        assertThat(semEndereco.dados().tomadorNome()).isEqualTo("Empresa Ltda");
        assertThat(semEndereco.dados().tomadorEmail()).isNull();
        assertThat(campos(semEndereco.pendencias()))
                .containsExactly(
                        "dados.tomadorCep",
                        "dados.tomadorLogradouro",
                        "dados.tomadorNumero",
                        "dados.tomadorBairro",
                        "dados.tomadorMunicipioCodigoIbge");

        empresa.setEndereco(endereco());
        em.flush();
        em.clear();
        assertThat(service.buscar(pagamento).pendencias()).isEmpty();
        assertThat(service.buscar(pagamento).dados().tomadorMunicipioCodigoIbge())
                .isEqualTo("3550308");
    }

    @Test
    void proposta_semConfiguracao_respondeComPendenciasEDescricaoPadrao() {
        var nota = service.buscar(pagamento(paciente("Ana"), "250.00").getId());

        assertThat(nota.dados().descricaoServico()).isEqualTo("Aulas de Pilates - Competência 04/2026");
        assertThat(nota.dados().informarIbsCbs()).isNull();
        assertThat(campos(nota.pendencias()))
                .contains("dados.prestadorCnpj", "dados.codigoTributacaoNacional", "dados.informarIbsCbs");
    }

    // ---- rascunho

    @Test
    void rascunho_guardaTodosOsCamposSemMudarOCadastroNemAConfiguracao() {
        configurar();
        Paciente ana = paciente("Ana");
        Long id = pagamento(ana, "250.00").getId();
        // Um valor diferente por campo, para pegar qualquer troca de ordem entre DTO, entidade e coluna.
        NotaFiscalDadosDTO todos = todosOsCampos();

        var salvo = service.salvarRascunho(id, new NotaFiscalRascunhoRequestDTO(todos, null));
        em.clear();

        assertThat(salvo.situacao()).isEqualTo(SituacaoNotaFiscal.RASCUNHO);
        assertThat(salvo.version()).isZero();
        assertThat(service.buscar(id).dados()).isEqualTo(todos);
        assertThat(campos(service.buscar(id).avisos())).contains("dados.valor");
        assertThat(em.find(Paciente.class, ana.getId()).getNome()).isEqualTo("Ana");
        assertThat(configuracaoService.buscar().orElseThrow().razaoSocial()).isEqualTo("Estúdio Exemplo Ltda");
        assertThat(linha(id, "tomador_nome")).isEqualTo("Tomador");
        assertThat(linha(id, "codigo_nbs")).isEqualTo("987654321");
        assertThat(linha(id, "indicador_destinatario")).hasToString("1");
    }

    @Test
    void rascunhoTodoEmBranco_podeSerSalvoERelido() {
        Long id = pagamento(paciente("Ana"), "250.00").getId();
        NotaFiscalDadosDTO vazio = vazia();

        service.salvarRascunho(id, new NotaFiscalRascunhoRequestDTO(vazio, null));
        em.clear();

        assertThat(service.buscar(id).dados()).isEqualTo(vazio);
        assertThat(repository.findByPagamentoId(id).orElseThrow().getCompetencia())
                .isEqualTo(LocalDate.of(2026, 4, 1));
    }

    @Test
    void mudarCadastroOuConfiguracaoDepois_naoMudaORascunho_eDescartarRefazAProposta() {
        configurar();
        Paciente ana = paciente("Ana");
        ana.setCpfNaNota(true);
        Long id = pagamento(ana, "250.00").getId();
        var salvo = service.salvarRascunho(
                id, new NotaFiscalRascunhoRequestDTO(service.buscar(id).dados(), null));

        ana.setNome("Ana Maria");
        configuracaoService.salvar(
                ConfiguracaoFiscalFixture.dto(Map.of("version", 0, "codigoTributacaoNacional", "111111")));
        em.flush();
        em.clear();

        assertThat(service.buscar(id).dados()).isEqualTo(salvo.dados());

        service.descartarRascunho(id, salvo.version());
        em.flush();
        em.clear();

        var proposta = service.buscar(id);
        assertThat(proposta.situacao()).isEqualTo(SituacaoNotaFiscal.PENDENTE);
        assertThat(proposta.dados().tomadorNome()).isEqualTo("Ana Maria");
        assertThat(proposta.dados().codigoTributacaoNacional()).isEqualTo("111111");
        service.descartarRascunho(id, null);
    }

    @Test
    void versaoAusenteOuAntiga_conflita() {
        Long id = pagamento(paciente("Ana"), "250.00").getId();
        // Versão de um rascunho que alguém já descartou.
        assertThatThrownBy(() -> service.salvarRascunho(id, rascunho(Map.of(), 0L)))
                .isInstanceOf(OptimisticLockingFailureException.class);

        service.salvarRascunho(id, rascunho(Map.of(), null));
        var segunda = service.salvarRascunho(id, rascunho(Map.of("tomadorNome", "B"), 0L));

        assertThat(segunda.version()).isEqualTo(1L);
        assertThatThrownBy(() -> service.salvarRascunho(id, rascunho(Map.of(), null)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> service.salvarRascunho(id, rascunho(Map.of(), 0L)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> service.descartarRascunho(id, 0L))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> service.emitir(id, emitir(Map.of(), "1", EMISSAO, 0L)))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    // ---- emissão

    @Test
    void emitir_gravaOsDadosEnviados_eDepoisSoOAcessorioPodeMudar() {
        Paciente ana = paciente("Ana");
        ana.setAtivo(false);
        Long id = pagamento(ana, "250.00").getId();

        var emitida = service.emitir(
                id,
                new NotaFiscalEmitirRequestDTO(
                        dados(Map.of("dataCompetencia", "2026-03-10")), " 42 ", EMISSAO, " ", "obs", null));
        em.clear();

        assertThat(emitida.situacao()).isEqualTo(SituacaoNotaFiscal.EMITIDA);
        assertThat(emitida.numeroNota()).isEqualTo("42");
        assertThat(emitida.linkArquivo()).isNull();
        assertThat(emitida.pendencias()).isEmpty();
        assertThat(repository.findByPagamentoId(id).orElseThrow().getCompetencia())
                .isEqualTo(LocalDate.of(2026, 3, 1));

        assertThatThrownBy(() -> service.salvarRascunho(id, rascunho(Map.of(), 0L)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.descartarRascunho(id, 0L)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.emitir(id, emitir(Map.of(), "43", EMISSAO, 0L)))
                .isInstanceOf(ConflictException.class);

        var corrigida = service.corrigirEmissao(
                id, new NotaFiscalEmissaoUpdateDTO("43", HOJE, "https://exemplo.com/n.pdf", null, 0L));
        assertThat(corrigida.numeroNota()).isEqualTo("43");
        assertThat(corrigida.dataEmissao()).isEqualTo(HOJE);
        assertThat(corrigida.linkArquivo()).isEqualTo("https://exemplo.com/n.pdf");
        assertThat(corrigida.observacoes()).isNull();
        assertThat(corrigida.dados()).isEqualTo(emitida.dados());
        assertThat(corrigida.version()).isEqualTo(1L);

        assertThatThrownBy(
                        () -> service.corrigirEmissao(id, new NotaFiscalEmissaoUpdateDTO("44", HOJE, null, null, null)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThatThrownBy(() -> service.corrigirEmissao(
                        id, new NotaFiscalEmissaoUpdateDTO("44", LocalDate.of(2026, 3, 9), null, null, 1L)))
                .asInstanceOf(type(CamposInvalidosException.class))
                .extracting(e -> nomes(e.getCampos()))
                .isEqualTo(List.of("dataEmissao"));
    }

    @Test
    void emitir_comProblemas_listaTodosDeUmaVezENaoGrava() {
        Long id = pagamento(paciente("Ana"), "250.00").getId();

        assertThatThrownBy(() -> service.emitir(
                        id, emitir(Map.of("valor", "0", "prestadorCnpj", "", "retencaoIssqn", "9"), " ", null, null)))
                .asInstanceOf(type(CamposInvalidosException.class))
                .extracting(e -> nomes(e.getCampos()))
                .isEqualTo(List.of(
                        "numeroNota", "dataEmissao", "dados.prestadorCnpj", "dados.valor", "dados.retencaoIssqn"));
        assertThatThrownBy(() -> service.emitir(id, emitir(Map.of(), "1", HOJE.plusDays(1), null)))
                .asInstanceOf(type(CamposInvalidosException.class))
                .extracting(e -> nomes(e.getCampos()))
                .isEqualTo(List.of("dataEmissao"));
        assertThatThrownBy(
                        () -> service.emitir(id, emitir(Map.of("dataCompetencia", "2026-04-16"), "1", EMISSAO, null)))
                .asInstanceOf(type(CamposInvalidosException.class))
                .extracting(e -> nomes(e.getCampos()))
                .isEqualTo(List.of("dados.dataCompetencia"));

        assertThat(repository.count()).isZero();
    }

    @Test
    void pagamentoNaoConfirmadoOuInexistente_eRecusado() {
        Pagamento pendente = pagamento(paciente("Ana"), "250.00");
        pendente.setStatus(StatusPagamento.PENDENTE);
        Long id = pendente.getId();

        assertThatThrownBy(() -> service.buscar(id)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.salvarRascunho(id, rascunho(Map.of(), null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.emitir(id, emitir(Map.of(), "1", EMISSAO, null)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.buscar(-1L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.descartarRascunho(-1L, null)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void corrigirEmissao_deNotaNaoEmitida_eRecusada() {
        Long id = pagamento(paciente("Ana"), "250.00").getId();
        service.salvarRascunho(id, rascunho(Map.of(), null));

        assertThatThrownBy(
                        () -> service.corrigirEmissao(id, new NotaFiscalEmissaoUpdateDTO("1", EMISSAO, null, null, 0L)))
                .isInstanceOf(BusinessException.class);
    }

    // ---- convivência com o registro manual e a lista

    @Test
    void doisPagamentosNoMes_temNotasIndependentes_eOManualContinuaUnicoPorCompetencia() {
        Paciente ana = paciente("Ana");
        Pagamento primeiro = pagamento(ana, "250.00");
        Pagamento segundo = pagamento(ana, "80.00");
        service.emitir(primeiro.getId(), emitir(Map.of(), "1", EMISSAO, null));
        service.salvarRascunho(segundo.getId(), rascunho(Map.of("valor", "80.00"), null));

        registroManual.registrar(manual(ana, "10"));
        registroManual.registrar(manual(ana, "11"));
        em.flush();
        em.clear();

        assertThat(service.buscar(primeiro.getId()).numeroNota()).isEqualTo("1");
        assertThat(service.buscar(segundo.getId()).dados().valor()).isEqualByComparingTo("80.00");
        assertThat(repository.count()).isEqualTo(3);

        var emitidas = registroManual
                .listarPorPaciente(ana.getId(), PageRequest.of(0, 10))
                .getContent();
        assertThat(emitidas).extracting("numeroNota").containsExactlyInAnyOrder("1", "11");
        assertThat(emitidas).extracting("pagamentoId").containsExactlyInAnyOrder(primeiro.getId(), null);
    }

    @Test
    void rascunho_naoContaComoNotaAnterior() {
        Paciente ana = paciente("Ana");
        Long id = pagamento(ana, "250.00").getId();
        List<Long> ids = List.of(ana.getId());
        LocalDate maio = LocalDate.of(2026, 5, 1);

        service.salvarRascunho(id, rascunho(Map.of(), null));
        assertThat(repository.findPacienteIdsComNotaEmitidaAntes(ids, maio)).isEmpty();

        service.emitir(id, emitir(Map.of(), "1", EMISSAO, 0L));
        assertThat(repository.findPacienteIdsComNotaEmitidaAntes(ids, maio)).containsExactly(ana.getId());
    }

    @Test
    void listar_filtraPorMesESituacao_eAvisaDeNotaManual() {
        configurar();
        Paciente bia = paciente("Bia");
        Pagamento emitida = pagamento(paciente("Ana"), "250.00");
        Pagamento rascunho = pagamento(bia, "250.00");
        Pagamento pendente = pagamento(paciente("Caio"), "250.00");
        pagamento(paciente("Davi"), "250.00").setDataPagamento(LocalDate.of(2026, 5, 1));
        pagamento(paciente("Eva"), "250.00").setStatus(StatusPagamento.PENDENTE);
        service.emitir(emitida.getId(), emitir(Map.of(), "7", EMISSAO, null));
        service.salvarRascunho(rascunho.getId(), rascunho(Map.of("valor", "200.00"), null));
        registroManual.registrar(manual(bia, "10"));
        em.flush();
        em.clear();

        var todas = service.listar("04/2026", null);

        assertThat(todas)
                .extracting(NotaFiscalPagamentoResumoDTO::situacao)
                .containsExactly(SituacaoNotaFiscal.EMITIDA, SituacaoNotaFiscal.RASCUNHO, SituacaoNotaFiscal.PENDENTE);
        assertThat(todas.get(0).numeroNota()).isEqualTo("7");
        assertThat(todas.get(1).valorNota()).isEqualByComparingTo("200.00");
        assertThat(todas.get(1).valorPagamento()).isEqualByComparingTo("250.00");
        assertThat(campos(todas.get(1).avisos())).containsExactly("dados.valor", null);
        assertThat(todas.get(1).avisos().get(1).mensagem()).contains("04/2026");
        assertThat(todas.get(2).avisos()).isEmpty();
        assertThat(service.listar("04/2026", SituacaoNotaFiscal.PENDENTE))
                .extracting(NotaFiscalPagamentoResumoDTO::pagamentoId)
                .containsExactly(pendente.getId());
        assertThat(service.listar("01/2020", null)).isEmpty();
        assertThatThrownBy(() -> service.listar("2026-04", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void banco_recusaSegundaNotaDoPagamento() {
        Pagamento pagamento = pagamento(paciente("Ana"), "250.00");
        service.salvarRascunho(pagamento.getId(), rascunho(Map.of(), null));

        assertThatThrownBy(() -> em.persistAndFlush(notaDireta(pagamento.getPaciente(), pagamento, "2026-05-01")))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("uk_notas_fiscais_pagamento");
    }

    @Test
    void banco_recusaRascunhoSemPagamento() {
        NotaFiscalEmitida solta = notaDireta(paciente("Ana"), null, "2026-04-01");

        assertThatThrownBy(() -> em.persistAndFlush(solta))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("ck_notas_fiscais_situacao");
    }

    // ---- apoio

    private static NotaFiscalDadosDTO todosOsCampos() {
        Map<String, Object> campos = enderecoTomador();
        campos.putAll(Map.ofEntries(
                Map.entry("dataCompetencia", "2026-04-02"),
                Map.entry("prestadorRazaoSocial", "Prestador"),
                Map.entry("prestadorInscricaoMunicipal", "777"),
                Map.entry("opcaoSimplesNacional", "3"),
                Map.entry("regimeApuracaoSimplesNacional", "2"),
                Map.entry("regimeEspecialTributacao", "5"),
                Map.entry("tomadorCpfCnpj", "12ABC34501DE35"),
                Map.entry("tomadorNome", "Tomador"),
                Map.entry("tomadorEmail", "t@exemplo.com"),
                Map.entry("tomadorTelefone", "1133334444"),
                Map.entry("tomadorComplemento", "Sala 9"),
                Map.entry("tomadorMunicipioNome", "Campinas"),
                Map.entry("tomadorMunicipioUf", "SP"),
                Map.entry("tomadorMunicipioCodigoIbge", "3509502"),
                Map.entry("municipioPrestacaoNome", "Curitiba"),
                Map.entry("municipioPrestacaoUf", "PR"),
                Map.entry("municipioPrestacaoCodigoIbge", "4106902"),
                Map.entry("codigoTributacaoNacional", "123456"),
                Map.entry("codigoTributacaoMunicipal", "789"),
                Map.entry("codigoNbs", "987654321"),
                Map.entry("descricaoServico", "Linha 1\nLinha 2"),
                Map.entry("valor", "199.90"),
                Map.entry("tributacaoIssqn", "4"),
                Map.entry("retencaoIssqn", "2"),
                Map.entry("cstPisCofins", "08"),
                Map.entry("retencaoPisCofins", "9"),
                Map.entry("informarIbsCbs", true),
                Map.entry("cstIbsCbs", "200"),
                Map.entry("classificacaoTributariaIbsCbs", "200001"),
                Map.entry("indicadorOperacaoIbsCbs", "030101"),
                Map.entry("indicadorDestinatario", "1"),
                Map.entry("aliquotaSimplesNacional", "6.54")));
        NotaFiscalDadosDTO dados = dados(campos);
        assertThat(dados).hasNoNullFieldsOrProperties();
        return dados;
    }

    private Object linha(Long pagamentoId, String coluna) {
        return em.getEntityManager()
                .createNativeQuery("select " + coluna + " from notas_fiscais_emitidas where pagamento_id = ?1")
                .setParameter(1, pagamentoId)
                .getSingleResult();
    }

    private static NotaFiscalRascunhoRequestDTO rascunho(Map<String, ?> alteracoes, Long version) {
        return new NotaFiscalRascunhoRequestDTO(dados(alteracoes), version);
    }

    private static NotaFiscalEmitirRequestDTO emitir(
            Map<String, ?> alteracoes, String numero, LocalDate emissao, Long version) {
        return new NotaFiscalEmitirRequestDTO(dados(alteracoes), numero, emissao, null, null, version);
    }

    private static NotaFiscalEmitidaRequestDTO manual(Paciente paciente, String numero) {
        return new NotaFiscalEmitidaRequestDTO(paciente.getId(), "04/2026", numero, EMISSAO, null, null, null);
    }

    private static NotaFiscalEmitida notaDireta(Paciente paciente, Pagamento pagamento, String competencia) {
        NotaFiscalEmitida nota = new NotaFiscalEmitida();
        nota.setPaciente(paciente);
        nota.setPagamento(pagamento);
        nota.setSituacao(SituacaoNotaFiscal.RASCUNHO);
        nota.setCompetencia(LocalDate.parse(competencia));
        return nota;
    }

    private static List<String> campos(List<NotaFiscalPendenciaDTO> itens) {
        return itens.stream().map(NotaFiscalPendenciaDTO::campo).toList();
    }

    private static List<String> nomes(List<CampoInvalido> itens) {
        return itens.stream().map(CampoInvalido::campo).toList();
    }

    private void configurar() {
        configuracaoService.salvar(ConfiguracaoFiscalFixture.dto(Map.ofEntries(
                Map.entry("inscricaoMunicipal", "123"),
                Map.entry("codigoTributacaoMunicipal", "001"),
                Map.entry("codigoNbs", "000000001"),
                Map.entry("cstPisCofins", "08"),
                Map.entry("retencaoPisCofins", "2"),
                Map.entry("cstIbsCbs", "200"),
                Map.entry("classificacaoTributariaIbsCbs", "200001"),
                Map.entry("indicadorOperacaoIbsCbs", "030101"),
                Map.entry("indicadorDestinatario", "0"))));
        assertThat(em.find(ConfiguracaoFiscal.class, ConfiguracaoFiscal.ID_UNICO))
                .isNotNull();
    }

    private static Endereco endereco() {
        return new Endereco("Rua A", "10", "Centro", "São Paulo", "SP", "01001-000", "3550308");
    }

    private Paciente paciente(String nome) {
        sequencial++;
        Paciente paciente = new Paciente();
        paciente.setNome(nome);
        paciente.setEmail("nota" + sequencial + "@email.com");
        paciente.setCpf(sequencial == 1 ? "123.456.789-09" : String.format("7%010d", sequencial));
        return em.persist(paciente);
    }

    private Pagamento pagamento(Paciente paciente, String valor) {
        Plano plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal(valor));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY));
        plano.setHorario(LocalTime.of(14, 0));
        plano.setDataInicio(LocalDate.of(2026, 4, 1));
        em.persist(plano);

        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(new BigDecimal(valor));
        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataPagamento(LocalDate.of(2026, 4, 5));
        pagamento.setDataVencimento(LocalDate.of(2026, 4, 10));
        pagamento.setPeriodoInicio(LocalDate.of(2026, 4, 1));
        pagamento.setPeriodoFim(LocalDate.of(2026, 4, 30));
        pagamento.setAulasPacote(4);
        return em.persistAndFlush(pagamento);
    }
}
