package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.config.AppProperties;
import com.carlesso.pilatesapi.dto.PagamentoPacoteRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FormaPagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.metrics.BusinessMetrics;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.PlanoRepository;
import com.carlesso.pilatesapi.util.PaginacaoGuard;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    public PagamentoService(
            PagamentoRepository pagamentoRepository,
            PacienteRepository pacienteRepository,
            PlanoRepository planoRepository,
            AulaService aulaService,
            AulaRepository aulaRepository,
            AppProperties appProperties,
            BusinessMetrics businessMetrics) {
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
        BigDecimal valor = valorDaCobranca(dto.valor(), plano, aulasPacote);

        // O período termina na última aula do pacote (#243), e não mais no fim do mês de calendário.
        LocalDate periodoFim = AulaService.fimDoPacote(plano, dto.periodoInicio(), aulasPacote);

        if (pagamentoRepository.existsByPlanoAndPeriodoInicio(plano, dto.periodoInicio())) {
            throw new ConflictException(
                    "Já existe um pagamento para este plano no período iniciado em " + dto.periodoInicio());
        }

        Pagamento pagamento = new Pagamento();
        pagamento.setPaciente(paciente);
        pagamento.setPlano(plano);
        pagamento.setValor(valor);
        pagamento.setAulasPacote(aulasPacote);
        pagamento.setDataVencimento(dto.dataVencimento());
        pagamento.setPeriodoInicio(dto.periodoInicio());
        pagamento.setPeriodoFim(periodoFim);

        Pagamento salvo = pagamentoRepository.save(pagamento);
        log.info(
                "Cobrança criada: pagamentoId={}, pacienteId={}, planoId={}, valor={}, aulasPacote={}, vencimento={}",
                salvo.getId(),
                paciente.getId(),
                plano.getId(),
                salvo.getValor(),
                aulasPacote,
                salvo.getDataVencimento());
        return PagamentoResponseDTO.from(salvo);
    }

    /**
     * Ajusta o pacote de uma cobrança ainda não paga (#262) — tipicamente a renovação que o scheduler já gerou, quando o
     * paciente avisa que vai fazer menos sessões no mês. Recalcula o {@code periodoFim}; o início não muda.
     *
     * <p>Só vale para a cobrança mais recente do plano: mudar o fim de uma cobrança que já tem sucessora abriria buraco
     * ou sobreposição entre os períodos. O lock de escrita impede que a confirmação, gerando as aulas do pacote antigo,
     * corra junto com o ajuste.
     *
     * @throws ConflictException ({@code 409}) se o pagamento já foi confirmado: as aulas já foram geradas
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
            throw new ConflictException("Pagamento já confirmado: as aulas do pacote já foram geradas");
        }

        Plano plano = pagamento.getPlano();
        boolean maisRecente = pagamentoRepository
                .findTopByPlanoOrderByPeriodoFimDesc(plano)
                .map(ultimo -> ultimo.getId().equals(pagamento.getId()))
                .orElse(true);
        if (!maisRecente) {
            throw new BusinessException(
                    "Só a cobrança mais recente do plano pode ter o pacote ajustado: esta já tem uma cobrança seguinte");
        }

        int aulasPacote = aulasPacoteValidas(dto.aulasPacote(), plano);
        BigDecimal valor = valorDaCobranca(dto.valor(), plano, aulasPacote);

        pagamento.setAulasPacote(aulasPacote);
        pagamento.setValor(valor);
        pagamento.setPeriodoFim(AulaService.fimDoPacote(plano, pagamento.getPeriodoInicio(), aulasPacote));
        Pagamento salvo = pagamentoRepository.save(pagamento);

        log.info(
                "Pacote da cobrança ajustado: pagamentoId={}, aulasPacote={}, valor={}, periodoFim={}",
                salvo.getId(),
                aulasPacote,
                valor,
                salvo.getPeriodoFim());
        return PagamentoResponseDTO.from(salvo);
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
     * Valor informado ou, ausente, o proporcional ao pacote (#262). O mínimo igual ao valor do plano só vale para o
     * pacote cheio: no proporcional, o valor é livre para a recepção ajustar.
     */
    private static BigDecimal valorDaCobranca(BigDecimal informado, Plano plano, int aulasPacote) {
        int pacoteDoPlano = plano.getTamanhoDoPacote();
        if (informado == null) {
            return valorProporcional(plano, aulasPacote);
        }
        if (aulasPacote == pacoteDoPlano && informado.compareTo(plano.getValor()) < 0) {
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
        return plano.getValor()
                .multiply(BigDecimal.valueOf(aulasPacote))
                .divide(BigDecimal.valueOf(plano.getTamanhoDoPacote()), 2, RoundingMode.HALF_UP);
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

        aulaService.gerarAulas(pagamento);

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

            var ultimoPagamento = pagamentoRepository.findTopByPlanoOrderByPeriodoFimDesc(plano);

            LocalDate periodoInicio;
            if (ultimoPagamento.isEmpty()) {
                periodoInicio = LocalDate.now();
            } else {
                var ultimo = ultimoPagamento.get();
                if (LocalDate.now().isBefore(ultimo.getPeriodoFim().minusDays(6))) continue;
                periodoInicio = ultimo.getPeriodoFim().plusDays(1);
                if (pagamentoRepository.existsByPlanoAndPeriodoInicio(plano, periodoInicio)) continue;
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

            pagamentoRepository.save(novoPagamento);
            count++;
        }

        businessMetrics.registrarCobrancasGeradas(count);
        return count;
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
        return pagina.map(p -> {
            var c = contadores.get(p.getId());
            return c == null
                    ? PagamentoResponseDTO.from(p)
                    : PagamentoResponseDTO.from(p, c.getRealizadas(), c.getSemProfissional());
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
