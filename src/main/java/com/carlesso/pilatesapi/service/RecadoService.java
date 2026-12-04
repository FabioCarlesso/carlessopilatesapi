package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.RecadoRequestDTO;
import com.carlesso.pilatesapi.dto.RecadoResponseDTO;
import com.carlesso.pilatesapi.dto.SituacaoRecado;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.Recado;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.RecadoRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Recados da equipe (#277). A clínica definiu que todos os papéis da equipe leem, criam, editam e resolvem — a regra de
 * papel fica no {@code SecurityConfig}. Aqui fica só a exclusão, que depende do recado: o autor ou o {@code ADMIN}.
 */
@Service
public class RecadoService {

    private final RecadoRepository repository;
    private final ProfissionalRepository profissionalRepository;
    private final PacienteRepository pacienteRepository;
    private final Clock relogio;

    @Autowired
    public RecadoService(
            RecadoRepository repository,
            ProfissionalRepository profissionalRepository,
            PacienteRepository pacienteRepository,
            @Value("${app.fuso-horario:America/Sao_Paulo}") String fusoHorario) {
        this(repository, profissionalRepository, pacienteRepository, Clock.system(ZoneId.of(fusoHorario)));
    }

    RecadoService(
            RecadoRepository repository,
            ProfissionalRepository profissionalRepository,
            PacienteRepository pacienteRepository,
            Clock relogio) {
        this.repository = repository;
        this.profissionalRepository = profissionalRepository;
        this.pacienteRepository = pacienteRepository;
        this.relogio = relogio;
    }

    /** @param situacao nula vale {@code ABERTO} */
    @Transactional(readOnly = true)
    public List<RecadoResponseDTO> listar(
            SituacaoRecado situacao, Long profissionalId, Long pacienteId, LocalDate data) {
        Boolean resolvido =
                switch (situacao == null ? SituacaoRecado.ABERTO : situacao) {
                    case ABERTO -> false;
                    case RESOLVIDO -> true;
                    case TODOS -> null;
                };
        return repository.buscar(resolvido, profissionalId, pacienteId, data).stream()
                .map(RecadoResponseDTO::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public RecadoResponseDTO buscarPorId(Long id) {
        return RecadoResponseDTO.from(encontrar(id));
    }

    @Transactional
    public RecadoResponseDTO criar(RecadoRequestDTO dto) {
        Recado recado = new Recado();
        aplicar(dto, recado);
        return RecadoResponseDTO.from(repository.saveAndFlush(recado));
    }

    @Transactional
    public RecadoResponseDTO atualizar(Long id, RecadoRequestDTO dto) {
        Recado recado = encontrar(id);
        aplicar(dto, recado);
        return RecadoResponseDTO.from(repository.saveAndFlush(recado));
    }

    /**
     * @param autor e-mail de quem resolveu
     * @throws ConflictException ({@code 409}) recado já resolvido — a primeira resolução não é sobrescrita
     */
    @Transactional
    public RecadoResponseDTO resolver(Long id, String autor) {
        Recado recado = encontrar(id);
        if (recado.isResolvido()) {
            throw new ConflictException("Recado já resolvido por " + recado.getResolvidoPor());
        }
        recado.resolver(autor, LocalDateTime.now(relogio));
        return RecadoResponseDTO.from(repository.saveAndFlush(recado));
    }

    /** @throws ConflictException ({@code 409}) recado já aberto */
    @Transactional
    public RecadoResponseDTO reabrir(Long id) {
        Recado recado = encontrar(id);
        if (!recado.isResolvido()) {
            throw new ConflictException("Recado já está aberto");
        }
        recado.reabrir();
        return RecadoResponseDTO.from(repository.saveAndFlush(recado));
    }

    /** @throws AccessDeniedException ({@code 403}) quem não é o autor nem {@code ADMIN} */
    @Transactional
    public void excluir(Long id, Authentication autenticacao) {
        Recado recado = encontrar(id);
        boolean admin = autenticacao.getAuthorities().stream()
                .anyMatch(a -> ("ROLE_" + Role.ADMIN.name()).equals(a.getAuthority()));
        if (!admin && !autenticacao.getName().equalsIgnoreCase(recado.getCriadoPor())) {
            throw new AccessDeniedException("Só o autor do recado ou o ADMIN pode excluí-lo");
        }
        repository.delete(recado);
    }

    private void aplicar(RecadoRequestDTO dto, Recado recado) {
        recado.atualizar(
                dto.texto().trim(),
                dto.profissionalId() == null ? null : profissional(dto.profissionalId()),
                dto.pacienteId() == null ? null : paciente(dto.pacienteId()),
                dto.dataLembrete());
    }

    private Recado encontrar(Long id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Recado não encontrado: " + id));
    }

    private Profissional profissional(Long id) {
        return profissionalRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado: " + id));
    }

    private Paciente paciente(Long id) {
        return pacienteRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Paciente não encontrado: " + id));
    }
}
