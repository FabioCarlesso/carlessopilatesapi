package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.BloqueioAgendaOcorrenciaDTO;
import com.carlesso.pilatesapi.dto.BloqueioAgendaRequestDTO;
import com.carlesso.pilatesapi.dto.BloqueioAgendaResponseDTO;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.User;
import com.carlesso.pilatesapi.entity.enums.Role;
import com.carlesso.pilatesapi.entity.enums.TipoBloqueio;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.UserRepository;
import com.carlesso.pilatesapi.util.PeriodoGuard;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bloqueios de agenda do estúdio e da agenda de cada profissional.
 *
 * <p>Quem altera o quê (#274) — a leitura é aberta à equipe:
 *
 * <ul>
 *   <li>{@code ADMIN}: qualquer bloqueio;
 *   <li>{@code RECEPCAO}: bloqueios de qualquer profissional, nunca o do estúdio;
 *   <li>{@code PROFISSIONAL}: só os da própria agenda (o profissional vinculado ao usuário, #255).
 * </ul>
 *
 * <p>A regra de papel por URL ({@code SecurityConfig}) só deixa os papéis da agenda escreverem; a checagem de dono fica
 * aqui porque depende do bloqueio — inclusive do estado anterior dele, no {@code PUT}: mover um bloqueio do estúdio para
 * um profissional também é alterar o bloqueio do estúdio.
 */
@Service
public class BloqueioAgendaService {

    private static final Comparator<BloqueioAgendaOcorrenciaDTO> ORDEM_OCORRENCIAS = Comparator.comparing(
                    BloqueioAgendaOcorrenciaDTO::data)
            .thenComparing(BloqueioAgendaOcorrenciaDTO::horaInicio, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(BloqueioAgendaOcorrenciaDTO::bloqueioId);

    private final BloqueioAgendaRepository repository;
    private final AulaService aulaService;
    private final ProfissionalRepository profissionalRepository;
    private final UserRepository userRepository;

    public BloqueioAgendaService(
            BloqueioAgendaRepository repository,
            AulaService aulaService,
            ProfissionalRepository profissionalRepository,
            UserRepository userRepository) {
        this.repository = repository;
        this.aulaService = aulaService;
        this.profissionalRepository = profissionalRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public BloqueioAgendaResponseDTO criar(BloqueioAgendaRequestDTO dto, Authentication autenticacao) {
        validar(dto);
        autorizar(autenticacao, dto.profissionalId());
        BloqueioAgenda bloqueio = new BloqueioAgenda();
        aplicar(dto, bloqueio);
        BloqueioAgenda salvo = repository.save(bloqueio);
        aulaService.sincronizarFeriado(null, salvo);
        return BloqueioAgendaResponseDTO.from(salvo);
    }

    /**
     * Bloqueios que intersectam o período.
     *
     * <p>Reusa o {@link PeriodoGuard} das listagens de agenda — mesmas regras de período obrigatório e fechado, mesmas
     * mensagens de erro —, mas com o teto de {@link PeriodoGuard#LIMITE_DIAS_BLOQUEIOS} dias em vez do trimestre da
     * agenda: feriados são conferidos para o ano inteiro de uma vez, e o volume que justifica o teto curto de
     * {@code GET /aulas} não existe aqui.
     *
     * @param profissionalId opcional: só os bloqueios da agenda desse profissional
     */
    @Transactional(readOnly = true)
    public List<BloqueioAgendaResponseDTO> listarPorPeriodo(LocalDate inicio, LocalDate fim, Long profissionalId) {
        PeriodoGuard.exigirPeriodoValido(inicio, fim, PeriodoGuard.LIMITE_DIAS_BLOQUEIOS);
        return repository.findQueIntersectamPeriodo(inicio, fim, profissionalId).stream()
                .map(BloqueioAgendaResponseDTO::from)
                .toList();
    }

    /**
     * Um item por dia efetivamente bloqueado no período (#274): o avulso de vários dias vira um item por dia, e o
     * recorrente, um item por dia da semana listado. Com {@code profissionalId}, vêm os bloqueios do estúdio e os desse
     * profissional — tudo o que tira um horário da agenda dele.
     */
    @Transactional(readOnly = true)
    public List<BloqueioAgendaOcorrenciaDTO> listarOcorrencias(LocalDate inicio, LocalDate fim, Long profissionalId) {
        PeriodoGuard.exigirPeriodoValido(inicio, fim, PeriodoGuard.LIMITE_DIAS_BLOQUEIOS);
        List<BloqueioAgendaOcorrenciaDTO> ocorrencias = new ArrayList<>();
        for (BloqueioAgenda bloqueio : repository.findQueAfetamAgenda(inicio, fim, profissionalId)) {
            LocalDate de = bloqueio.getDataInicio().isAfter(inicio) ? bloqueio.getDataInicio() : inicio;
            LocalDate ate =
                    bloqueio.getDataFim() == null || bloqueio.getDataFim().isAfter(fim) ? fim : bloqueio.getDataFim();
            for (LocalDate data = de; !data.isAfter(ate); data = data.plusDays(1)) {
                if (bloqueio.ocorreEm(data)) {
                    ocorrencias.add(BloqueioAgendaOcorrenciaDTO.de(bloqueio, data));
                }
            }
        }
        ocorrencias.sort(ORDEM_OCORRENCIAS);
        return ocorrencias;
    }

    @Transactional(readOnly = true)
    public BloqueioAgendaResponseDTO buscarPorId(Long id) {
        return BloqueioAgendaResponseDTO.from(encontrar(id));
    }

    /**
     * Substituição completa: o {@code PUT} redefine inclusive a faixa de horário, que some se vier ausente. Encerrar um
     * bloqueio recorrente é preencher a {@code dataFim}: as semanas anteriores continuam no histórico.
     */
    @Transactional
    public BloqueioAgendaResponseDTO atualizar(Long id, BloqueioAgendaRequestDTO dto, Authentication autenticacao) {
        validar(dto);
        BloqueioAgenda bloqueio = encontrar(id);
        autorizar(autenticacao, idDoProfissional(bloqueio));
        autorizar(autenticacao, dto.profissionalId());
        aplicar(dto, bloqueio);
        // Desfaz o que o bloqueio marcou com o período e o tipo antigos e remarca com os novos (#244).
        aulaService.sincronizarFeriado(bloqueio.getId(), bloqueio);
        return BloqueioAgendaResponseDTO.from(bloqueio);
    }

    /**
     * Exclusão física: um feriado cadastrado por engano não precisa sobreviver como histórico. As aulas que o feriado
     * marcou voltam a não realizadas antes (#244), e as realizadas de verdade não são tocadas.
     */
    @Transactional
    public void excluir(Long id, Authentication autenticacao) {
        BloqueioAgenda bloqueio = encontrar(id);
        autorizar(autenticacao, idDoProfissional(bloqueio));
        aulaService.sincronizarFeriado(id, null);
        repository.delete(bloqueio);
    }

    private void aplicar(BloqueioAgendaRequestDTO dto, BloqueioAgenda bloqueio) {
        bloqueio.setDataInicio(dto.dataInicio());
        bloqueio.setDataFim(dto.dataFim());
        bloqueio.setHoraInicio(dto.horaInicio());
        bloqueio.setHoraFim(dto.horaFim());
        bloqueio.setMotivo(
                dto.motivo() == null || dto.motivo().isBlank()
                        ? null
                        : dto.motivo().trim());
        bloqueio.setTipo(dto.tipo() != null ? dto.tipo() : TipoBloqueio.OUTRO);
        bloqueio.setProfissional(dto.profissionalId() == null ? null : profissional(dto.profissionalId()));
        bloqueio.setDiasSemana(dto.diasSemana());
    }

    /**
     * Regras que a Bean Validation do DTO não alcança por envolverem mais de um campo.
     *
     * @throws IllegalArgumentException mapeada para {@code 400} pelo GlobalExceptionHandler
     */
    private void validar(BloqueioAgendaRequestDTO dto) {
        boolean recorrente = dto.diasSemana() != null && !dto.diasSemana().isEmpty();
        boolean doEstudio = dto.profissionalId() == null;
        if (dto.dataFim() == null && !recorrente) {
            throw new IllegalArgumentException(
                    "dataFim é obrigatória; só o bloqueio que se repete toda semana pode ficar sem fim");
        }
        if (dto.dataFim() != null && dto.dataFim().isBefore(dto.dataInicio())) {
            throw new IllegalArgumentException("dataFim não pode ser anterior a dataInicio");
        }
        if ((dto.horaInicio() == null) != (dto.horaFim() == null)) {
            throw new IllegalArgumentException(
                    "horaInicio e horaFim devem ser informadas juntas; omita as duas para bloquear o dia inteiro");
        }
        if (dto.horaInicio() != null && !dto.horaFim().isAfter(dto.horaInicio())) {
            throw new IllegalArgumentException("horaFim deve ser posterior a horaInicio");
        }
        if (doEstudio && (dto.motivo() == null || dto.motivo().isBlank())) {
            throw new IllegalArgumentException("motivo é obrigatório no bloqueio do estúdio");
        }
        if (dto.tipo() == TipoBloqueio.FERIADO && (!doEstudio || recorrente)) {
            throw new IllegalArgumentException("FERIADO é sempre do estúdio inteiro e não se repete por semana");
        }
    }

    /**
     * @param profissionalId profissional do bloqueio; {@code null} = estúdio
     * @throws AccessDeniedException mapeada para {@code 403}
     */
    private void autorizar(Authentication autenticacao, Long profissionalId) {
        if (tem(autenticacao, Role.ADMIN)) {
            return;
        }
        if (profissionalId == null) {
            throw new AccessDeniedException("Só o ADMIN altera bloqueios do estúdio");
        }
        if (tem(autenticacao, Role.RECEPCAO)) {
            return;
        }
        if (tem(autenticacao, Role.PROFISSIONAL)
                && Objects.equals(profissionalDoUsuario(autenticacao), profissionalId)) {
            return;
        }
        throw new AccessDeniedException("O profissional só altera bloqueios da própria agenda");
    }

    private static boolean tem(Authentication autenticacao, Role papel) {
        String esperado = "ROLE_" + papel.name();
        return autenticacao != null
                && autenticacao.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .anyMatch(esperado::equals);
    }

    private Long profissionalDoUsuario(Authentication autenticacao) {
        return userRepository
                .findByEmail(autenticacao.getName())
                .map(User::getProfissional)
                .map(Profissional::getId)
                .orElse(null);
    }

    private static Long idDoProfissional(BloqueioAgenda bloqueio) {
        return bloqueio.getProfissional() == null
                ? null
                : bloqueio.getProfissional().getId();
    }

    private Profissional profissional(Long id) {
        return profissionalRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado: " + id));
    }

    private BloqueioAgenda encontrar(Long id) {
        return repository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Bloqueio de agenda não encontrado: " + id));
    }
}
