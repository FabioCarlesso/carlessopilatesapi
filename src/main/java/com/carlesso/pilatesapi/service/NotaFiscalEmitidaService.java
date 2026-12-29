package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.NotaFiscalEmitidaRequestDTO;
import com.carlesso.pilatesapi.dto.NotaFiscalEmitidaResponseDTO;
import com.carlesso.pilatesapi.entity.NotaFiscalEmitida;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.NotaFiscalEmitidaRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.util.CompetenciaUtils;
import com.carlesso.pilatesapi.util.PaginacaoGuard;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotaFiscalEmitidaService {

    static final Set<String> CAMPOS_ORDENAVEIS_POR_PACIENTE = Set.of("competencia", "dataEmissao", "valor");

    private static final Logger log = LoggerFactory.getLogger(NotaFiscalEmitidaService.class);

    private final NotaFiscalEmitidaRepository repository;
    private final PacienteRepository pacienteRepository;

    /**
     * Referência ao próprio bean (proxy transacional) para que {@link #upsert}
     * execute em uma nova transação a cada tentativa, permitindo o retry após
     * colisão da constraint única.
     */
    private NotaFiscalEmitidaService self;

    public NotaFiscalEmitidaService(NotaFiscalEmitidaRepository repository, PacienteRepository pacienteRepository) {
        this.repository = repository;
        this.pacienteRepository = pacienteRepository;
    }

    @Autowired
    void setSelf(@Lazy NotaFiscalEmitidaService self) {
        this.self = self;
    }

    /**
     * Registra (cria ou atualiza) a NFSE emitida de forma idempotente por
     * {@code (paciente, competência)}, só entre as notas sem pagamento (#303). Sob concorrência, dois inserts podem
     * colidir na constraint única; nesse caso a operação é repetida uma vez,
     * quando a busca passa a encontrar o registro já gravado e segue pelo
     * caminho de atualização; duas atualizações simultâneas colidem na versão e repetem do mesmo jeito — preservando a semântica idempotente (200).
     */
    public NotaFiscalEmitidaResponseDTO registrar(NotaFiscalEmitidaRequestDTO dto) {
        try {
            return self.upsert(dto);
        } catch (DataIntegrityViolationException | OptimisticLockingFailureException e) {
            log.warn(
                    "Colisão ao registrar NFSE (pacienteId={}, competencia={}); repetindo como atualização",
                    dto.pacienteId(),
                    dto.competencia());
            return self.upsert(dto);
        }
    }

    @Transactional
    public NotaFiscalEmitidaResponseDTO upsert(NotaFiscalEmitidaRequestDTO dto) {
        Paciente paciente = pacienteRepository
                .findById(dto.pacienteId())
                .orElseThrow(() -> new ResourceNotFoundException("Paciente não encontrado: " + dto.pacienteId()));
        // Sem PacienteGuard.exigirAtivo: a NFSE é registro fiscal de um pagamento que já aconteceu, não registro
        // clínico. Quem pagou e foi inativado depois continua devendo a nota da competência e aparece no relatório
        // de NFSE (#229); sem registrar a nota emitida, notaAnteriorEmitida ficaria errado para ele (#239).

        YearMonth periodo = CompetenciaUtils.parse(dto.competencia());
        LocalDate competencia = periodo.atDay(1);
        validar(dto);

        NotaFiscalEmitida nota = repository
                .findByPacienteIdAndCompetenciaAndPagamentoIsNull(paciente.getId(), competencia)
                .orElseGet(() -> {
                    NotaFiscalEmitida nova = new NotaFiscalEmitida();
                    nova.setPaciente(paciente);
                    nova.setCompetencia(competencia);
                    return nova;
                });

        boolean novo = nota.getId() == null;
        nota.setNumeroNota(dto.numeroNota());
        nota.setDataEmissao(dto.dataEmissao());
        nota.setValor(dto.valor());
        nota.setObservacoes(dto.observacoes());
        // O link não vai para o log: pode dar acesso a um documento com CPF.
        nota.setLinkArquivo(normalizarLink(dto.linkArquivo()));

        NotaFiscalEmitida salva = repository.save(nota);
        log.info(
                "NFSE {}: id={}, pacienteId={}, competencia={}, numeroNota={}",
                novo ? "registrada" : "atualizada",
                salva.getId(),
                paciente.getId(),
                dto.competencia(),
                dto.numeroNota());
        return NotaFiscalEmitidaResponseDTO.from(salva);
    }

    @Transactional(readOnly = true)
    public Page<NotaFiscalEmitidaResponseDTO> listarPorPaciente(Long pacienteId, Pageable pageable) {
        if (!pacienteRepository.existsById(pacienteId)) {
            throw new ResourceNotFoundException("Paciente não encontrado: " + pacienteId);
        }
        return repository
                .findByPacienteId(
                        pacienteId,
                        PaginacaoGuard.comNulosNoFimEDesempatePorId(
                                pageable, CAMPOS_ORDENAVEIS_POR_PACIENTE, Sort.Direction.DESC))
                .map(NotaFiscalEmitidaResponseDTO::from);
    }

    static String normalizarLink(String link) {
        return link == null || link.isBlank() ? null : link.strip();
    }

    private void validar(NotaFiscalEmitidaRequestDTO dto) {
        if (dto.valor() != null && dto.valor().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("valor da NFSE deve ser maior que zero quando informado");
        }
        if (dto.dataEmissao() != null && dto.dataEmissao().isAfter(LocalDate.now())) {
            throw new BusinessException("dataEmissao não pode ser futura");
        }
    }
}
