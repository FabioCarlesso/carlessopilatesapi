package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.PagamentoCorrecaoRequestDTO;
import com.carlesso.pilatesapi.dto.PagamentoCorrecaoResponseDTO;
import com.carlesso.pilatesapi.dto.PagamentoResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.PagamentoCorrecao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PagamentoCorrecaoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Correção de pagamento já pago (#267), só do {@code ADMIN}: valor e, opcionalmente, redução do pacote. Até aqui um
 * pagamento {@code PAGO} não tinha edição, e erro de lançamento só se corrigia por SQL.
 */
@Service
public class PagamentoCorrecaoService {

    private static final Logger log = LoggerFactory.getLogger(PagamentoCorrecaoService.class);

    private final PagamentoRepository pagamentoRepository;
    private final PagamentoCorrecaoRepository correcaoRepository;
    private final AulaRepository aulaRepository;
    private final SessaoPilatesRepository sessaoRepository;
    private final Clock relogio;

    @Autowired
    public PagamentoCorrecaoService(
            PagamentoRepository pagamentoRepository,
            PagamentoCorrecaoRepository correcaoRepository,
            AulaRepository aulaRepository,
            SessaoPilatesRepository sessaoRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(
                pagamentoRepository,
                correcaoRepository,
                aulaRepository,
                sessaoRepository,
                Clock.system(ZoneId.of(fusoHorario)));
    }

    PagamentoCorrecaoService(
            PagamentoRepository pagamentoRepository,
            PagamentoCorrecaoRepository correcaoRepository,
            AulaRepository aulaRepository,
            SessaoPilatesRepository sessaoRepository,
            Clock relogio) {
        this.pagamentoRepository = pagamentoRepository;
        this.correcaoRepository = correcaoRepository;
        this.aulaRepository = aulaRepository;
        this.sessaoRepository = sessaoRepository;
        this.relogio = relogio;
    }

    /**
     * Corrige o valor e, se informado, reduz o pacote de um pagamento pago, registrando o antes e o depois com motivo e
     * autor.
     *
     * <ul>
     *   <li>Só pagamento {@code PAGO}: os em aberto são ajustados por {@code PATCH /pagamentos/{id}/pacote} (#262).
     *   <li>Complemento de aula convertida (#263) não é corrigido aqui: o valor dele compõe o {@code valor_base} da aula
     *       convertida, que pertence a outro pagamento.
     *   <li>Redução: ficam as primeiras {@code aulasPacote} aulas do pagamento (por data); as demais são removidas.
     *       Aula realizada, de feriado, com sessão ou convertida com complemento não é removida ({@code 409}); a
     *       reservada só sai se a data ainda não passou. O {@code periodoFim} passa a ser a última aula do novo pacote,
     *       e por isso só a cobrança mais recente do plano aceita redução ({@code 422}), como no ajuste da #262.
     *   <li>O valor é repartido de novo entre as aulas que ficam ({@code valor_base}, base do repasse), com o mesmo
     *       rateio da geração: a aula reservada ou convertida pesa o percentual da reserva, e a convertida soma o valor
     *       do complemento.
     * </ul>
     *
     * O pagamento é lido com lock de escrita, como na confirmação e no ajuste de pacote.
     */
    @Transactional
    public PagamentoResponseDTO corrigir(Long pagamentoId, PagamentoCorrecaoRequestDTO dto, String usuario) {
        Pagamento pagamento = pagamentoRepository
                .findByIdForUpdate(pagamentoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + pagamentoId));

        if (pagamento.getStatus() != StatusPagamento.PAGO) {
            throw new BusinessException(
                    "Só pagamento já pago é corrigido aqui; a cobrança em aberto é ajustada por PATCH"
                            + " /pagamentos/{id}/pacote");
        }
        if (pagamento.isComplemento()) {
            throw new BusinessException("Cobrança complementar de aula convertida não é corrigida aqui: o valor dela"
                    + " compõe o valor da aula convertida, que pertence a outro pagamento");
        }

        int aulasAnterior = pagamento.getAulasPacote();
        int aulasNovo = dto.aulasPacote() == null ? aulasAnterior : dto.aulasPacote();
        if (aulasNovo < 1 || aulasNovo > aulasAnterior) {
            throw new IllegalArgumentException(
                    "aulasPacote (%d) só reduz o pacote: deve estar entre 1 e o pacote atual (%d)"
                            .formatted(aulasNovo, aulasAnterior));
        }

        // Sem aulasPacote, a correção é só do valor: nenhuma aula sai e o período fica como está. Informado, o pacote
        // passa a ter exatamente essas aulas — o que também acerta o pagamento com mais aulas que o pacote (o caso da
        // paciente 41: 5 aulas num pacote de 4, gerado antes da regra do pacote fixo).
        boolean reduz = dto.aulasPacote() != null;
        List<Aula> aulas = aulaRepository.findTodasDoPagamento(pagamento.getId());
        List<Aula> excedentes =
                reduz && aulas.size() > aulasNovo ? List.copyOf(aulas.subList(aulasNovo, aulas.size())) : List.of();
        List<Aula> restantes = reduz && aulas.size() > aulasNovo ? List.copyOf(aulas.subList(0, aulasNovo)) : aulas;
        Map<Long, BigDecimal> complementos = complementosPorAula(aulas);

        LocalDate periodoFimAnterior = pagamento.getPeriodoFim();
        LocalDate periodoFimNovo = reduz
                ? AulaService.fimDoPacote(pagamento.getPlano(), pagamento.getPeriodoInicio(), aulasNovo)
                : periodoFimAnterior;
        boolean mudaPacote =
                aulasNovo != aulasAnterior || !excedentes.isEmpty() || !periodoFimNovo.equals(periodoFimAnterior);
        if (mudaPacote) {
            exigirCobrancaMaisRecente(pagamento);
            exigirRemoviveis(excedentes, complementos.keySet());
        }

        BigDecimal valorAnterior = pagamento.getValor();
        aulaRepository.deleteAll(excedentes);
        pagamento.setValor(dto.valor());
        pagamento.setAulasPacote(aulasNovo);
        pagamento.setPeriodoFim(periodoFimNovo);
        ratearDeNovo(pagamento, restantes, complementos);
        Pagamento salvo = pagamentoRepository.save(pagamento);

        PagamentoCorrecao correcao = new PagamentoCorrecao();
        correcao.setPagamento(salvo);
        correcao.setValorAnterior(valorAnterior);
        correcao.setValorNovo(dto.valor());
        correcao.setAulasAnterior(aulasAnterior);
        correcao.setAulasNovo(aulasNovo);
        correcao.setPeriodoFimAnterior(periodoFimAnterior);
        correcao.setPeriodoFimNovo(periodoFimNovo);
        correcao.setAulasRemovidas(excedentes.size());
        correcao.setMotivo(dto.motivo().trim());
        correcao.setRegistradoPor(usuario);
        correcao.setRegistradoEm(LocalDateTime.now(relogio));
        correcaoRepository.save(correcao);

        // O autor fica no histórico; o log não repete o e-mail, como nos demais logs de cobrança.
        log.info(
                "Pagamento corrigido: pagamentoId={}, valor {} -> {}, aulasPacote {} -> {}, aulasRemovidas={}",
                salvo.getId(),
                valorAnterior,
                dto.valor(),
                aulasAnterior,
                aulasNovo,
                excedentes.size());
        return comContadores(salvo);
    }

    /** Resposta com os contadores do pacote: o pagamento é pago e já tem aulas, realizadas ou não. */
    private PagamentoResponseDTO comContadores(Pagamento pagamento) {
        aulaRepository.flush();
        return aulaRepository.contarPorPagamento(List.of(pagamento.getId())).stream()
                .findFirst()
                .map(c -> PagamentoResponseDTO.from(pagamento, c.getRealizadas(), c.getSemProfissional()))
                .orElseGet(() -> PagamentoResponseDTO.from(pagamento))
                .comCorrigido(true);
    }

    @Transactional(readOnly = true)
    public List<PagamentoCorrecaoResponseDTO> listar(Long pagamentoId) {
        if (!pagamentoRepository.existsById(pagamentoId)) {
            throw new ResourceNotFoundException("Pagamento não encontrado: " + pagamentoId);
        }
        return correcaoRepository.findByPagamentoIdOrderByRegistradoEmDescIdDesc(pagamentoId).stream()
                .map(PagamentoCorrecaoResponseDTO::from)
                .toList();
    }

    /** Valor do complemento de cada aula do pagamento já convertida (#263), por id da aula. */
    private Map<Long, BigDecimal> complementosPorAula(List<Aula> aulas) {
        if (aulas.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = aulas.stream().map(Aula::getId).toList();
        return pagamentoRepository.findByAulaComplementoIdIn(ids).stream()
                .collect(Collectors.toMap(c -> c.getAulaComplemento().getId(), Pagamento::getValor, BigDecimal::add));
    }

    private void exigirCobrancaMaisRecente(Pagamento pagamento) {
        boolean maisRecente = pagamentoRepository
                .findTopByPlanoAndTipoOrderByPeriodoFimDesc(pagamento.getPlano(), TipoCobranca.PACOTE)
                .map(ultimo -> ultimo.getId().equals(pagamento.getId()))
                .orElse(true);
        if (!maisRecente) {
            throw new BusinessException("Só a cobrança mais recente do plano pode ter o pacote reduzido: mudar o fim do"
                    + " período desta abriria buraco ou sobreposição com a seguinte");
        }
    }

    /**
     * Só sai aula que não aconteceu e não tem efeito em outro registro. A reservada não teve atendimento, mas gera
     * repasse depois da data: sai só enquanto a data não passou.
     */
    private void exigirRemoviveis(List<Aula> excedentes, Set<Long> convertidas) {
        LocalDate hoje = LocalDate.now(relogio);
        for (Aula aula : excedentes) {
            String motivo = null;
            if (aula.isFeriado()) {
                motivo = "é de feriado";
            } else if (aula.isReservada() && aula.getData().isBefore(hoje)) {
                motivo = "é reservada e a data já passou";
            } else if (aula.isRealizada() && !aula.isReservada()) {
                motivo = "já foi realizada";
            } else if (convertidas.contains(aula.getId())) {
                motivo = "foi convertida de reservada e tem cobrança complementar";
            } else if (sessaoRepository.findByAulaId(aula.getId()).isPresent()) {
                motivo = "tem sessão vinculada";
            }
            if (motivo != null) {
                throw new ConflictException(
                        "A aula de %s não pode ser removida do pacote: %s".formatted(aula.getData(), motivo));
            }
        }
    }

    private static void ratearDeNovo(Pagamento pagamento, List<Aula> restantes, Map<Long, BigDecimal> complementos) {
        AulaService.ratearValorBase(
                pagamento, restantes, aula -> aula.isReservada() || complementos.containsKey(aula.getId()));
        restantes.stream()
                .filter(aula -> complementos.containsKey(aula.getId()))
                .forEach(aula -> aula.setValorBase(aula.getValorBase().add(complementos.get(aula.getId()))));
    }
}
