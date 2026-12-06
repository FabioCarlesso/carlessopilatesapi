package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.ContatoCobrancaRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exclusão de cobrança em aberto (#272): duplicada, no plano ou período errado, ou de quem não vai continuar. As aulas
 * dela, que nascem na criação (#284), saem junto, desde que nenhuma tenha acontecido nem sido confirmada.
 */
@Service
public class PagamentoExclusaoService {

    private static final Logger log = LoggerFactory.getLogger(PagamentoExclusaoService.class);

    private final PagamentoRepository pagamentoRepository;
    private final AulaRepository aulaRepository;
    private final ContatoCobrancaRepository contatoCobrancaRepository;

    private final AulaService aulaService;
    private final Clock relogio;

    @Autowired
    public PagamentoExclusaoService(
            PagamentoRepository pagamentoRepository,
            AulaRepository aulaRepository,
            ContatoCobrancaRepository contatoCobrancaRepository,
            AulaService aulaService,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(
                pagamentoRepository,
                aulaRepository,
                contatoCobrancaRepository,
                aulaService,
                Clock.system(ZoneId.of(fusoHorario)));
    }

    PagamentoExclusaoService(
            PagamentoRepository pagamentoRepository,
            AulaRepository aulaRepository,
            ContatoCobrancaRepository contatoCobrancaRepository,
            AulaService aulaService,
            Clock relogio) {
        this.aulaService = aulaService;
        this.relogio = relogio;
        this.pagamentoRepository = pagamentoRepository;
        this.aulaRepository = aulaRepository;
        this.contatoCobrancaRepository = contatoCobrancaRepository;
    }

    /**
     * Apaga um pagamento {@code PENDENTE} ou {@code VENCIDO} e os contatos de cobrança dele, que são sobre uma dívida
     * que deixa de existir. O pagamento é lido com o lock de escrita da confirmação e do ajuste de pacote, para a
     * exclusão não correr junto com um {@code pagar}.
     *
     * @throws ResourceNotFoundException ({@code 404}) pagamento inexistente
     * @throws ConflictException ({@code 409}) pagamento pago (use a correção da #267) ou com aula já realizada, de feriado,
     *     confirmada ou com sessão
     * @throws BusinessException ({@code 422}) cobrança complementar de aula convertida (#263): o valor dela já compõe
     *     o {@code valor_base} da aula, e apagá-la deixaria o repasse inflado
     */
    @Transactional
    public void excluir(Long id, String usuario) {
        Pagamento pagamento = pagamentoRepository
                .findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado: " + id));

        if (pagamento.getStatus() == StatusPagamento.PAGO) {
            throw new ConflictException(
                    "Pagamento já confirmado não pode ser excluído; para mudar valor ou pacote, use a correção");
        }
        if (pagamento.isComplemento()) {
            throw new BusinessException("Cobrança complementar de aula convertida não pode ser excluída: o valor dela"
                    + " já compõe o valor da aula convertida");
        }
        List<Aula> aulas = aulaRepository.findTodasDoPagamento(id);
        aulaService.excluirAulasDaCobranca(aulas, pagamentoRepository.idsConvertidas(aulas), LocalDate.now(relogio));

        int contatos = contatoCobrancaRepository.deleteByPagamentoId(id);
        pagamentoRepository.delete(pagamento);

        log.info(
                "Pagamento excluído: pagamentoId={}, pacienteId={}, planoId={}, valor={}, periodo={}..{}, status={},"
                        + " aulasApagadas={}, contatosApagados={}, usuario={}",
                pagamento.getId(),
                pagamento.getPaciente().getId(),
                pagamento.getPlano().getId(),
                pagamento.getValor(),
                pagamento.getPeriodoInicio(),
                pagamento.getPeriodoFim(),
                pagamento.getStatus(),
                aulas.size(),
                contatos,
                usuario);
    }
}
