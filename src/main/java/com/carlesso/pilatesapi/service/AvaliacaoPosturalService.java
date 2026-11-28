package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.AvaliacaoPosturalFotoResponseDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalRequestDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalResponseDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalUpdateDTO;
import com.carlesso.pilatesapi.dto.AvaliacaoPosturalVinculoDTO;
import com.carlesso.pilatesapi.dto.LandmarkDTO;
import com.carlesso.pilatesapi.dto.MetricasPosturaisDTO;
import com.carlesso.pilatesapi.entity.AvaliacaoFisioterapeutica;
import com.carlesso.pilatesapi.entity.AvaliacaoPostural;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Reavaliacao;
import com.carlesso.pilatesapi.entity.enums.AchadoPosturalVista;
import com.carlesso.pilatesapi.entity.enums.CodigoLandmark;
import com.carlesso.pilatesapi.entity.enums.StatusAvaliacaoPostural;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AvaliacaoFisioterapeuticaRepository;
import com.carlesso.pilatesapi.repository.AvaliacaoPosturalRepository;
import com.carlesso.pilatesapi.repository.PacienteRepository;
import com.carlesso.pilatesapi.repository.ReavaliacaoRepository;
import com.carlesso.pilatesapi.storage.FotoArmazenada;
import com.carlesso.pilatesapi.storage.FotoStorage;
import com.carlesso.pilatesapi.util.MetricasPosturaisCalculator;
import com.carlesso.pilatesapi.util.PacienteGuard;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Regras do simetrógrafo virtual: a análise pertence sempre a um paciente e pode
 * estar solta ou vinculada a uma avaliação fisioterapêutica ou a uma reavaliação
 * dele (#247); cada avaliação e cada reavaliação admite no máximo uma análise
 * ativa por vista, e as métricas são sempre derivadas dos landmarks — nunca
 * informadas pelo cliente.
 */
@Service
public class AvaliacaoPosturalService {

    private static final Logger log = LoggerFactory.getLogger(AvaliacaoPosturalService.class);

    /** Limite do MVP: o frontend comprime a foto (~1080px no maior lado) antes de enviar. */
    static final long TAMANHO_MAXIMO_FOTO_BYTES = 2L * 1024 * 1024;

    /**
     * Teto defensivo contra decompression bomb: um PNG de 2 MB pode declarar
     * dimensões que expandiriam para gigabytes se decodificado. As dimensões são
     * lidas apenas do header, e acima deste teto o arquivo é rejeitado.
     */
    static final int DIMENSAO_MAXIMA_PX = 10_000;

    private static final byte[] MAGIC_JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] MAGIC_PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};

    private final AvaliacaoPosturalRepository avaliacaoPosturalRepository;
    private final AvaliacaoFisioterapeuticaRepository avaliacaoFisioterapeuticaRepository;
    private final ReavaliacaoRepository reavaliacaoRepository;
    private final PacienteRepository pacienteRepository;
    private final ObjectMapper objectMapper;
    private final FotoStorage fotoStorage;

    /**
     * Referência ao próprio bean (proxy transacional) para que {@link #substituirFoto}
     * execute em uma nova transação a cada tentativa, permitindo o retry após
     * colisão da constraint única de uploads concorrentes.
     */
    private AvaliacaoPosturalService self;

    public AvaliacaoPosturalService(
            AvaliacaoPosturalRepository avaliacaoPosturalRepository,
            AvaliacaoFisioterapeuticaRepository avaliacaoFisioterapeuticaRepository,
            ReavaliacaoRepository reavaliacaoRepository,
            PacienteRepository pacienteRepository,
            ObjectMapper objectMapper,
            FotoStorage fotoStorage) {
        this.avaliacaoPosturalRepository = avaliacaoPosturalRepository;
        this.avaliacaoFisioterapeuticaRepository = avaliacaoFisioterapeuticaRepository;
        this.reavaliacaoRepository = reavaliacaoRepository;
        this.pacienteRepository = pacienteRepository;
        this.objectMapper = objectMapper;
        this.fotoStorage = fotoStorage;
    }

    @Autowired
    void setSelf(@Lazy AvaliacaoPosturalService self) {
        this.self = self;
    }

    @Transactional
    public AvaliacaoPosturalResponseDTO criar(AvaliacaoPosturalRequestDTO dto) {
        exigirVinculoUnico(dto.avaliacaoFisioterapeuticaId(), dto.reavaliacaoId());

        Long pacienteId = pacienteDoPedido(dto);
        Paciente paciente = pacienteRepository
                .findById(pacienteId)
                .orElseThrow(() -> new ResourceNotFoundException("Paciente não encontrado: " + pacienteId));
        PacienteGuard.exigirAtivo(paciente);

        AvaliacaoPostural analise = new AvaliacaoPostural();
        analise.setPaciente(paciente);
        analise.setVista(dto.vista());
        aplicarVinculo(analise, dto.avaliacaoFisioterapeuticaId(), dto.reavaliacaoId());
        aplicarAchados(analise, dto.achados());
        analise.setStatus(StatusAvaliacaoPostural.RASCUNHO);
        // dataCriacao/criadoPor preenchidos pelo Spring Data Auditing (EntidadeAuditavel)

        return montarResposta(avaliacaoPosturalRepository.save(analise));
    }

    @Transactional(readOnly = true)
    public AvaliacaoPosturalResponseDTO buscarPorId(Long id) {
        return montarResposta(encontrar(id));
    }

    @Transactional(readOnly = true)
    public List<AvaliacaoPosturalResponseDTO> listarPorAvaliacaoFisioterapeutica(Long avaliacaoFisioterapeuticaId) {
        encontrarAvaliacao(avaliacaoFisioterapeuticaId);
        return avaliacaoPosturalRepository.findAtivasByAvaliacaoFisioterapeutica(avaliacaoFisioterapeuticaId).stream()
                .map(this::montarResposta)
                .toList();
    }

    /** Soltas, de avaliações e de reavaliações, da mais recente à mais antiga; não filtra por paciente ativo. */
    @Transactional(readOnly = true)
    public List<AvaliacaoPosturalResponseDTO> listarPorPaciente(Long pacienteId) {
        if (!pacienteRepository.existsById(pacienteId)) {
            throw new ResourceNotFoundException("Paciente não encontrado: " + pacienteId);
        }
        return avaliacaoPosturalRepository.findAtivasByPaciente(pacienteId).stream()
                .map(this::montarResposta)
                .toList();
    }

    /**
     * Vincula, troca ou remove o vínculo da análise. Vale também para a análise concluída: a foto, os pontos e as
     * métricas não mudam, só o registro clínico a que ela pertence — e a análise solta feita numa checagem rápida
     * costuma ser anexada à avaliação depois. Paciente inativo também pode: não é registro novo.
     */
    @Transactional
    public AvaliacaoPosturalResponseDTO alterarVinculo(Long id, AvaliacaoPosturalVinculoDTO dto) {
        exigirVinculoUnico(dto.avaliacaoFisioterapeuticaId(), dto.reavaliacaoId());
        AvaliacaoPostural analise = encontrar(id);

        aplicarVinculo(analise, dto.avaliacaoFisioterapeuticaId(), dto.reavaliacaoId());

        return montarResposta(avaliacaoPosturalRepository.saveAndFlush(analise));
    }

    @Transactional
    public AvaliacaoPosturalResponseDTO atualizar(Long id, AvaliacaoPosturalUpdateDTO dto) {
        AvaliacaoPostural analise = encontrar(id);
        garantirRascunho(analise, "alterada");

        if (dto.landmarks() != null) {
            validarLandmarks(analise, dto.landmarks());
            analise.setLandmarks(serializar(dto.landmarks()));
        }
        if (dto.linhaPrumoX() != null) analise.setLinhaPrumoX(dto.linhaPrumoX());
        if (dto.calibracaoCmPorUnidade() != null) analise.setCalibracaoCmPorUnidade(dto.calibracaoCmPorUnidade());
        if (dto.proporcaoImagem() != null) analise.setProporcaoImagem(dto.proporcaoImagem());
        if (dto.observacoes() != null) analise.setObservacoes(dto.observacoes());
        aplicarAchados(analise, dto.achados());

        return montarResposta(avaliacaoPosturalRepository.saveAndFlush(analise));
    }

    @Transactional
    public AvaliacaoPosturalResponseDTO concluir(Long id) {
        AvaliacaoPostural analise = encontrar(id);
        garantirRascunho(analise, "concluída novamente");

        Set<CodigoLandmark> obrigatorios = CodigoLandmark.daVista(analise.getVista());
        Set<CodigoLandmark> marcados = EnumSet.noneOf(CodigoLandmark.class);
        desserializar(analise.getLandmarks()).forEach(l -> marcados.add(l.codigo()));

        Set<CodigoLandmark> faltantes = EnumSet.copyOf(obrigatorios);
        faltantes.removeAll(marcados);
        if (!faltantes.isEmpty()) {
            throw new BusinessException("Pontos obrigatórios não marcados: " + faltantes);
        }
        if (analise.getFotoContentType() == null) {
            throw new BusinessException("Análise postural não pode ser concluída sem foto: " + id);
        }

        analise.setStatus(StatusAvaliacaoPostural.CONCLUIDA);

        return montarResposta(avaliacaoPosturalRepository.saveAndFlush(analise));
    }

    @Transactional
    public AvaliacaoPosturalResponseDTO cancelar(Long id) {
        AvaliacaoPostural analise = encontrar(id);

        analise.setAtivo(false);

        return montarResposta(avaliacaoPosturalRepository.saveAndFlush(analise));
    }

    /**
     * Uploads concorrentes na mesma análise podem ambos seguir o caminho de INSERT
     * e colidir na constraint única da foto; nesse caso a operação é repetida uma
     * vez, quando a busca passa a encontrar a linha já gravada e segue pelo caminho
     * de substituição — preservando a semântica idempotente do PUT (200).
     */
    public AvaliacaoPosturalFotoResponseDTO enviarFoto(Long id, MultipartFile foto) {
        try {
            return self.substituirFoto(id, foto);
        } catch (DataIntegrityViolationException e) {
            log.warn("Colisão de constraint ao enviar a foto da análise postural {}; repetindo como substituição", id);
            return self.substituirFoto(id, foto);
        }
    }

    @Transactional
    public AvaliacaoPosturalFotoResponseDTO substituirFoto(Long id, MultipartFile foto) {
        AvaliacaoPostural analise = encontrar(id);
        if (analise.getStatus() != StatusAvaliacaoPostural.RASCUNHO) {
            throw new BusinessException(
                    "Foto de análise postural concluída não pode ser substituída; cancele a análise e crie outra: "
                            + id);
        }

        byte[] conteudo = lerConteudo(foto);
        String contentType = detectarContentType(conteudo);
        Dimensao dimensao = lerDimensoes(conteudo);

        FotoArmazenada salva = fotoStorage.salvar(id, conteudo, contentType, dimensao.largura(), dimensao.altura());

        analise.setFotoContentType(contentType);
        // A substituição da foto mexe só na tabela de fotos; sem tocar a análise, o mesmo content type não a deixaria
        // suja e o listener de auditoria não registraria a alteração. O valor é sobrescrito no flush.
        analise.setDataAtualizacao(LocalDateTime.now());
        avaliacaoPosturalRepository.save(analise);

        return AvaliacaoPosturalFotoResponseDTO.from(id, salva);
    }

    @Transactional(readOnly = true)
    public FotoArmazenada buscarFoto(Long id) {
        AvaliacaoPostural analise = encontrar(id);
        return fotoStorage
                .recuperar(analise.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Análise postural sem foto: " + id));
    }

    private byte[] lerConteudo(MultipartFile foto) {
        if (foto == null || foto.isEmpty()) {
            throw new IllegalArgumentException("foto é obrigatória");
        }
        if (foto.getSize() > TAMANHO_MAXIMO_FOTO_BYTES) {
            throw new BusinessException("Foto excede o tamanho máximo permitido de 2 MB");
        }
        try {
            return foto.getBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao ler o conteúdo da foto", e);
        }
    }

    /** Formato validado pelos magic bytes do conteúdo — extensão e Content-Type informados não contam. */
    private String detectarContentType(byte[] conteudo) {
        if (comecaCom(conteudo, MAGIC_JPEG)) {
            return MediaType.IMAGE_JPEG_VALUE;
        }
        if (comecaCom(conteudo, MAGIC_PNG)) {
            return MediaType.IMAGE_PNG_VALUE;
        }
        throw new IllegalArgumentException("Formato de foto não suportado: envie JPEG ou PNG");
    }

    private boolean comecaCom(byte[] conteudo, byte[] prefixo) {
        if (conteudo.length < prefixo.length) {
            return false;
        }
        for (int i = 0; i < prefixo.length; i++) {
            if (conteudo[i] != prefixo[i]) {
                return false;
            }
        }
        return true;
    }

    private record Dimensao(int largura, int altura) {}

    /**
     * Largura/altura (exigidas pelo cálculo fiel dos ângulos) lidas apenas do
     * header da imagem, sem decodificar os pixels — evita alocar a imagem inteira
     * em memória e neutraliza decompression bombs junto com o teto de dimensões.
     */
    private Dimensao lerDimensoes(byte[] conteudo) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(conteudo))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Arquivo de foto inválido ou corrompido");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                int largura = reader.getWidth(0);
                int altura = reader.getHeight(0);
                if (largura > DIMENSAO_MAXIMA_PX || altura > DIMENSAO_MAXIMA_PX) {
                    throw new IllegalArgumentException(
                            "Foto excede a dimensão máxima de " + DIMENSAO_MAXIMA_PX + " px por lado");
                }
                return new Dimensao(largura, altura);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Arquivo de foto inválido ou corrompido");
        }
    }

    private AvaliacaoPostural encontrar(Long id) {
        return avaliacaoPosturalRepository
                .findAtivaById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Análise postural não encontrada: " + id));
    }

    private AvaliacaoFisioterapeutica encontrarAvaliacao(Long avaliacaoFisioterapeuticaId) {
        return avaliacaoFisioterapeuticaRepository
                .findByIdComPaciente(avaliacaoFisioterapeuticaId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Avaliação fisioterapêutica não encontrada: " + avaliacaoFisioterapeuticaId));
    }

    /** Os dois vínculos juntos são erro de requisição, não de regra: o CHECK da V51 também os recusaria. */
    private void exigirVinculoUnico(Long avaliacaoFisioterapeuticaId, Long reavaliacaoId) {
        if (avaliacaoFisioterapeuticaId != null && reavaliacaoId != null) {
            throw new IllegalArgumentException(
                    "Informe a avaliação fisioterapêutica ou a reavaliação da análise postural, não as duas");
        }
    }

    /**
     * Aponta a análise para a avaliação, para a reavaliação ou para nenhuma das duas. O registro tem de ser do mesmo
     * paciente da análise ({@code 422}) e não pode já ter outra análise ativa da mesma vista ({@code 409}, a regra do
     * índice parcial da V28/V51). Manter o vínculo atual não conta como duplicata da própria análise.
     */
    /**
     * O paciente da análise. Sem {@code pacienteId}, vale o da avaliação ou da reavaliação: o FE anterior à #247 cria
     * a análise só com {@code avaliacaoFisioterapeuticaId}, e entre o deploy da API e o do FE ele continua no ar. A
     * análise solta, sem vínculo, não tem de onde tirar o paciente e exige o campo ({@code 400}).
     */
    private Long pacienteDoPedido(AvaliacaoPosturalRequestDTO dto) {
        if (dto.pacienteId() != null) {
            return dto.pacienteId();
        }
        if (dto.avaliacaoFisioterapeuticaId() != null) {
            return encontrarAvaliacao(dto.avaliacaoFisioterapeuticaId())
                    .getPaciente()
                    .getId();
        }
        if (dto.reavaliacaoId() != null) {
            return reavaliacaoRepository
                    .findByIdComPaciente(dto.reavaliacaoId())
                    .orElseThrow(
                            () -> new ResourceNotFoundException("Reavaliação não encontrada: " + dto.reavaliacaoId()))
                    .getPaciente()
                    .getId();
        }
        throw new IllegalArgumentException("pacienteId é obrigatório na análise postural sem vínculo");
    }

    private void aplicarVinculo(AvaliacaoPostural analise, Long avaliacaoFisioterapeuticaId, Long reavaliacaoId) {
        Long pacienteId = analise.getPaciente().getId();
        AvaliacaoFisioterapeutica avaliacao = null;
        Reavaliacao reavaliacao = null;

        if (avaliacaoFisioterapeuticaId != null) {
            avaliacao = encontrarAvaliacao(avaliacaoFisioterapeuticaId);
            if (!Objects.equals(avaliacao.getPaciente().getId(), pacienteId)) {
                throw new BusinessException("Avaliação fisioterapêutica não pertence ao paciente da análise postural");
            }
            boolean jaVinculada = analise.getAvaliacaoFisioterapeutica() != null
                    && avaliacaoFisioterapeuticaId.equals(
                            analise.getAvaliacaoFisioterapeutica().getId());
            if (!jaVinculada
                    && avaliacaoPosturalRepository.existsByAvaliacaoFisioterapeuticaIdAndVistaAndAtivoTrue(
                            avaliacaoFisioterapeuticaId, analise.getVista())) {
                throw new ConflictException(
                        "Avaliação já possui análise postural ativa da vista " + analise.getVista());
            }
        } else if (reavaliacaoId != null) {
            reavaliacao = reavaliacaoRepository
                    .findByIdComPaciente(reavaliacaoId)
                    .orElseThrow(() -> new ResourceNotFoundException("Reavaliação não encontrada: " + reavaliacaoId));
            if (!Objects.equals(reavaliacao.getPaciente().getId(), pacienteId)) {
                throw new BusinessException("Reavaliação não pertence ao paciente da análise postural");
            }
            boolean jaVinculada = analise.getReavaliacao() != null
                    && reavaliacaoId.equals(analise.getReavaliacao().getId());
            if (!jaVinculada
                    && avaliacaoPosturalRepository.existsByReavaliacaoIdAndVistaAndAtivoTrue(
                            reavaliacaoId, analise.getVista())) {
                throw new ConflictException(
                        "Reavaliação já possui análise postural ativa da vista " + analise.getVista());
            }
        }

        analise.setAvaliacaoFisioterapeutica(avaliacao);
        analise.setReavaliacao(reavaliacao);
    }

    /** Análise concluída é imutável: se ficou ruim, cancela-se e cria-se outra. */
    private void garantirRascunho(AvaliacaoPostural analise, String acao) {
        if (analise.getStatus() != StatusAvaliacaoPostural.RASCUNHO) {
            throw new BusinessException("Análise postural concluída não pode ser " + acao + ": " + analise.getId());
        }
    }

    private void validarLandmarks(AvaliacaoPostural analise, List<LandmarkDTO> landmarks) {
        Set<CodigoLandmark> permitidos = CodigoLandmark.daVista(analise.getVista());
        Set<CodigoLandmark> vistos = EnumSet.noneOf(CodigoLandmark.class);

        for (LandmarkDTO landmark : landmarks) {
            if (!permitidos.contains(landmark.codigo())) {
                throw new BusinessException(
                        "Ponto " + landmark.codigo() + " não pertence à vista " + analise.getVista());
            }
            if (!vistos.add(landmark.codigo())) {
                throw new BusinessException("Ponto marcado em duplicidade: " + landmark.codigo());
            }
        }
    }

    /**
     * Achados da vista da análise (#256). Lista ausente não muda o que está gravado; presente, substitui, com os
     * repetidos descartados na ordem em que chegaram — a mesma semântica das opções da #248. Achado de outra vista ou
     * fora do enum vira 400.
     */
    private void aplicarAchados(AvaliacaoPostural analise, List<String> achados) {
        if (achados == null) {
            return;
        }
        LinkedHashSet<String> unicos = new LinkedHashSet<>();
        for (String achado : achados) {
            unicos.add(AchadoPosturalVista.exigirDaVista(achado, analise.getVista()));
        }
        analise.setAchados(List.copyOf(unicos));
    }

    private AvaliacaoPosturalResponseDTO montarResposta(AvaliacaoPostural analise) {
        List<LandmarkDTO> landmarks = desserializar(analise.getLandmarks());
        MetricasPosturaisDTO metricas = MetricasPosturaisCalculator.calcular(
                analise.getVista(),
                landmarks,
                analise.getLinhaPrumoX(),
                analise.getCalibracaoCmPorUnidade(),
                analise.getProporcaoImagem());
        return AvaliacaoPosturalResponseDTO.from(analise, landmarks, metricas);
    }

    private String serializar(List<LandmarkDTO> landmarks) {
        try {
            return objectMapper.writeValueAsString(landmarks);
        } catch (JacksonException e) {
            throw new IllegalStateException("Falha ao serializar landmarks da análise postural", e);
        }
    }

    private List<LandmarkDTO> desserializar(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<LandmarkDTO>>() {});
        } catch (JacksonException e) {
            throw new IllegalStateException("Falha ao ler landmarks da análise postural", e);
        }
    }
}
