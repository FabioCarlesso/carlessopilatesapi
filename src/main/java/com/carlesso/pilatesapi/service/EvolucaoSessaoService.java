package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.EvolucaoSessaoRequestDTO;
import com.carlesso.pilatesapi.dto.EvolucaoSessaoResponseDTO;
import com.carlesso.pilatesapi.dto.EvolucaoSessaoUpdateDTO;
import com.carlesso.pilatesapi.entity.EvolucaoSessao;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.SessaoPilates;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.EvolucaoSessaoRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.util.PacienteGuard;
import com.carlesso.pilatesapi.util.VersaoGuard;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvolucaoSessaoService {

    private final EvolucaoSessaoRepository evolucaoRepository;
    private final SessaoPilatesRepository sessaoRepository;
    private final PacienteRepository pacienteRepository;

    public EvolucaoSessaoService(
            EvolucaoSessaoRepository evolucaoRepository,
            SessaoPilatesRepository sessaoRepository,
            PacienteRepository pacienteRepository) {
        this.evolucaoRepository = evolucaoRepository;
        this.sessaoRepository = sessaoRepository;
        this.pacienteRepository = pacienteRepository;
    }

    @Transactional
    public EvolucaoSessaoResponseDTO criar(EvolucaoSessaoRequestDTO dto) {
        SessaoPilates sessao = sessaoRepository
                .findByIdComPaciente(dto.sessaoId())
                .orElseThrow(() -> new ResourceNotFoundException("Sessão não encontrada: " + dto.sessaoId()));

        PacienteGuard.exigirAtivo(sessao.getPaciente());

        if (evolucaoRepository.existsBySessaoId(dto.sessaoId())) {
            throw new ConflictException("Sessão já possui evolução registrada: " + dto.sessaoId());
        }

        EvolucaoSessao evolucao = new EvolucaoSessao();
        evolucao.setSessao(sessao);
        // Snapshot imutável: `findByIdComPaciente` já traz o profissional via LEFT JOIN FETCH.
        Profissional profissional = sessao.getProfissional();
        if (profissional != null) {
            evolucao.setProfissionalId(profissional.getId());
            evolucao.setProfissionalNome(profissional.getNome());
            evolucao.setProfissionalNumeroRegistro(profissional.getNumeroRegistro());
        }
        evolucao.setDataHoraRegistro(dto.dataHoraRegistro());
        evolucao.setExerciciosRealizados(dto.exerciciosRealizados());
        evolucao.setEquipamentosUtilizados(dto.equipamentosUtilizados());
        evolucao.setCargasMolas(dto.cargasMolas());
        evolucao.setDorAntes(dto.dorAntes());
        evolucao.setDorDepois(dto.dorDepois());
        evolucao.setRelatosQueixasPaciente(dto.relatosQueixasPaciente());
        evolucao.setRespostaPaciente(dto.respostaPaciente());
        evolucao.setIntercorrencias(dto.intercorrencias());
        evolucao.setOrientacoes(dto.orientacoes());
        evolucao.setObservacoesFisioterapeuta(dto.observacoesFisioterapeuta());

        return EvolucaoSessaoResponseDTO.from(evolucaoRepository.save(evolucao));
    }

    @Transactional(readOnly = true)
    public EvolucaoSessaoResponseDTO buscarPorId(Long id) {
        return EvolucaoSessaoResponseDTO.from(encontrar(id));
    }

    @Transactional(readOnly = true)
    public EvolucaoSessaoResponseDTO buscarPorSessao(Long sessaoId) {
        sessaoRepository
                .findByIdComPaciente(sessaoId)
                .orElseThrow(() -> new ResourceNotFoundException("Sessão não encontrada: " + sessaoId));
        return evolucaoRepository
                .findBySessaoId(sessaoId)
                .map(EvolucaoSessaoResponseDTO::from)
                .orElseThrow(() -> new ResourceNotFoundException("Evolução não encontrada para a sessão: " + sessaoId));
    }

    @Transactional(readOnly = true)
    public List<EvolucaoSessaoResponseDTO> listarPorPaciente(Long pacienteId) {
        if (!pacienteRepository.existsById(pacienteId)) {
            throw new ResourceNotFoundException("Paciente não encontrado: " + pacienteId);
        }
        return evolucaoRepository.findByPacienteOrdenadas(pacienteId).stream()
                .map(EvolucaoSessaoResponseDTO::from)
                .toList();
    }

    @Transactional
    public EvolucaoSessaoResponseDTO atualizar(Long id, EvolucaoSessaoUpdateDTO dto) {
        EvolucaoSessao evolucao = encontrar(id);
        VersaoGuard.exigirVersaoAtual(dto.getVersion(), evolucao.getVersion(), EvolucaoSessao.class, id);

        dto.aplicarEm(evolucao);

        return EvolucaoSessaoResponseDTO.from(evolucaoRepository.saveAndFlush(evolucao));
    }

    private EvolucaoSessao encontrar(Long id) {
        return evolucaoRepository
                .findByIdComSessao(id)
                .orElseThrow(() -> new ResourceNotFoundException("Evolução não encontrada: " + id));
    }
}
