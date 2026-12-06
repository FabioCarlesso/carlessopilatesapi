package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.dto.ConversaoReservaResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.metrics.BusinessMetrics;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoCorrecaoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import com.carlesso.pilatesapi.util.PaginacaoGuard;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PagamentoService {

    private static final Logger log = LoggerFactory.getLogger(PagamentoService.class);

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    /**
     * Campos aceitos em {@code sort} na listagem global. Sem a lista, um campo inexistente chegaria ao Spring Data como
     * {@code PropertyReferenceException} e viraria 500; e um campo existente mas não pensado para isso (ex.:
     * {@code plano.paciente.cpf}) seria aceito em silêncio.
     */
    static final Set<String> CAMPOS_ORDENAVEIS = Set.of("dataVencimento", "valor", "status", "paciente.nome");

    /** Sem {@code paciente.nome}: na listagem de um único paciente, ordenar pelo nome dele não muda nada. */
    static final Set<String> CAMPOS_ORDENAVEIS_POR_PACIENTE = Set.of("dataVencimento", "valor", "status");

    /**
     * Teto de linhas da exportação de cobranças (#232). O volume do estúdio fica muito abaixo disso; o teto existe para
     * um filtro aberto demais não montar uma planilha gigante em memória.
     */
    static final int LIMITE_EXPORTACAO = 5_000;

    private final PagamentoRepository pagamentoRepository;
    private final PacienteRepository pacienteRepository;
    private final PlanoRepository planoRepository;
    private final AulaService aulaService;
    private final AulaRepository aulaRepository;
    private final AppProperties appProperties;
    private final BusinessMetrics businessMetrics;
    private final Clock relogio;
    private final PagamentoCorrecaoRepository pagamentoCorrecaoRepository;

    @Autowired
    public PagamentoService(
            PagamentoRepository pagamentoRepository,
            PacienteRepository pacienteRepository,
            PlanoRepository planoRepository,
            AulaService aulaService,
            AulaRepository aulaRepository,
            AppProperties appProperties,
            BusinessMetrics businessMetrics,
            PagamentoCorrecaoRepository pagamentoCorrecaoRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(
                pagamentoRepository,
                pacienteRepository,
                planoRepository,
                aulaService,
                aulaRepository,
                appProperties,
                businessMetrics,
                pagamentoCorrecaoRepository,
                Clock.system(ZoneId.of(fusoHorario)));
    }

    PagamentoService(
            PagamentoRepository pagamentoRepository,
            PacienteRepository pacienteRepository,
            PlanoRepository planoRepository,
            AulaService aulaService,
            AulaRepository aulaRepository,
            AppProperties appProperties,
            BusinessMetrics businessMetrics,
            PagamentoCorrecaoRepository pagamentoCorrecaoRepository,
            Clock relogio) {
        this.pagamentoCorrecaoRepository = pagamentoCorrecaoRepository;
        this.relogio = relogio;
        this.pagamentoRepository = pagamentoRepository;
        this.pacienteRepository = pacienteRepository;
        this.planoRepository = planoRepository;
        this.aulaService = aulaService;
        this.aulaRepository = aulaRepository;
        this.appProperties = appProperties;
        this.businessMetrics = businessMetrics;
    }

    @Transactional
    public PagamentoResponseDTO criar(PagamentoRequestDTO dto) {
        Paciente paciente = pacienteRepository
                .findById(dto.pacienteId())
                .orElseThrow(() -> new ResourceNotFoundException("Paciente não encontrado: " + dto.pacienteId()));

        if (!paciente.isAtivo()) {
            throw new BusinessException("Paciente inativo não pode receber novas cobranças");
        }

        Plano plano = planoRepository
                .findById(dto.planoId())
                .orElseThrow(() -> new ResourceNotFoundException("Plano não encontrado: " + dto.planoId()));

        int aulasPacote = aulasPacoteValidas(dto.aulasPacote(), plano);
        Reserva reserva = reservaValida(dto.reservaInicio(), dto.reservaFim(), plano, dto.periodoInicio(), aulasPacote);
        BigDecimal valor = valorDaCobranca(dto.valor(), plano, aulasPacote, reserva);

        // O período termina na última aula do pacote (#243), e não mais no fim do mês de calendário.
        LocalDate periodoFim = AulaService.fimDoPacote(plano, dto.periodoInicio(), aulasPacote);

        if (pagamentoRepository.existsByPlanoAndPeriodoInicioAndTipo(plano, dto.periodoInicio(), TipoCobranca.PACOTE)) {
            throw new ConflictException(
                    "Já existe um pagamento para este plano no período iniciado em " + dto.periodoInicio());
        }

        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(valor);
        pagamento.setAulasPacote(aulasPacote);
        pagamento.definirReserva(reserva.inicio(), reserva.fim(), reserva.percentual());
        pagamento.setDataVencimento(dto.dataVencimento());
        pagamento.setPeriodoInicio(dto.periodoInicio());
        pagamento.setPeriodoFim(periodoFim);

        Pagamento salvo = pagamentoRepository.save(pagamento);
        // As aulas nascem com a cobrança (#284): quem treina antes de pagar já aparece na agenda e ocupa a vaga.
        aulaService.gerarAulas(salvo);
        log.info(
                "Cobrança criada: pagamentoId={}, pacienteId={}, planoId={}, valor={}, aulasPacote={}, vencimento={}",
                salvo.getId(),
                paciente.getId(),
                plano.getId(),
                salvo.getValor(),
                aulasPacote,
                salvo.getDataVencimento());
        return comContadores(salvo);
    }

    /**
     * Ajusta o pacote de uma cobrança ainda não paga (#262) — tipicamente a renovação que o scheduler já gerou, quando o
     * paciente avisa que vai fazer menos sessões no mês. Recalcula o {@code periodoFim}; o início não muda. As aulas já
     * geradas acompanham o pacote novo (#284).
     *
     * <p>Só vale para a cobrança mais recente do plano: mudar o fim de uma cobrança que já tem sucessora abriria buraco
     * ou sobreposição entre os períodos. O lock de escrita impede que a confirmação, gerando as aulas do pacote antigo,
     * corra junto com o ajuste.
     *
     * @throws ConflictException ({@code 409}) se o pagamento já foi confirmado ou o ajuste mexeria em aula já realizada,
     *     confirmada ou com sessão
     * @throws BusinessException ({@code 422}) se não for a cobrança mais recente do plano
     * @throws IllegalArgumentException ({@code 400}) com pacote maior que o do plano ou valor abaixo do plano no pacote
     *     cheio
     */
    @Transactional
    public PagamentoResponseDTO ajustarPacote(Long id, PagamentoPacoteRequestDTO dto) {
        Pagamento pagamento = pagamentoRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + id));

        if (pagamento.getStatus() == StatusPagamento.PAGO) {
            throw new ConflictException("Pagamento já confirmado: para mudar valor ou pacote, use a correção");
        }
        if (pagamento.isComplemento()) {
            throw new BusinessException("Cobrança complementar de aula convertida não tem pacote de aulas");
        }

        Plano plano = pagamento.getPlano();
        boolean maisRecente = pagamentoRepository
                .findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE)
                .map(ultimo -> ultimo.getId().equals(pagamento.getId()))
                .orElse(true);
        if (!maisRecente) {
            throw new BusinessException(
                    "Só a cobrança mais recente do plano pode ter o pacote ajustado: esta já tem uma cobrança seguinte");
        }

        int aulasPacote = aulasPacoteValidas(dto.aulasPacote(), plano);
        Reserva reserva =
                reservaValida(dto.reservaInicio(), dto.reservaFim(), plano, pagamento.getPeriodoInicio(), aulasPacote);
        BigDecimal valor = valorDaCobranca(dto.valor(), plano, aulasPacote, reserva);

        int aulasAnterior = pagamento.getAulasPacote();
        pagamento.setAulasPacote(aulasPacote);
        pagamento.setValor(valor);
        pagamento.definirReserva(reserva.inicio(), reserva.fim(), reserva.percentual());
        pagamento.setPeriodoFim(AulaService.fimDoPacote(plano, pagamento.getPeriodoInicio(), aulasPacote));
        Pagamento salvo = pagamentoRepository.save(pagamento);
        List<Aula> aulas = aulaRepository.findTodasDoPagamento(id);
        aulaService.ajustarAulasDoPacote(
                pagamento, aulasAnterior, aulas, pagamentoRepository.idsConvertidas(aulas), LocalDate.now(relogio));

        log.info(
                "Pacote da cobrança ajustado: pagamentoId={}, aulasPacote={}, aulasReservadas={}, valor={}, periodoFim={}",
                salvo.getId(),
                aulasPacote,
                reserva.reservadas(),
                valor,
                salvo.getPeriodoFim());
        return comContadores(salvo);
    }

    /** Pacote informado ou, ausente, o do plano; de 1 até o pacote do plano (#262). */
    private static int aulasPacoteValidas(Integer informado, Plano plano) {
        int pacoteDoPlano = plano.getTamanhoDoPacote();
        if (informado == null) {
            return pacoteDoPlano;
        }
        if (informado < 1 || informado > pacoteDoPlano) {
            throw new IllegalArgumentException(
                    "aulasPacote (%d) deve estar entre 1 e o pacote do plano (%d)".formatted(informado, pacoteDoPlano));
        }
        return informado;
    }

    /**
     * Período de ausência da cobrança (#263), já com as aulas reservadas contadas sobre as datas do pacote. As duas
     * pontas vêm juntas ou nenhuma; o período precisa conter ao menos uma data do pacote.
     *
     * @throws IllegalArgumentException ({@code 400}) com uma ponta só ou o fim antes do início
     * @throws BusinessException ({@code 422}) se nenhuma data do pacote cai no período
     */
    private Reserva reservaValida(LocalDate inicio, LocalDate fim, Plano plano, LocalDate periodoInicio, int aulas) {
        if (inicio == null && fim == null) {
            return Reserva.SEM_RESERVA;
        }
        if (inicio == null || fim == null) {
            throw new IllegalArgumentException("reservaInicio e reservaFim devem ser informados juntos");
        }
        if (fim.isBefore(inicio)) {
            throw new IllegalArgumentException("reservaFim não pode ser anterior a reservaInicio");
        }
        int reservadas = (int) AulaService.datasDoPacote(plano, periodoInicio, aulas).stream()
                .filter(data -> !data.isBefore(inicio) && !data.isAfter(fim))
                .count();
        if (reservadas == 0) {
            throw new BusinessException(
                    "O período de ausência (%s a %s) não contém nenhuma aula do pacote".formatted(inicio, fim));
        }
        return new Reserva(inicio, fim, appProperties.cobranca().percentualReserva(), reservadas);
    }

    /**
     * Valor informado ou, ausente, o sugerido (#262, #263). O mínimo igual ao valor do plano só vale para o pacote cheio
     * sem reserva: no proporcional e na reserva, o valor é livre para a recepção ajustar.
     */
    private static BigDecimal valorDaCobranca(BigDecimal informado, Plano plano, int aulasPacote, Reserva reserva) {
        int pacoteDoPlano = plano.getTamanhoDoPacote();
        if (informado == null) {
            return valorSugerido(plano, aulasPacote - reserva.reservadas(), reserva.reservadas(), reserva.percentual());
        }
        if (aulasPacote == pacoteDoPlano && reserva.reservadas() == 0 && informado.compareTo(plano.getValor()) < 0) {
            throw new IllegalArgumentException(
                    "Valor do pagamento (R$ %s) não pode ser menor que o valor do plano (R$ %s)"
                            .formatted(informado, plano.getValor()));
        }
        return informado;
    }

    /**
     * Valor do plano × aulas ÷ pacote do plano, em 2 casas (meio para cima). Multiplicar antes de dividir evita somar o
     * arredondamento do valor por aula: R$ 200 × 5 ÷ 12 = R$ 83,33, e não 5 × R$ 16,67 = R$ 83,35.
     */
    static BigDecimal valorProporcional(Plano plano, int aulasPacote) {
        return valorSugerido(plano, aulasPacote, 0, null);
    }

    /**
     * Valor do plano × (normais × 100 + reservadas × percentual) ÷ (pacote do plano × 100), em 2 casas (meio para cima)
     * (#263). É {@code valorSessão × normais + valorSessão × percentual × reservadas}, com a mesma ordem do
     * proporcional — multiplicar antes de dividir. R$ 400 com 8 aulas, 5 normais e 3 reservadas a 70%: R$ 355,00.
     */
    static BigDecimal valorSugerido(Plano plano, int normais, int reservadas, BigDecimal percentual) {
        BigDecimal pesos = BigDecimal.valueOf(normais * 100L);
        if (reservadas > 0) {
            pesos = pesos.add(percentual.multiply(BigDecimal.valueOf(reservadas)));
        }
        return plano.getValor()
                .multiply(pesos)
                .divide(BigDecimal.valueOf(plano.getTamanhoDoPacote() * 100L), 2, RoundingMode.HALF_UP);
    }

    /** Período de ausência resolvido de uma cobrança: datas, percentual e quantas aulas do pacote ele reserva. */
    private record Reserva(LocalDate inicio, LocalDate fim, BigDecimal percentual, int reservadas) {
        static final Reserva SEM_RESERVA = new Reserva(null, null, null, 0);
    }

    /**
     * Confirma o pagamento. A forma é registrada aqui, e não na criação, porque só na confirmação ela vira fato (#215).
     * Por ora é opcional: {@code null} grava o pagamento sem forma, como antes, até o frontend passar a enviá-la.
     */
    @Transactional
    public PagamentoResponseDTO pagar(Long id, LocalDate dataPagamento, FormaPagamento formaPagamento) {
        // Mesmo lock do ajuste de pacote (#262): sem ele, a confirmação leria o pacote antigo e o UPDATE dela
        // sobrescreveria em silêncio um ajuste feito ao mesmo tempo, gerando as aulas do pacote errado.
        Pagamento pagamento = pagamentoRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + id));

        if (pagamento.getStatus() == StatusPagamento.PAGO) {
            log.warn("Confirmação de pagamento rejeitada (já confirmado): pagamentoId={}", id);
            throw new ConflictException("Pagamento já foi confirmado");
        }

        pagamento.setStatus(StatusPagamento.PAGO);
        pagamento.setDataPagamento(dataPagamento != null ? dataPagamento : LocalDate.now());
        pagamento.setFormaPagamento(formaPagamento);
        pagamentoRepository.save(pagamento);

        // As aulas nascem na criação (#284); aqui, só as da cobrança anterior a essa regra. O complemento de uma aula
        // convertida (#263) não tem pacote: a aula já existe.
        if (!pagamento.isComplemento() && !aulaRepository.existsByPagamentoId(id)) {
            aulaService.gerarAulas(pagamento);
        }

        businessMetrics.registrarPagamentoConfirmado();
        log.info(
                "Pagamento confirmado: pagamentoId={}, pacienteId={}, valor={}, dataPagamento={}, formaPagamento={}",
                pagamento.getId(),
                pagamento.getPaciente().getId(),
                pagamento.getValor(),
                pagamento.getDataPagamento(),
                pagamento.getFormaPagamento());
        return comContadores(pagamento);
    }

    @Transactional(readOnly = true)
    public PagamentoResponseDTO buscarPorId(Long id) {
        return comContadores(encontrar(id));
    }

    @Transactional(readOnly = true)
    public Page<PagamentoResponseDTO> listarPorPaciente(Long pacienteId, Pageable pageable) {
        return comContadores(pagamentoRepository.findByPacienteId(
                pacienteId,
                PaginacaoGuard.comDesempatePorId(pageable, CAMPOS_ORDENAVEIS_POR_PACIENTE, Sort.Direction.DESC)));
    }

    /**
     * Listagem global paginada para a gestão de inadimplência (issue #196). Todos os filtros são opcionais e
     * combináveis; a faixa de vencimento é inclusiva nas duas pontas e pode ser aberta de um dos lados.
     */
    @Transactional(readOnly = true)
    public Page<PagamentoResponseDTO> listar(
            List<StatusPagamento> status,
            LocalDate vencimentoDe,
            LocalDate vencimentoAte,
            Long pacienteId,
            FormaPagamento formaPagamento,
            Pageable pageable) {
        if (vencimentoDe != null && vencimentoAte != null && vencimentoDe.isAfter(vencimentoAte)) {
            throw new IllegalArgumentException("vencimentoDe não pode ser posterior a vencimentoAte");
        }
        return comContadores(pagamentoRepository.findAll(
                filtros(status, vencimentoDe, vencimentoAte, pacienteId, formaPagamento),
                PaginacaoGuard.comDesempatePorId(pageable, CAMPOS_ORDENAVEIS, Sort.Direction.ASC)));
    }

    /**
     * Mesma consulta da {@link #listar listagem global}, sem paginação, para a exportação em XLSX (#232): mesmos
     * filtros, mesma validação e mesma ordenação, então a planilha traz exatamente as linhas das páginas somadas.
     *
     * @throws IllegalArgumentException ({@code 400}) com faixa invertida, campo de ordenação não aceito ou mais de
     *     {@value #LIMITE_EXPORTACAO} pagamentos no filtro
     */
    @Transactional(readOnly = true)
    public List<Pagamento> listarParaExportacao(
            List<StatusPagamento> status,
            LocalDate vencimentoDe,
            LocalDate vencimentoAte,
            Long pacienteId,
            FormaPagamento formaPagamento,
            Sort sort) {
        if (vencimentoDe != null && vencimentoAte != null && vencimentoDe.isAfter(vencimentoAte)) {
            throw new IllegalArgumentException("vencimentoDe não pode ser posterior a vencimentoAte");
        }
        // Uma linha a mais que o teto: se ela vier, o filtro passou do limite, sem precisar de um count separado.
        Pageable limite = PaginacaoGuard.comDesempatePorId(
                PageRequest.of(0, LIMITE_EXPORTACAO + 1, sort), CAMPOS_ORDENAVEIS, Sort.Direction.ASC);
        List<Pagamento> pagamentos = pagamentoRepository
                .findAll(filtros(status, vencimentoDe, vencimentoAte, pacienteId, formaPagamento), limite)
                .getContent();
        if (pagamentos.size() > LIMITE_EXPORTACAO) {
            throw new IllegalArgumentException("Exportação limitada a " + LIMITE_EXPORTACAO
                    + " pagamentos; restrinja os filtros (status, vencimento ou paciente)");
        }
        return pagamentos;
    }

    @Transactional
    public int atualizarVencidos() {
        List<Pagamento> vencidos =
                pagamentoRepository.findByStatusAndDataVencimentoBefore(StatusPagamento.PENDENTE, LocalDate.now());
        vencidos.forEach(p -> p.setStatus(StatusPagamento.VENCIDO));
        businessMetrics.registrarCobrancasVencidas(vencidos.size());
        return vencidos.size();
    }

    @Transactional
    public int gerarCobrancasFuturas() {
        List<Plano> planosAtivos = planoRepository.findByAtivoTrue();
        int count = 0;

        int vencimentoDias = appProperties.cobranca().vencimentoDias();
        for (Plano plano : planosAtivos) {
            if (!plano.getPaciente().isAtivo()) continue;

            var ultimoPagamento =
                    pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE);
            LocalDate hoje = LocalDate.now(relogio);

            LocalDate periodoInicio;
            if (ultimoPagamento.isEmpty()) {
                periodoInicio = inicioDaPrimeiraCobranca(plano, hoje);
                // Mesma antecedência da renovação: a cobrança nasce quando faltam 7 dias ou menos para o início.
                if (hoje.isBefore(periodoInicio.minusDays(7))) continue;
            } else {
                var ultimo = ultimoPagamento.get();
                if (hoje.isBefore(ultimo.getPeriodoFim().minusDays(6))) continue;
                periodoInicio = ultimo.getPeriodoFim().plusDays(1);
            }
            if (pagamentoRepository.existsByPlanoAndPeriodoInicioAndTipo(plano, periodoInicio, TipoCobranca.PACOTE)) {
                continue;
            }

            LocalDate periodoFim = AulaService.fimDoPacote(plano, periodoInicio);

            Pagamento novoPagamento = new Pagamento();
            novoPagamento.setPaciente(plano.getPaciente());
            novoPagamento.setPlano(plano);
            novoPagamento.setValor(plano.getValor());
            // A renovação volta ao pacote cheio, mesmo depois de um mês proporcional (#262).
            novoPagamento.setAulasPacote(plano.getTamanhoDoPacote());
            novoPagamento.setDataVencimento(periodoInicio.plusDays(vencimentoDias));
            novoPagamento.setPeriodoInicio(periodoInicio);
            novoPagamento.setPeriodoFim(periodoFim);

            aulaService.gerarAulas(pagamentoRepository.save(novoPagamento));
            count++;
        }

        businessMetrics.registrarCobrancasGeradas(count);
        return count;
    }

    /**
     * Início da primeira cobrança de um plano sem cobranças (#266): o maior entre o início do plano, o dia seguinte ao
     * último período já cobrado do paciente em outro plano (a troca de plano não cobra de novo o mês já cobrado) e hoje
     * (nada retroativo), ajustado para o primeiro dia de aula do plano a partir dele — o {@code periodoInicio} coincide
     * com a primeira aula do pacote. Antes, a primeira cobrança começava sempre hoje.
     */
    private LocalDate inicioDaPrimeiraCobranca(Plano plano, LocalDate hoje) {
        LocalDate inicio = hoje;
        if (plano.getDataInicio() != null && plano.getDataInicio().isAfter(inicio)) {
            inicio = plano.getDataInicio();
        }
        LocalDate fimEmOutroPlano = pagamentoRepository.findFimDoUltimoPeriodoEmOutrosPlanos(
                plano.getPaciente().getId(), plano.getId());
        if (fimEmOutroPlano != null && !fimEmOutroPlano.isBefore(inicio)) {
            inicio = fimEmOutroPlano.plusDays(1);
        }
        return AulaService.datasDoPacote(plano, inicio, 1).get(0);
    }

    /**
     * Converte a aula reservada em aula normal (#263), quando o paciente volta antes, e cria a cobrança complementar da
     * diferença: {@code valorBase × (100 − percentual) ÷ percentual} (R$ 35 a 70% → R$ 15), ou o valor informado. A aula
     * passa a valer a base mais o complemento no repasse, e a cobrança complementar nasce {@code PENDENTE}, com o
     * vencimento das cobranças geradas ({@code app.cobranca.vencimento-dias} a partir de hoje).
     *
     * @throws ResourceNotFoundException ({@code 404}) aula inexistente ou de paciente inativo
     * @throws ConflictException ({@code 409}) se a aula não está reservada ou o horário não tem mais vaga
     */
    @Transactional
    public ConversaoReservaResponseDTO converterReserva(Long aulaId, BigDecimal valorInformado) {
        Aula aula = aulaService.encontrar(aulaId);
        if (!aula.isReservada()) {
            throw new ConflictException("Só aula reservada pode ser convertida em aula normal");
        }
        Pagamento origem = aula.getPagamento();
        BigDecimal percentual = origem.getPercentualReserva() != null
                ? origem.getPercentualReserva()
                : appProperties.cobranca().percentualReserva();
        BigDecimal base =
                aula.getValorBase() != null ? aula.getValorBase() : valorSugerido(origem.getPlano(), 0, 1, percentual);
        BigDecimal complemento = valorInformado != null
                ? valorInformado
                : base.multiply(CEM.subtract(percentual)).divide(percentual, 2, RoundingMode.HALF_UP);

        aulaService.converterReserva(aula, base.add(complemento));

        Pagamento cobranca = new Pagamento();
        cobranca.setTipo(TipoCobranca.COMPLEMENTO);
        cobranca.setPaciente(aula.getPaciente());
        cobranca.setPlano(origem.getPlano());
        cobranca.setValor(complemento);
        cobranca.setAulasPacote(1);
        cobranca.setPercentualReserva(percentual);
        cobranca.setAulaComplemento(aula);
        cobranca.setPeriodoInicio(aula.getData());
        cobranca.setPeriodoFim(aula.getData());
        cobranca.setDataVencimento(
                LocalDate.now(relogio).plusDays(appProperties.cobranca().vencimentoDias()));
        Pagamento salvo = pagamentoRepository.save(cobranca);

        log.info(
                "Aula reservada convertida: aulaId={}, pagamentoOrigemId={}, complementoId={}, valorComplemento={}",
                aula.getId(),
                origem.getId(),
                salvo.getId(),
                complemento);
        return new ConversaoReservaResponseDTO(aulaService.resposta(aula), PagamentoResponseDTO.from(salvo));
    }

    private PagamentoResponseDTO comContadores(Pagamento pagamento) {
        return comContadores(new PageImpl<>(List.of(pagamento))).getContent().get(0);
    }

    /** Preenche os contadores de aulas (#243) da página inteira com uma consulta só, sem N+1. */
    private Page<PagamentoResponseDTO> comContadores(Page<Pagamento> pagina) {
        List<Long> ids = pagina.getContent().stream().map(Pagamento::getId).toList();
        Map<Long, AulaRepository.ContadoresAulasPagamentoProjection> contadores = ids.isEmpty()
                ? Map.of()
                : aulaRepository.contarPorPagamento(ids).stream()
                        .collect(Collectors.toMap(
                                AulaRepository.ContadoresAulasPagamentoProjection::getPagamentoId, c -> c));
        // Pagamentos com correção registrada (#267), também numa consulta só.
        // HashSet, e não Set.copyOf: o pagamento ainda sem id (nulo) não pode lançar NPE no contains.
        Set<Long> corrigidos = ids.isEmpty()
                ? new HashSet<>()
                : new HashSet<>(pagamentoCorrecaoRepository.findPagamentoIdsCorrigidos(ids));
        return pagina.map(p -> {
            var c = contadores.get(p.getId());
            PagamentoResponseDTO dto = c == null
                    ? PagamentoResponseDTO.from(p)
                    : PagamentoResponseDTO.from(p, c.getRealizadas(), c.getSemProfissional());
            return dto.comCorrigido(corrigidos.contains(p.getId()));
        });
    }

    private Specification<Pagamento> filtros(
            List<StatusPagamento> status,
            LocalDate vencimentoDe,
            LocalDate vencimentoAte,
            Long pacienteId,
            FormaPagamento formaPagamento) {
        List<Specification<Pagamento>> filtros = new ArrayList<>();
        if (status != null && !status.isEmpty()) {
            filtros.add((root, query, cb) -> root.get("status").in(status));
        }
        if (vencimentoDe != null) {
            filtros.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("dataVencimento"), vencimentoDe));
        }
        if (vencimentoAte != null) {
            filtros.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("dataVencimento"), vencimentoAte));
        }
        if (pacienteId != null) {
            filtros.add((root, query, cb) -> cb.equal(root.get("paciente").get("id"), pacienteId));
        }
        if (formaPagamento != null) {
            filtros.add((root, query, cb) -> cb.equal(root.get("formaPagamento"), formaPagamento));
        }
        return Specification.allOf(filtros);
    }

    private Pagamento encontrar(Long id) {
        return pagamentoRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + id));
    }
}
