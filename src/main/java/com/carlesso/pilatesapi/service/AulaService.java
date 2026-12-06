package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.config.AgendaProperties;
import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.BloqueioAgenda;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaRepository.PosicaoNoPacoteProjection;
import com.carlesso.pilatesapi.repository.BloqueioAgendaRepository;
import com.carlesso.pilatesapi.repository.DisponibilidadeProfissionalRepository;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository.AtendimentoDaAulaProjection;
import com.carlesso.pilatesapi.util.PaginacaoGuard;
import com.carlesso.pilatesapi.util.PeriodoGuard;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AulaService {

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    static final Set<String> CAMPOS_ORDENAVEIS_POR_PACIENTE = Set.of("data", "horario", "realizada");

    private final AulaRepository aulaRepository;
    private final ProfissionalRepository profissionalRepository;
    private final AgendaProperties agendaProperties;
    private final BloqueioAgendaRepository bloqueioAgendaRepository;
    private final DisponibilidadeProfissionalRepository disponibilidadeRepository;
    private final SessaoPilatesRepository sessaoRepository;

    public AulaService(
            AulaRepository aulaRepository,
            ProfissionalRepository profissionalRepository,
            AgendaProperties agendaProperties,
            BloqueioAgendaRepository bloqueioAgendaRepository,
            DisponibilidadeProfissionalRepository disponibilidadeRepository,
            SessaoPilatesRepository sessaoRepository) {
        this.disponibilidadeRepository = disponibilidadeRepository;
        this.sessaoRepository = sessaoRepository;
        this.aulaRepository = aulaRepository;
        this.profissionalRepository = profissionalRepository;
        this.agendaProperties = agendaProperties;
        this.bloqueioAgendaRepository = bloqueioAgendaRepository;
    }

    /**
     * Gera as aulas do pacote. Acontece na criação da cobrança, sem esperar o pagamento (#284); a confirmação só gera
     * as das cobranças anteriores a essa regra.
     */
    @Transactional
    public List<Aula> gerarAulas(Pagamento pagamento) {
        List<Aula> aulas = novasAulas(
                pagamento,
                datasDoPacote(pagamento.getPlano(), pagamento.getPeriodoInicio(), pagamento.getAulasPacote()));
        ratearValorBase(pagamento, aulas);
        return aulaRepository.saveAll(aulas);
    }

    /** Monta, sem salvar nem ratear o valor, as aulas da cobrança nas {@code datas} em que o paciente está livre. */
    private List<Aula> novasAulas(Pagamento pagamento, List<LocalDate> datas) {
        if (!pagamento.getPaciente().isAtivo()) {
            throw new BusinessException("Paciente inativo não pode ter aulas geradas");
        }

        // A aula nasce com o fisioterapeuta padrão do paciente (#245) quando ele tem vaga e disponibilidade no horário;
        // senão, sem profissional, e a capacidade só entra em jogo quando alguém for atribuído.
        LocalTime horario = pagamento.getPlano().getHorario();

        Profissional padrao = travarPadraoAtivo(pagamento.getPaciente().getProfissionalPadrao());
        List<BloqueioAgenda> feriados = bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(
                datas.get(0), datas.get(datas.size() - 1));

        List<Aula> aulas = new ArrayList<>();
        // Uma aula que o paciente já tem na data não é duplicada, mas a data conta para o pacote (#243).
        for (LocalDate data : datas) {
            if (!aulaRepository.existsByPacienteAndData(pagamento.getPaciente(), data)) {
                Aula aula = new Aula();
                aula.setPaciente(pagamento.getPaciente());
                aula.setPagamento(pagamento);
                aula.setData(data);
                aula.setHorario(horario);
                if (pagamento.dataReservada(data)) {
                    // Data do período de ausência (#263): a aula guarda o horário do paciente e ocupa a vaga. Continua
                    // reservada mesmo num feriado — já é paga pelo percentual da reserva.
                    aula.marcarReservada();
                } else {
                    // Aula em feriado já cadastrado nasce realizada (#244).
                    feriadoQueCobre(feriados, data).ifPresent(aula::marcarFeriado);
                }
                aula.setProfissional(profissionalPadraoParaAula(padrao, aula));
                aulas.add(aula);
            }
        }
        return aulas;
    }

    /**
     * Leva as aulas de uma cobrança em aberto ao pacote que ela acabou de receber (#284). Só muda o que precisa, em vez
     * de gerar tudo de novo, para não perder remarcação, troca de profissional nem confirmação:
     *
     * <ul>
     *   <li>pacote menor: saem as últimas aulas;
     *   <li>pacote maior: entram as datas que faltam;
     *   <li>reserva: as aulas que entram no período de ausência viram reservadas, e as que saem voltam a normais;
     *   <li>o {@code valor_base} é repartido de novo entre as que ficam.
     * </ul>
     *
     * A cobrança ainda sem aulas, anterior à #284, continua sem: elas nascem na confirmação.
     *
     * @param aulasAnterior tamanho do pacote antes do ajuste
     * @param convertidas ids das aulas da cobrança que têm cobrança complementar (#263)
     * @throws ConflictException ({@code 409}) se o ajuste mexeria em aula que já aconteceu, confirmada ou com sessão
     */
    @Transactional
    public void ajustarAulasDoPacote(
            Pagamento pagamento, int aulasAnterior, List<Aula> aulas, Set<Long> convertidas, LocalDate hoje) {
        if (aulas.isEmpty()) {
            return;
        }
        if (!convertidas.isEmpty()) {
            throw new ConflictException(
                    "O pacote não pode ser ajustado: a cobrança tem aula convertida de reservada, com cobrança"
                            + " complementar");
        }
        List<LocalDate> datas =
                datasDoPacote(pagamento.getPlano(), pagamento.getPeriodoInicio(), pagamento.getAulasPacote());
        // A data em que o paciente já tinha aula de outra cobrança conta no pacote, sem aula nesta (#243).
        long ocupadas = datas.stream()
                .filter(data -> aulaRepository.existsByPacienteAndDataAndPagamentoIdNot(
                        pagamento.getPaciente(), data, pagamento.getId()))
                .count();
        int manter = (int) Math.min(aulas.size(), datas.size() - ocupadas);
        List<Aula> ficam = new ArrayList<>(aulas.subList(0, manter));
        List<Aula> saem = aulas.subList(manter, aulas.size());

        saem.forEach(aula -> exigirIntocada(aula, convertidas, hoje));
        aulaRepository.deleteAll(saem);

        List<BloqueioAgenda> feriados = bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(
                aulas.get(0).getData(), aulas.get(aulas.size() - 1).getData());
        for (Aula aula : ficam) {
            if (pagamento.dataReservada(aula.getData()) != aula.isReservada()) {
                exigirIntocada(aula, convertidas, hoje);
                alternarReserva(aula, feriados);
            }
        }

        if (datas.size() > aulasAnterior) {
            ficam.addAll(aulaRepository.saveAll(novasAulas(pagamento, datas.subList(aulasAnterior, datas.size()))));
        }
        ratearValorBase(pagamento, ficam);
    }

    /** Mesma precedência da geração: a reservada vence o feriado, e a que deixa de ser reservada pode ser de feriado. */
    private void alternarReserva(Aula aula, List<BloqueioAgenda> feriados) {
        if (aula.isReservada()) {
            aula.converterReserva(aula.getValorBase());
            feriadoQueCobre(feriados, aula.getData()).ifPresent(b -> marcarFeriado(aula, b));
            return;
        }
        boolean eraFeriado = aula.isFeriado();
        if (eraFeriado) {
            aula.desmarcarFeriado();
        }
        aula.marcarReservada();
        if (eraFeriado) {
            // No feriado o profissional é atribuído sem conferir vaga; a reservada ocupa a vaga.
            liberarProfissionalSemVaga(aula);
        }
    }

    /**
     * Apaga as aulas de uma cobrança em aberto que vai ser excluída (#284).
     *
     * @param convertidas ids das aulas da cobrança que têm cobrança complementar (#263)
     * @throws ConflictException ({@code 409}) se alguma já aconteceu, é de feriado, foi confirmada ou tem sessão
     */
    @Transactional
    public void excluirAulasDaCobranca(List<Aula> aulas, Set<Long> convertidas, LocalDate hoje) {
        for (Aula aula : aulas) {
            if (aula.isFeriado()) {
                throw aulaTocada(aula, "é de feriado");
            }
            exigirIntocada(aula, convertidas, hoje);
        }
        aulaRepository.deleteAll(aulas);
    }

    /**
     * A aula de cobrança em aberto pode ser apagada ou trocar de situação sem desfazer um registro. A reservada e a de
     * feriado nascem realizadas sem ter acontecido: só contam a partir da data.
     */
    private void exigirIntocada(Aula aula, Set<Long> convertidas, LocalDate hoje) {
        boolean realizadaSoNaData = aula.isReservada() || aula.isFeriado();
        if (realizadaSoNaData && aula.getData().isBefore(hoje)) {
            throw aulaTocada(aula, aula.isFeriado() ? "é de feriado e a data já passou" : "é reservada e já passou");
        }
        if (aula.isRealizada() && !realizadaSoNaData) {
            throw aulaTocada(aula, "já foi realizada");
        }
        if (aula.getStatusConfirmacao() != StatusConfirmacao.PENDENTE) {
            throw aulaTocada(aula, "tem confirmação ou ausência registrada");
        }
        if (convertidas.contains(aula.getId())) {
            throw aulaTocada(aula, "foi convertida de reservada e tem cobrança complementar");
        }
        if (sessaoRepository.findByAulaId(aula.getId()).isPresent()) {
            throw aulaTocada(aula, "tem sessão vinculada");
        }
    }

    private static ConflictException aulaTocada(Aula aula, String motivo) {
        return new ConflictException("A aula de %s não pode ser alterada: %s".formatted(aula.getData(), motivo));
    }

    /**
     * Reparte o valor do pagamento entre as aulas geradas (#263), base do repasse de cada uma: a aula normal pesa 1 e a
     * reservada pesa o percentual da reserva. Os centavos que o arredondamento deixa ficam na última aula, para a soma
     * bater com o valor. Só as aulas criadas entram: a que o paciente já tinha na data pertence a outro pagamento.
     */
    static void ratearValorBase(Pagamento pagamento, List<Aula> aulas) {
        ratearValorBase(pagamento, aulas, Aula::isReservada);
    }

    /**
     * Rateio do {@link #ratearValorBase(Pagamento, List)} com o critério de peso explícito: {@code pesaPercentual} diz
     * quais aulas pesam o percentual da reserva. A correção de pagamento pago (#267) inclui as aulas reservadas já
     * convertidas, que nasceram com esse peso.
     */
    public static void ratearValorBase(Pagamento pagamento, List<Aula> aulas, Predicate<Aula> pesaPercentual) {
        if (aulas.isEmpty()) {
            return;
        }
        BigDecimal pesoReservada = pagamento.getPercentualReserva() != null
                ? pagamento.getPercentualReserva().divide(CEM, 6, RoundingMode.HALF_UP)
                : BigDecimal.ONE;
        List<BigDecimal> pesos = aulas.stream()
                .map(a -> pesaPercentual.test(a) ? pesoReservada : BigDecimal.ONE)
                .toList();
        BigDecimal soma = pesos.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal distribuido = BigDecimal.ZERO;
        for (int i = 0; i < aulas.size() - 1; i++) {
            BigDecimal parte = pagamento.getValor().multiply(pesos.get(i)).divide(soma, 2, RoundingMode.HALF_UP);
            aulas.get(i).setValorBase(parte);
            distribuido = distribuido.add(parte);
        }
        aulas.get(aulas.size() - 1).setValorBase(pagamento.getValor().subtract(distribuido));
    }

    /**
     * Converte a aula reservada em aula normal e pendente (#263), com o novo valor base. Ela já ocupava a vaga, mas a
     * capacidade é conferida de novo, com o mesmo lock da atribuição: um {@code realizar} com outro profissional pode
     * ter passado o horário do limite enquanto ela estava reservada.
     *
     * @throws ConflictException ({@code 409}) se a aula não está reservada ou o horário não tem mais vaga
     */
    @Transactional
    public void converterReserva(Aula aula, BigDecimal novoValorBase) {
        if (!aula.isReservada()) {
            throw new ConflictException("Só aula reservada pode ser convertida em aula normal");
        }
        exigirVagaNoHorario(aula, aula.getProfissional(), aula.getData(), aula.getHorario());
        aula.converterReserva(novoValorBase);
    }

    /**
     * Quantas datas do pacote do pagamento caem no período de ausência (#263): as aulas reservadas que ele tem ou vai
     * gerar. Calculado das datas do pacote, e não das aulas, para valer também antes da confirmação.
     */
    public static int contarDatasReservadas(Pagamento pagamento) {
        if (!pagamento.temReserva() || pagamento.isComplemento()) {
            return 0;
        }
        return (int)
                datasDoPacote(pagamento.getPlano(), pagamento.getPeriodoInicio(), pagamento.getAulasPacote()).stream()
                        .filter(pagamento::dataReservada)
                        .count();
    }

    /** Datas do pacote cheio do plano que começa em {@code inicio}; ver {@link #datasDoPacote(Plano, LocalDate, int)}. */
    public static List<LocalDate> datasDoPacote(Plano plano, LocalDate inicio) {
        return datasDoPacote(plano, inicio, plano.getTamanhoDoPacote());
    }

    /**
     * Datas de um pacote de {@code tamanho} aulas que começa em {@code inicio}: as próximas ocorrências dos
     * {@code diasSemana} do plano, a partir de {@code inicio} inclusive. O tamanho é o da cobrança (#262) — o pacote do
     * plano ({@link Plano#getTamanhoDoPacote()}) ou menos, no mês proporcional. A última data é o {@code periodoFim} do
     * pagamento — geração e cálculo do período usam este único método para não divergirem.
     */
    public static List<LocalDate> datasDoPacote(Plano plano, LocalDate inicio, int tamanho) {
        Set<DayOfWeek> dias = plano.getDiasSemana() == null ? Set.of() : Set.copyOf(plano.getDiasSemana());
        if (dias.isEmpty()) {
            throw new BusinessException("Plano sem dias da semana não gera pacote de aulas");
        }
        if (tamanho < 1) {
            throw new IllegalArgumentException("O pacote precisa ter ao menos uma aula");
        }
        List<LocalDate> datas = new ArrayList<>(tamanho);
        LocalDate data = inicio;
        while (datas.size() < tamanho) {
            if (dias.contains(data.getDayOfWeek())) {
                datas.add(data);
            }
            data = data.plusDays(1);
        }
        return datas;
    }

    /** Último dia do pacote cheio do plano que começa em {@code inicio}. */
    public static LocalDate fimDoPacote(Plano plano, LocalDate inicio) {
        return fimDoPacote(plano, inicio, plano.getTamanhoDoPacote());
    }

    /** Último dia do pacote de {@code tamanho} aulas que começa em {@code inicio}: o {@code periodoFim} do pagamento. */
    public static LocalDate fimDoPacote(Plano plano, LocalDate inicio, int tamanho) {
        List<LocalDate> datas = datasDoPacote(plano, inicio, tamanho);
        return datas.get(datas.size() - 1);
    }

    /**
     * Aplica a marcação de feriado de um bloqueio que foi criado, editado ou excluído (#244). Primeiro desfaz o que o
     * bloqueio marcou antes — só as aulas que ele marcou, nunca uma realizada de verdade. Depois, se o bloqueio
     * ({@code null} na exclusão) é feriado de dia inteiro, marca as aulas ainda não realizadas de pacientes ativos do
     * período dele. Por fim, as datas desmarcadas que outro feriado ainda cobre voltam a ser marcadas por esse outro, e
     * as que voltam a pendentes têm o profissional conferido: na aula de feriado ele foi atribuído sem checar vaga.
     */
    @Transactional
    public void sincronizarFeriado(Long bloqueioId, BloqueioAgenda bloqueio) {
        List<Aula> desmarcadas = bloqueioId == null ? List.of() : aulaRepository.findByBloqueioFeriadoId(bloqueioId);
        desmarcadas.forEach(Aula::desmarcarFeriado);

        if (bloqueio != null && bloqueio.marcaAulasComoFeriado()) {
            aulaRepository
                    .findByRealizadaFalseAndPacienteAtivoTrueAndDataBetween(
                            bloqueio.getDataInicio(), bloqueio.getDataFim())
                    .forEach(aula -> marcarFeriado(aula, bloqueio));
        }

        List<Aula> soltas = desmarcadas.stream()
                .filter(a -> !a.isRealizada() && a.getPaciente().isAtivo())
                .toList();
        if (!soltas.isEmpty()) {
            LocalDate de =
                    soltas.stream().map(Aula::getData).min(LocalDate::compareTo).orElseThrow();
            LocalDate ate =
                    soltas.stream().map(Aula::getData).max(LocalDate::compareTo).orElseThrow();
            List<BloqueioAgenda> outros =
                    bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(de, ate).stream()
                            .filter(b -> !Objects.equals(b.getId(), bloqueioId))
                            .toList();
            soltas.forEach(aula -> feriadoQueCobre(outros, aula.getData()).ifPresent(b -> marcarFeriado(aula, b)));
        }
        // Uma a uma: o flush automático antes de cada contagem faz a aula liberada antes abrir a vaga para a seguinte.
        soltas.stream().filter(a -> !a.isRealizada()).forEach(this::liberarProfissionalSemVaga);
    }

    /**
     * Reativação do paciente (#244): enquanto inativo, as aulas dele ficaram fora da marcação de feriado. Ao voltar, as
     * pendentes que caem num {@code FERIADO} de dia inteiro são marcadas agora, para valer a regra de que toda aula
     * pendente num feriado é de feriado — sem isso, ela ficaria sem repasse e viraria falta depois da data.
     */
    @Transactional
    public void marcarFeriadosDoPaciente(Long pacienteId) {
        List<Aula> pendentes = aulaRepository.findByPacienteIdAndRealizadaFalse(pacienteId);
        if (pendentes.isEmpty()) {
            return;
        }
        LocalDate de =
                pendentes.stream().map(Aula::getData).min(LocalDate::compareTo).orElseThrow();
        LocalDate ate =
                pendentes.stream().map(Aula::getData).max(LocalDate::compareTo).orElseThrow();
        List<BloqueioAgenda> feriados = bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(de, ate);
        if (feriados.isEmpty()) {
            return;
        }
        pendentes.forEach(aula -> feriadoQueCobre(feriados, aula.getData()).ifPresent(b -> marcarFeriado(aula, b)));
    }

    /**
     * A aula que deixou de ser feriado volta a disputar o horário. O profissional dela pode ter sido atribuído durante o
     * feriado, sem checar vaga nem disponibilidade; se ele não cabe mais, a aula fica sem profissional e entra em
     * {@code aulasSemProfissional} do pagamento, para a recepção decidir — como na geração (#245).
     */
    private void liberarProfissionalSemVaga(Aula aula) {
        Profissional profissional = aula.getProfissional();
        if (profissional == null || aula.getHorario() == null) {
            return;
        }
        if (!cabeNoHorario(profissional, aula)) {
            aula.setProfissional(null);
        }
    }

    /**
     * Marca a aula como feriado. A aula sem profissional recebe o padrão ativo do paciente (#245): realizada, ela gera
     * repasse, e sem profissional o repasse não teria dono. Sem padrão, segue sem profissional e continua aceitando a
     * atribuição em {@link #atribuirProfissional}.
     */
    private void marcarFeriado(Aula aula, BloqueioAgenda bloqueio) {
        aula.marcarFeriado(bloqueio);
        if (aula.getProfissional() == null) {
            Profissional padrao = aula.getPaciente().getProfissionalPadrao();
            if (padrao != null && padrao.isAtivo()) {
                aula.setProfissional(padrao);
            }
        }
    }

    /**
     * O padrão do paciente (#245), travado como em {@link #exigirVagaNoHorario} para gerações concorrentes não
     * passarem da capacidade. Profissional inativo não é usado: as aulas nascem sem profissional.
     */
    private Profissional travarPadraoAtivo(Profissional padrao) {
        if (padrao == null) {
            return null;
        }
        return profissionalRepository
                .findByIdForUpdate(padrao.getId())
                .filter(Profissional::isAtivo)
                .orElse(null);
    }

    /**
     * Profissional com que a aula gerada nasce: o padrão, se ele tem vaga no horário e o horário cabe na
     * disponibilidade dele. Senão a aula nasce sem profissional, como antes da #245, e entra em
     * {@code aulasSemProfissional} do pagamento. Aula sem horário não disputa agenda e recebe o padrão; a de feriado
     * também, sem checagem, porque ninguém comparece e o repasse vai para o profissional da aula.
     */
    private Profissional profissionalPadraoParaAula(Profissional padrao, Aula aula) {
        if (padrao == null || aula.getHorario() == null || aula.isFeriado()) {
            return padrao;
        }
        return cabeNoHorario(padrao, aula) ? padrao : null;
    }

    /** O horário da aula cabe na disponibilidade do profissional e ainda há vaga nele. */
    private boolean cabeNoHorario(Profissional profissional, Aula aula) {
        return dentroDaDisponibilidade(profissional, aula.getData(), aula.getHorario())
                && ocupadasNoHorario(aula, profissional, aula.getData(), aula.getHorario())
                        < agendaProperties.capacidadePorHorario();
    }

    /** Sem disponibilidade cadastrada não há restrição, como em {@code GET /disponibilidades/verificar} (#216). */
    private boolean dentroDaDisponibilidade(Profissional profissional, LocalDate data, LocalTime horario) {
        if (!disponibilidadeRepository.existsByProfissionalId(profissional.getId())) {
            return true;
        }
        return disponibilidadeRepository
                .findByProfissionalIdAndDiaSemana(profissional.getId(), data.getDayOfWeek())
                .stream()
                .anyMatch(faixa -> faixa.contem(horario));
    }

    private static Optional<BloqueioAgenda> feriadoQueCobre(List<BloqueioAgenda> feriados, LocalDate data) {
        return feriados.stream()
                .filter(b -> !data.isBefore(b.getDataInicio()) && !data.isAfter(b.getDataFim()))
                .findFirst();
    }

    @Transactional(readOnly = true)
    public Page<AulaResponseDTO> buscarPorPaciente(Long pacienteId, Pageable pageable) {
        return aulaRepository.findByPacienteId(
                pacienteId,
                PaginacaoGuard.comNulosNoFimEDesempatePorId(
                        pageable, CAMPOS_ORDENAVEIS_POR_PACIENTE, Sort.Direction.DESC));
    }

    @Transactional(readOnly = true)
    public List<AulaResponseDTO> listarPorPeriodo(
            LocalDate inicio, LocalDate fim, Long profissionalId, Long pacienteId, Boolean realizada) {
        PeriodoGuard.exigirPeriodoValido(inicio, fim);
        List<AulaResponseDTO> aulas =
                aulaRepository.findAgendaPorPeriodo(inicio, fim, profissionalId, pacienteId, realizada);
        PeriodoGuard.exigirVolumeSuportado(aulas.size());
        return aulas;
    }

    @Transactional(readOnly = true)
    public List<AulaResponseDTO> buscarPorPagamento(Long pagamentoId) {
        return respostas(aulaRepository.findByPagamentoIdOrderByData(pagamentoId));
    }

    @Transactional(readOnly = true)
    public AulaResponseDTO buscarPorId(Long id) {
        return resposta(encontrar(id));
    }

    @Transactional
    public AulaResponseDTO realizarAula(Long id) {
        return realizarAula(id, null);
    }

    /**
     * Realiza a aula. Com {@code profissionalId}, o vínculo é sobrescrito <b>sem</b> checar a capacidade do horário:
     * a rota registra uma aula que já aconteceu, e recusar o fato obrigaria a recepção a lançá-lo com o profissional
     * errado — o que corromperia o repasse.
     */
    @Transactional
    public AulaResponseDTO realizarAula(Long id, Long profissionalId) {
        Aula aula = encontrar(id);
        exigirNaoReservada(aula);
        if (aula.isRealizada()) {
            throw new ConflictException("Aula já foi marcada como realizada");
        }
        exigirSemAusencia(aula);
        marcarRealizada(aula, resolverProfissional(profissionalId));
        return resposta(aula);
    }

    /**
     * A regra de {@link #realizarAula(Long, Long)}, compartilhada com o atendimento da aula (#246): sem profissional, o
     * vínculo previamente atribuído é preservado; com ele, é sobrescrito sem conferir a capacidade do horário.
     */
    public void marcarRealizada(Aula aula, Profissional profissional) {
        if (profissional != null) {
            aula.setProfissional(profissional);
        }
        aula.setRealizada(true);
    }

    @Transactional
    public AulaResponseDTO atribuirProfissional(Long id, Long profissionalId) {
        Aula aula = encontrar(id);
        // A aula de feriado é realizada sem atendimento: o profissional define só quem recebe o repasse (#244), então a
        // troca continua aberta e não disputa vaga no horário. A reservada (#263) também aceita a troca, mas, como
        // guarda o horário do paciente, continua disputando a vaga.
        // A ausência sem justificativa (#275) é realizada sem atendimento, como a de feriado, e libera a vaga.
        if (aula.isRealizada() && !aula.isFeriado() && !aula.isReservada() && !aula.isAusenciaRealizada()) {
            throw new ConflictException("Aula já realizada não pode ter o profissional alterado");
        }
        Profissional profissional = resolverProfissional(profissionalId);
        if (aula.isFeriado() || aula.isNaoVem()) {
            aula.setProfissional(profissional);
            return resposta(aula);
        }
        // Reatribuir quem já está na aula não ocupa vaga nova. Sem este atalho, um horário que passou da capacidade
        // por um realizar (que não confere vaga) recusaria com 409 uma operação que não muda nada.
        if (mesmoProfissional(profissional, aula.getProfissional())) {
            return resposta(aula);
        }
        exigirVagaNoHorario(aula, profissional, aula.getData(), aula.getHorario());
        aula.setProfissional(profissional);
        return resposta(aula);
    }

    /**
     * Grava a modalidade e a observação da aula (#276). São anotações da agenda: valem em qualquer estado da aula,
     * inclusive realizada, de feriado ou reservada, e não mexem em vaga, repasse nem confirmação. A observação em
     * branco é gravada como nula.
     */
    @Transactional
    public AulaResponseDTO atualizarDetalhes(Long id, ModalidadeAula modalidade, String observacao) {
        Aula aula = encontrar(id);
        String texto = observacao == null || observacao.isBlank() ? null : observacao.trim();
        aula.atualizarDetalhes(modalidade, texto);
        return resposta(aulaRepository.saveAndFlush(aula));
    }

    /**
     * Troca a data e, opcionalmente, o horário de uma aula ainda não realizada. {@code novoHorario} nulo preserva o
     * horário atual — a rota é um {@code PATCH}, e o campo ausente não apaga o que já estava na agenda.
     *
     * <p>A nova data não é confrontada com {@code periodoInicio}/{@code periodoFim} do pagamento de origem, e pode
     * estar no passado: a decisão de negócio da #170 foi deixar a recepção remarcar livremente, inclusive
     * registrando reposições já ocorridas. O {@code pagamento_id} nunca muda — a aula continua pertencendo ao
     * pagamento que a gerou, mesmo caindo em outro mês, e é por isso que o repasse do profissional pode contá-la
     * num período diferente do que a pagou.
     *
     * <p>Com profissional atribuído, o novo dia e horário precisam ter vaga na agenda dele (ver
     * {@link #exigirVagaNoHorario}).
     */
    @Transactional
    public AulaResponseDTO remarcar(Long id, LocalDate novaData, LocalTime novoHorario) {
        Aula aula = encontrar(id);
        exigirNaoReservada(aula);
        if (aula.isRealizada()) {
            throw new ConflictException("Aula já realizada não pode ser remarcada");
        }
        LocalTime horario = novoHorario != null ? novoHorario : aula.getHorario();
        boolean mudaData = !novaData.equals(aula.getData());
        if (!mudaData && Objects.equals(horario, aula.getHorario())) {
            return resposta(aula);
        }
        boolean reposicao = aula.isPendenteDeReposicao();
        if (reposicao) {
            exigirDataLivreDoProximoPacote(aula, novaData);
        }
        // Só a troca de dia pode colidir com a (paciente_id, data): mudar a hora no mesmo dia mantém a própria aula.
        if (mudaData && aulaRepository.existsByPacienteAndData(aula.getPaciente(), novaData)) {
            throw new ConflictException(conflitoDeData(novaData));
        }
        // Remarcar para um feriado de dia inteiro marca a aula, como na geração e no cadastro do feriado (#244): toda
        // aula
        // pendente num FERIADO é de feriado, e não depende de o bloqueio ser editado depois. Sem atendimento, a vaga
        // no horário não é conferida.
        Optional<BloqueioAgenda> feriado = mudaData
                ? feriadoQueCobre(
                        bloqueioAgendaRepository.findFeriadosDiaInteiroQueIntersectam(novaData, novaData), novaData)
                : Optional.empty();
        if (feriado.isEmpty()) {
            exigirVagaNoHorario(aula, aula.getProfissional(), novaData, horario);
        }
        aula.setData(novaData);
        aula.setHorario(horario);
        // A confirmação era do dia e do horário antigos (#275): a aula remarcada precisa ser confirmada de novo, e a
        // pendente de reposição passa a ser a reposição.
        if (reposicao) {
            aula.marcarComoReposicao();
        } else {
            aula.reiniciarConfirmacao();
        }
        feriado.ifPresent(b -> marcarFeriado(aula, b));
        // A sessão vinculada (#246) é o registro clínico desta aula: a data e o horário dela acompanham a remarcação.
        // Só a aula pendente chega aqui, então só a sessão vinculada pela V50, ainda agendada, é movida.
        sessaoRepository.findByAulaId(aula.getId()).ifPresent(sessao -> {
            sessao.setData(novaData);
            sessao.setHorario(horario);
        });
        // A checagem acima não fecha a janela entre o exists e o update — a constraint (paciente_id, data) é a única
        // garantia real. Sem este flush a violação só apareceria no commit, longe deste catch, e escaparia como 500.
        try {
            aulaRepository.saveAndFlush(aula);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(conflitoDeData(novaData));
        }
        return resposta(aula);
    }

    /**
     * Recusa com {@code 409} quando o profissional já atende {@code capacidadePorHorario} aulas que disputam o horário.
     *
     * <p>Toda aula dura {@code duracaoAulaMinutos}, então outra aula disputa o horário quando seu início fica a menos
     * dessa duração do início desta. A contagem é conservadora: duas aulas que não se sobrepõem entre si mas sobrepõem
     * esta contam ambas. Só pesa em grades com horários quebrados; com turmas em horários alinhados à duração, a conta é
     * exata.
     *
     * <p>Sem profissional ou sem horário não há o que conferir: a aula ainda não ocupa a agenda de ninguém. O lock no
     * profissional serializa as checagens concorrentes, já que nenhuma constraint do banco garante a capacidade.
     */
    private void exigirVagaNoHorario(Aula aula, Profissional profissional, LocalDate data, LocalTime horario) {
        if (profissional == null || horario == null) {
            return;
        }
        profissionalRepository.findByIdForUpdate(profissional.getId());
        long ocupadas = ocupadasNoHorario(aula, profissional, data, horario);
        int capacidade = agendaProperties.capacidadePorHorario();
        if (ocupadas >= capacidade) {
            throw new ConflictException(
                    "Profissional %s já atende %d aula(s) em %s às %s; a capacidade por horário é %d"
                            .formatted(profissional.getNome(), ocupadas, data, horario, capacidade));
        }
    }

    /**
     * Aulas do profissional que disputam o horário. A aula ainda não salva (geração) não tem id: {@code -1} evita
     * o {@code a.id <> NULL}, que no SQL não é verdadeiro para nenhuma linha e zeraria a contagem.
     */
    private long ocupadasNoHorario(Aula aula, Profissional profissional, LocalDate data, LocalTime horario) {
        int duracao = agendaProperties.duracaoAulaMinutos();
        LocalTime de = horario.minusMinutes(duracao);
        LocalTime ate = horario.plusMinutes(duracao);
        return aulaRepository.countConcorrentesDoProfissional(
                profissional.getId(),
                data,
                de.isAfter(horario) ? null : de,
                ate.isBefore(horario) ? null : ate,
                aula.getId() != null ? aula.getId() : -1L);
    }

    /**
     * A reposição não pode cair num dia de aula do plano depois do fim do pacote (#275): esse dia é do pacote seguinte,
     * e a geração das aulas dele contaria a data como já usada ({@code existsByPacienteAndData}), tirando uma aula do
     * paciente — a reposição contada em dobro. Outro dia da semana, ou qualquer dia com o plano encerrado, é livre.
     */
    private static void exigirDataLivreDoProximoPacote(Aula aula, LocalDate novaData) {
        Pagamento pagamento = aula.getPagamento();
        Plano plano = pagamento.getPlano();
        if (plano == null || !plano.isAtivo() || plano.getDiasSemana() == null || pagamento.getPeriodoFim() == null) {
            return;
        }
        if (novaData.isAfter(pagamento.getPeriodoFim()) && plano.getDiasSemana().contains(novaData.getDayOfWeek())) {
            throw new ConflictException(
                    "A reposição não pode cair em %s: é dia de aula do próximo pacote do plano. Escolha outro dia"
                            .formatted(novaData));
        }
    }

    /**
     * A aula de quem avisou que não vem (#275) não é realizada nem atendida pela rota normal: a ausência é desfeita
     * por {@code PATCH /aulas/{id}/confirmacao}, e a pendente de reposição é remarcada.
     */
    public static void exigirSemAusencia(Aula aula) {
        if (aula.isNaoVem()) {
            throw new ConflictException(
                    "O paciente avisou que não vem: desfaça a ausência (PATCH /aulas/{id}/confirmacao) ou remarque a"
                            + " aula");
        }
    }

    /**
     * A aula reservada (#263) não teve atendimento e guarda o horário do paciente ausente: realizá-la ou remarcá-la
     * exige convertê-la antes, o que gera a cobrança da diferença.
     */
    public static void exigirNaoReservada(Aula aula) {
        if (aula.isReservada()) {
            throw new ConflictException(
                    "Aula reservada pela ausência do paciente: converta-a em aula normal antes (PATCH"
                            + " /aulas/{id}/converter-reserva)");
        }
    }

    private static boolean mesmoProfissional(Profissional novo, Profissional atual) {
        return novo != null && atual != null && Objects.equals(novo.getId(), atual.getId());
    }

    private String conflitoDeData(LocalDate data) {
        return "Paciente já possui aula na data " + data;
    }

    /** Resposta de uma aula com o atendimento vinculado a ela (#246). */
    public AulaResponseDTO resposta(Aula aula) {
        return respostas(List.of(aula)).get(0);
    }

    /**
     * Respostas das aulas carregadas como entidade, com o atendimento vinculado a cada uma (#246) numa consulta só para
     * o lote. As listagens projetadas em JPQL trazem o mesmo dado por {@code LEFT JOIN}.
     */
    private List<AulaResponseDTO> respostas(List<Aula> aulas) {
        if (aulas.isEmpty()) {
            return List.of();
        }
        Map<Long, AtendimentoDaAulaProjection> atendimentos =
                sessaoRepository
                        .findAtendimentosDasAulas(
                                aulas.stream().map(Aula::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(AtendimentoDaAulaProjection::getAulaId, Function.identity()));
        Map<Long, PosicaoNoPacoteProjection> posicoes =
                aulaRepository
                        .findPosicoesNoPacote(aulas.stream().map(Aula::getId).toList())
                        .stream()
                        .collect(Collectors.toMap(PosicaoNoPacoteProjection::getAulaId, Function.identity()));
        return aulas.stream()
                .map(aula -> {
                    AtendimentoDaAulaProjection atendimento = atendimentos.get(aula.getId());
                    PosicaoNoPacoteProjection posicao = posicoes.get(aula.getId());
                    return AulaResponseDTO.from(
                            aula,
                            atendimento != null ? atendimento.getSessaoId() : null,
                            atendimento != null && Boolean.TRUE.equals(atendimento.getTemEvolucao()),
                            posicao != null ? posicao.getNumero() : null,
                            posicao != null ? posicao.getTotal() : null);
                })
                .toList();
    }

    public Profissional resolverProfissional(Long profissionalId) {
        if (profissionalId == null) {
            return null;
        }
        Profissional profissional = profissionalRepository
                .findById(profissionalId)
                .orElseThrow(() -> new ResourceNotFoundException("Profissional não encontrado: " + profissionalId));
        if (!profissional.isAtivo()) {
            throw new BusinessException("Profissional inativo não pode ser vinculado à aula");
        }
        return profissional;
    }

    /**
     * Aula de paciente ativo; a de paciente inativo responde {@code 404}, como em todas as rotas de aula. Este método e
     * os auxiliares do atendimento ({@link #resposta}, {@link #marcarRealizada}, {@link #resolverProfissional}) são
     * públicos porque o {@link AtendimentoService} os chama pelo proxy transacional, que só garante delegar ao alvo os
     * métodos públicos.
     */
    public Aula encontrar(Long id) {
        return aulaRepository
                .findByIdAndPacienteAtivoTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Aula não encontrada: " + id));
    }
}
