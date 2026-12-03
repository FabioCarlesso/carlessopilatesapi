package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.dto.ConfirmacaoAulaRequestDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Confirmação e ausência da aula (#275): o verde e o riscado da planilha da recepção.
 *
 * <p>Quem avisou que não vem tem um de dois desfechos:
 *
 * <ul>
 *   <li>{@code REALIZADA} (sem justificativa): a aula é realizada pela regra do {@code PATCH /realizar} — repasse sobre o
 *       valor base e consumo do pacote;
 *   <li>{@code REPOSICAO} (justificada, sem antecedência mínima): a aula segue não realizada e entra em
 *       {@code GET /aulas/reposicoes-pendentes} até ser remarcada, sem prazo.
 * </ul>
 *
 * <p>Nos dois casos a vaga do horário fica livre para encaixe. Desfazer a ausência (voltar a {@code PENDENTE} ou
 * {@code CONFIRMADA}) desfaz também o realizado, e não confere a vaga, como o {@code realizar}: a recepção pode ter
 * encaixado alguém no lugar.
 */
@Service
public class ConfirmacaoAulaService {

    private final AulaService aulaService;
    private final AulaRepository aulaRepository;
    private final SessaoPilatesRepository sessaoRepository;
    private final Clock relogio;

    @Autowired
    public ConfirmacaoAulaService(
            AulaService aulaService,
            AulaRepository aulaRepository,
            SessaoPilatesRepository sessaoRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(aulaService, aulaRepository, sessaoRepository, Clock.system(ZoneId.of(fusoHorario)));
    }

    ConfirmacaoAulaService(
            AulaService aulaService,
            AulaRepository aulaRepository,
            SessaoPilatesRepository sessaoRepository,
            Clock relogio) {
        this.aulaService = aulaService;
        this.aulaRepository = aulaRepository;
        this.sessaoRepository = sessaoRepository;
        this.relogio = relogio;
    }

    /**
     * @param autor e-mail do usuário que marcou
     * @throws IllegalArgumentException ({@code 400}) {@code NAO_VEM} sem desfecho, ou desfecho em outro status
     * @throws ConflictException ({@code 409}) aula de feriado ou reservada; ausência em aula com atendimento vinculado ou
     *     já realizada por outro motivo
     */
    @Transactional
    public AulaResponseDTO confirmar(Long id, ConfirmacaoAulaRequestDTO dto, String autor) {
        StatusConfirmacao status = dto.status();
        DesfechoAusencia desfecho = dto.desfecho();
        if (status == StatusConfirmacao.NAO_VEM && desfecho == null) {
            throw new IllegalArgumentException(
                    "desfecho é obrigatório quando o paciente não vem: REALIZADA ou REPOSICAO");
        }
        if (status != StatusConfirmacao.NAO_VEM && desfecho != null) {
            throw new IllegalArgumentException("desfecho só se aplica ao status NAO_VEM");
        }

        Aula aula = aulaService.encontrar(id);
        if (aula.isFeriado()) {
            throw new ConflictException("Aula de feriado não tem confirmação: o estúdio está fechado");
        }
        if (aula.isReservada()) {
            throw new ConflictException(
                    "Aula reservada pela ausência do paciente não tem confirmação: converta-a em aula normal antes");
        }
        boolean realizadaPelaAusencia = aula.isAusenciaRealizada();
        if (status == StatusConfirmacao.NAO_VEM) {
            if (sessaoRepository.findByAulaId(id).isPresent()) {
                throw new ConflictException("Aula com atendimento vinculado não pode ser marcada como ausência");
            }
            if (aula.isRealizada() && !realizadaPelaAusencia) {
                throw new ConflictException("Aula já realizada não pode ser marcada como ausência");
            }
        }

        boolean deveFicarRealizada = desfecho == DesfechoAusencia.REALIZADA;
        if (deveFicarRealizada && !aula.isRealizada()) {
            aulaService.marcarRealizada(aula, null);
        } else if (!deveFicarRealizada && realizadaPelaAusencia) {
            aula.setRealizada(false);
        }
        String observacao = dto.observacao() == null || dto.observacao().isBlank()
                ? null
                : dto.observacao().trim();
        aula.registrarConfirmacao(status, desfecho, observacao, autor, LocalDateTime.now(relogio));
        return aulaService.resposta(aulaRepository.saveAndFlush(aula));
    }

    /** Ausências justificadas ainda não remarcadas, da mais antiga para a mais nova; {@code pacienteId} opcional. */
    @Transactional(readOnly = true)
    public List<AulaResponseDTO> reposicoesPendentes(Long pacienteId) {
        return aulaRepository.findReposicoesPendentes(pacienteId);
    }
}
