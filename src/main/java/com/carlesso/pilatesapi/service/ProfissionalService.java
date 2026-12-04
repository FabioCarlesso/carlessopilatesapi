package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.PagamentoResumoDTO;
import com.carlesso.pilatesapi.dto.PeriodoDTO;
import com.carlesso.pilatesapi.dto.ProfissionalPagamentoAulaDTO;
import com.carlesso.pilatesapi.dto.ProfissionalPagamentoRelatorioDTO;
import com.carlesso.pilatesapi.dto.ProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.ProfissionalResponseDTO;
import com.carlesso.pilatesapi.dto.ProfissionalResumoDTO;
import com.carlesso.pilatesapi.dto.ProfissionalUpdateDTO;
import com.carlesso.pilatesapi.dto.ResumoFinanceiroDTO;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaRepository.ProfissionalPagamentoAulaProjection;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.util.VersaoGuard;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfissionalService {

    /** {@code detail} do 400/422 sem CREFITO: contrato com o frontend (#250), que o exibe como veio. */
    static final String ERRO_CREFITO_OBRIGATORIO = "Número de registro no CREFITO é obrigatório";

    private static final long LIMITE_DIAS_RELATORIO_PAGAMENTO = 366;
    private static final int LIMITE_AULAS_RELATORIO_PAGAMENTO = 5_000;

    private final ProfissionalRepository repository;
    private final AulaRepository aulaRepository;

    public ProfissionalService(ProfissionalRepository repository, AulaRepository aulaRepository) {
        this.repository = repository;
        this.aulaRepository = aulaRepository;
    }

    @Transactional
    public ProfissionalResponseDTO cadastrar(ProfissionalRequestDTO dto) {
        if (repository.existsByEmail(dto.email())) {
            throw new ConflictException("E-mail já cadastrado: " + dto.email());
        }
        if (repository.existsByCpf(dto.cpf())) {
            throw new ConflictException("CPF já cadastrado: " + dto.cpf());
        }
        Profissional profissional = new Profissional();
        profissional.setNome(dto.nome());
        profissional.setEmail(dto.email());
        profissional.setCpf(dto.cpf());
        profissional.setTelefone(dto.telefone());
        profissional.setTipoContrato(dto.tipoContrato());
        profissional.setPercentualPagamentoAula(dto.percentualPagamentoAula());
        profissional.setDataInicio(dto.dataInicio());
        profissional.setNumeroRegistro(normalizar(dto.numeroRegistro()));
        profissional.setCor(normalizarCor(dto.cor()));
        // Todo cadastro nasce ativo, então o CREFITO é sempre exigido aqui.
        exigirCrefitoSeAtivo(profissional);
        return ProfissionalResponseDTO.from(repository.save(profissional));
    }

    @Transactional(readOnly = true)
    public Page<ProfissionalResponseDTO> listar(
            String nome,
            String email,
            TipoContrato tipoContrato,
            BigDecimal percentualPagamentoAula,
            Boolean ativo,
            Pageable pageable) {
        return repository
                .findAll(filtros(nome, email, tipoContrato, percentualPagamentoAula, ativo), pageable)
                .map(ProfissionalResponseDTO::from);
    }

    @Transactional(readOnly = true)
    public ProfissionalResponseDTO buscarPorId(Long id) {
        return ProfissionalResponseDTO.from(encontrar(id));
    }

    @Transactional
    public ProfissionalResponseDTO atualizar(Long id, ProfissionalUpdateDTO dto) {
        Profissional profissional = encontrar(id);
        VersaoGuard.exigirVersaoAtual(dto.version(), profissional.getVersion(), Profissional.class, id);
        if (dto.nome() != null) profissional.setNome(dto.nome());
        if (dto.email() != null) profissional.setEmail(dto.email());
        if (dto.telefone() != null) profissional.setTelefone(dto.telefone());
        if (dto.tipoContrato() != null) profissional.setTipoContrato(dto.tipoContrato());
        if (dto.percentualPagamentoAula() != null)
            profissional.setPercentualPagamentoAula(dto.percentualPagamentoAula());
        if (dto.dataInicio() != null) profissional.setDataInicio(dto.dataInicio());
        if (dto.numeroRegistro() != null) profissional.setNumeroRegistro(normalizar(dto.numeroRegistro()));
        // Mesma convenção do CREFITO: ausente preserva, vazia apaga (#278).
        if (dto.cor() != null) profissional.setCor(normalizarCor(dto.cor()));
        // O PUT é parcial: confere o estado resultante, não o corpo. Omitir o campo preserva o número atual; enviá-lo
        // em
        // branco, ou omiti-lo quando o cadastro ainda não tem número, deixa o ativo sem CREFITO e é recusado.
        exigirCrefitoSeAtivo(profissional);
        return ProfissionalResponseDTO.from(repository.saveAndFlush(profissional));
    }

    /** Cor em maiúsculas (a V63 só aceita {@code #RRGGBB} assim); vazia vira {@code null}, a paleta automática. */
    private static String normalizarCor(String cor) {
        return cor == null || cor.isBlank() ? null : cor.trim().toUpperCase(Locale.ROOT);
    }

    /** String vazia ou em branco vira {@code null}: "sem registro informado" tem uma representação só. */
    private String normalizar(String numeroRegistro) {
        if (numeroRegistro == null || numeroRegistro.isBlank()) {
            return null;
        }
        return numeroRegistro.trim();
    }

    /**
     * COFFITO 414/2012 (#250): o fisioterapeuta assina cada evolução com nome e número no CREFITO, e a evolução copia o
     * número do cadastro no momento do registro. Profissional ativo sem número geraria evoluções sem a identificação
     * que a fiscalização exige; o inativo não atende mais, por isso pode ficar sem.
     *
     * @throws IllegalArgumentException mapeada para {@code 400}: o dado faltante veio (ou deixou de vir) no corpo
     */
    private void exigirCrefitoSeAtivo(Profissional profissional) {
        if (profissional.isAtivo() && semCrefito(profissional)) {
            throw new IllegalArgumentException(ERRO_CREFITO_OBRIGATORIO);
        }
    }

    /** Em branco conta como ausente: cadastros anteriores à normalização podem ter gravado string vazia. */
    private static boolean semCrefito(Profissional profissional) {
        return profissional.getNumeroRegistro() == null
                || profissional.getNumeroRegistro().isBlank();
    }

    /**
     * Reativar quem não tem CREFITO é 422, e não 400: a requisição em si é válida, o que falta está no cadastro, que
     * precisa ser completado antes (PUT com o número) — pela regra de {@link #exigirCrefitoSeAtivo}.
     */
    @Transactional
    public void ativar(Long id) {
        Profissional profissional = encontrar(id);
        if (semCrefito(profissional)) {
            throw new BusinessException(ERRO_CREFITO_OBRIGATORIO);
        }
        profissional.setAtivo(true);
    }

    @Transactional
    public void inativar(Long id) {
        encontrar(id).setAtivo(false);
    }

    @Transactional(readOnly = true)
    public ProfissionalPagamentoRelatorioDTO gerarRelatorioPagamento(Long id, LocalDate inicio, LocalDate fim) {
        if (inicio == null || fim == null) {
            throw new IllegalArgumentException("Período inicial e final são obrigatórios");
        }
        if (inicio.isAfter(fim)) {
            throw new IllegalArgumentException("Período inicial não pode ser maior que o período final");
        }
        long diasPeriodo = ChronoUnit.DAYS.between(inicio, fim) + 1;
        if (diasPeriodo > LIMITE_DIAS_RELATORIO_PAGAMENTO) {
            throw new IllegalArgumentException(
                    "Relatório de pagamento limitado a " + LIMITE_DIAS_RELATORIO_PAGAMENTO + " dias");
        }

        Profissional profissional = encontrar(id);
        List<ProfissionalPagamentoAulaDTO> aulas =
                aulaRepository.findRelatorioPagamentoByProfissionalIdAndPeriodo(id, inicio, fim).stream()
                        .map(aula -> mapearAulaPagamento(aula, profissional.getPercentualPagamentoAula()))
                        .toList();
        if (aulas.size() > LIMITE_AULAS_RELATORIO_PAGAMENTO) {
            throw new IllegalArgumentException(
                    "Relatório de pagamento limitado a " + LIMITE_AULAS_RELATORIO_PAGAMENTO + " aulas");
        }

        List<PagamentoResumoDTO> pagamentos = agruparPorPagamento(aulas);

        BigDecimal totalProfissional = aulas.stream()
                .map(ProfissionalPagamentoAulaDTO::valorProfissional)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalBruto = pagamentos.stream()
                .map(PagamentoResumoDTO::valorPagamento)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        ResumoFinanceiroDTO resumo =
                new ResumoFinanceiroDTO(aulas.size(), pagamentos.size(), totalBruto, totalProfissional);

        return new ProfissionalPagamentoRelatorioDTO(
                ProfissionalResumoDTO.from(profissional),
                new PeriodoDTO(inicio, fim),
                resumo,
                pagamentos,
                aulas,
                LocalDateTime.now());
    }

    private List<PagamentoResumoDTO> agruparPorPagamento(List<ProfissionalPagamentoAulaDTO> aulas) {
        Map<Long, PagamentoAcumulador> acumulado = new LinkedHashMap<>();
        for (ProfissionalPagamentoAulaDTO aula : aulas) {
            PagamentoAcumulador acumulador = acumulado.computeIfAbsent(
                    aula.pagamentoId(),
                    id -> new PagamentoAcumulador(
                            aula.valorPagamento(), aula.quantidadeAulasPagamento(), aula.valorBaseAula()));
            acumulador.adicionar(aula.valorProfissional());
        }
        return acumulado.entrySet().stream()
                .map(entry -> new PagamentoResumoDTO(
                        entry.getKey(),
                        entry.getValue().valorPagamento,
                        entry.getValue().quantidadeAulasPagamento,
                        entry.getValue().quantidadeNoPeriodo,
                        entry.getValue().valorBaseAula,
                        entry.getValue().totalProfissional.setScale(2, RoundingMode.HALF_UP)))
                .toList();
    }

    private Profissional encontrar(Long id) {
        return repository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado: " + id));
    }

    private ProfissionalPagamentoAulaDTO mapearAulaPagamento(
            ProfissionalPagamentoAulaProjection aula, BigDecimal percentualPagamentoAula) {
        long quantidadeAulasPagamento = aula.getQuantidadeAulasPagamento();
        if (quantidadeAulasPagamento == 0) {
            throw new BusinessException("Pagamento sem aulas geradas: " + aula.getPagamentoId());
        }

        // A aula gerada depois da #263 guarda a parte do pagamento que ela representa (a reservada vale menos que a
        // normal); a anterior divide o valor do pagamento igualmente pelas aulas dele, como sempre.
        BigDecimal valorBaseAula = aula.getValorBase() != null
                ? aula.getValorBase()
                : aula.getValorPagamento()
                        .divide(BigDecimal.valueOf(quantidadeAulasPagamento), 6, RoundingMode.HALF_UP);
        BigDecimal valorProfissional = valorBaseAula
                .multiply(percentualPagamentoAula)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        return new ProfissionalPagamentoAulaDTO(
                aula.getAulaId(),
                aula.getData(),
                aula.getPacienteId(),
                aula.getPacienteNome(),
                aula.getPagamentoId(),
                aula.getValorPagamento(),
                quantidadeAulasPagamento,
                valorBaseAula.setScale(2, RoundingMode.HALF_UP),
                percentualPagamentoAula,
                valorProfissional);
    }

    private Specification<Profissional> filtros(
            String nome, String email, TipoContrato tipoContrato, BigDecimal percentualPagamentoAula, Boolean ativo) {
        Specification<Profissional> spec = porStatus(ativo);
        spec = spec.and(contemIgnorandoCase("nome", nome));
        spec = spec.and(contemIgnorandoCase("email", email));
        spec = spec.and(igual("tipoContrato", tipoContrato));
        spec = spec.and(igual("percentualPagamentoAula", percentualPagamentoAula));
        return spec;
    }

    private Specification<Profissional> porStatus(Boolean ativo) {
        boolean status = ativo == null || ativo;
        return (root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get("ativo"), status);
    }

    private Specification<Profissional> contemIgnorandoCase(String campo, String valor) {
        if (valor == null || valor.isBlank()) {
            return Specification.unrestricted();
        }

        String filtro = "%" + valor.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, criteriaBuilder) -> criteriaBuilder.like(criteriaBuilder.lower(root.get(campo)), filtro);
    }

    private <T> Specification<Profissional> igual(String campo, T valor) {
        if (valor == null) {
            return Specification.unrestricted();
        }

        return (root, query, criteriaBuilder) -> criteriaBuilder.equal(root.get(campo), valor);
    }

    private static final class PagamentoAcumulador {
        private final BigDecimal valorPagamento;
        private final long quantidadeAulasPagamento;
        private final BigDecimal valorBaseAula;
        private long quantidadeNoPeriodo;
        private BigDecimal totalProfissional;

        private PagamentoAcumulador(
                BigDecimal valorPagamento, long quantidadeAulasPagamento, BigDecimal valorBaseAula) {
            this.valorPagamento = valorPagamento;
            this.quantidadeAulasPagamento = quantidadeAulasPagamento;
            this.valorBaseAula = valorBaseAula;
            this.quantidadeNoPeriodo = 0;
            this.totalProfissional = BigDecimal.ZERO;
        }

        private void adicionar(BigDecimal valorProfissional) {
            this.quantidadeNoPeriodo++;
            this.totalProfissional = this.totalProfissional.add(valorProfissional);
        }
    }
}
