package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.dto.AulaResponseDTO;
import com.carlesso.pilatesapi.dto.AulasPorProfissionalDTO;
import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Paciente;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AulaRepository extends JpaRepository<Aula, Long> {

    boolean existsByPacienteAndData(Paciente paciente, LocalDate data);

    /** A data está ocupada por aula de outra cobrança do paciente: conta no pacote sem gerar aula (#243, #284). */
    boolean existsByPacienteAndDataAndPagamentoIdNot(Paciente paciente, LocalDate data, Long pagamentoId);

    /** O pagamento já tem aulas: a confirmação não as gera de novo (#284). */
    boolean existsByPagamentoId(Long pagamentoId);

    Optional<Aula> findByIdAndPacienteAtivoTrue(Long id);

    /**
     * {@code SELECT} das listagens projetadas no {@link AulaResponseDTO}, sem o {@code WHERE}. A posição no pacote
     * (#275) é contada por subconsultas correlacionadas sobre as aulas do mesmo pagamento, em ordem de data e id: as
     * listagens já são limitadas pelo período ou pela página.
     */
    String PROJECAO_RESPOSTA =
            """
            SELECT new com.carlesso.pilatesapi.dto.AulaResponseDTO(
                    a.id,
                    paciente.id,
                    paciente.nome,
                    profissional.id,
                    profissional.nome,
                    a.pagamento.id,
                    a.data,
                    a.horario,
                    a.realizada,
                    a.feriado,
                    a.reservada,
                    sessao.id,
                    CASE WHEN evolucao.id IS NOT NULL THEN true ELSE false END,
                    a.statusConfirmacao,
                    a.desfechoAusencia,
                    a.confirmacaoObservacao,
                    a.confirmacaoPor,
                    a.confirmacaoEm,
                    a.reposicao,
                    paciente.telefone,
                    (SELECT COUNT(anterior) FROM Aula anterior
                     WHERE anterior.pagamento.id = a.pagamento.id
                       AND (anterior.data < a.data OR (anterior.data = a.data AND anterior.id <= a.id))),
                    (SELECT COUNT(doPacote) FROM Aula doPacote WHERE doPacote.pagamento.id = a.pagamento.id),
                    a.modalidade,
                    a.observacao,
                    pagamento.status)
            FROM Aula a
            JOIN a.paciente paciente
            JOIN a.pagamento pagamento
            LEFT JOIN a.profissional profissional
            LEFT JOIN SessaoPilates sessao ON sessao.aula = a
            LEFT JOIN EvolucaoSessao evolucao ON evolucao.sessao = sessao
            """;

    /**
     * Posição de cada aula no pacote do pagamento dela (#275), para as respostas montadas a partir da entidade. Mesma
     * conta do {@link #PROJECAO_RESPOSTA}.
     */
    @Query(
            """
            SELECT a.id AS aulaId,
                   (SELECT COUNT(anterior) FROM Aula anterior
                    WHERE anterior.pagamento.id = a.pagamento.id
                      AND (anterior.data < a.data OR (anterior.data = a.data AND anterior.id <= a.id))) AS numero,
                   (SELECT COUNT(doPacote) FROM Aula doPacote WHERE doPacote.pagamento.id = a.pagamento.id) AS total
            FROM Aula a
            WHERE a.id IN :ids
            """)
    List<PosicaoNoPacoteProjection> findPosicoesNoPacote(@Param("ids") Collection<Long> ids);

    interface PosicaoNoPacoteProjection {
        Long getAulaId();

        Long getNumero();

        Long getTotal();
    }

    /**
     * Ausências justificadas ainda não remarcadas (#275), de pacientes ativos, da mais antiga para a mais nova. Sai da
     * lista ao ser remarcada, quando volta a {@code PENDENTE} com {@code reposicao = true}.
     */
    @Query(
            PROJECAO_RESPOSTA
                    + """
            WHERE a.statusConfirmacao = com.carlesso.pilatesapi.entity.enums.StatusConfirmacao.NAO_VEM
              AND a.desfechoAusencia = com.carlesso.pilatesapi.entity.enums.DesfechoAusencia.REPOSICAO
              AND paciente.ativo = true
              AND (:pacienteId IS NULL OR paciente.id = :pacienteId)
            ORDER BY a.data, a.horario NULLS LAST, a.id
            """)
    List<AulaResponseDTO> findReposicoesPendentes(@Param("pacienteId") Long pacienteId);

    /**
     * Aulas ainda não realizadas de pacientes ativos no intervalo (datas inclusivas), candidatas à marcação de feriado
     * (#244). A aula de paciente inativo fica de fora: marcada, ela entraria como realizada nas séries que não filtram
     * paciente ativo e voltaria realizada numa reativação.
     */
    List<Aula> findByRealizadaFalseAndPacienteAtivoTrueAndDataBetween(LocalDate inicio, LocalDate fim);

    /** Aulas ainda não realizadas do paciente, para marcar as de feriado quando ele é reativado (#244). */
    List<Aula> findByPacienteIdAndRealizadaFalse(Long pacienteId);

    /** Aulas marcadas como feriado pelo bloqueio, para desfazer a marcação (#244). */
    List<Aula> findByBloqueioFeriadoId(Long bloqueioId);

    /**
     * Aulas do paciente, paginadas. Projeta no DTO pela mesma razão de {@link #findAgendaPorPeriodo}: carregar a
     * entidade arrastaria a cadeia EAGER {@code pagamento} → {@code plano} → {@code diasSemana}. A ordenação vem do
     * {@code Pageable}; a {@code countQuery} é explícita porque o Spring Data não deriva contagem de uma expressão
     * {@code new}.
     */
    @Query(
            value =
                    PROJECAO_RESPOSTA
                            + """
                    WHERE paciente.id = :pacienteId
                      AND paciente.ativo = true
                    """,
            countQuery =
                    """
                    SELECT COUNT(a)
                    FROM Aula a
                    WHERE a.paciente.id = :pacienteId
                      AND a.paciente.ativo = true
                    """)
    Page<AulaResponseDTO> findByPacienteId(@Param("pacienteId") Long pacienteId, Pageable pageable);

    @Query("SELECT a FROM Aula a WHERE a.pagamento.id = :pagamentoId AND a.paciente.ativo = true ORDER BY a.data")
    List<Aula> findByPagamentoIdOrderByData(@Param("pagamentoId") Long pagamentoId);

    /**
     * Todas as aulas do pagamento, inclusive de paciente inativo, em ordem de data: a correção de pagamento pago (#267)
     * mexe no registro financeiro, que não depende de o paciente estar ativo.
     */
    @Query("SELECT a FROM Aula a WHERE a.pagamento.id = :pagamentoId ORDER BY a.data, a.id")
    List<Aula> findTodasDoPagamento(@Param("pagamentoId") Long pagamentoId);

    /**
     * Agenda do estúdio: aulas do período, com os filtros opcionais aplicados no
     * banco.
     *
     * <p>Projeta direto no DTO em vez de devolver entidades porque carregar uma
     * {@code Aula} arrasta {@code pagamento} → {@code plano} → {@code diasSemana}
     * (a cadeia é toda EAGER) e a coleção de dias vira um select por plano — um
     * N+1 numa listagem que só precisa do id e do status do pagamento (#286), que
     * saem de um único join.
     *
     * <p>{@code sessaoId} e {@code temEvolucao} (#246) vêm de {@code LEFT JOIN}s com a sessão vinculada e a evolução
     * dela, ambas únicas por aula ({@code sessoes_pilates.aula_id} e {@code evolucoes_sessao.sessao_id} são UNIQUE):
     * as junções não multiplicam linhas e não geram uma consulta por aula.
     */
    @Query(
            PROJECAO_RESPOSTA
                    + """
            WHERE a.data BETWEEN :inicio AND :fim
              AND paciente.ativo = true
              AND (:profissionalId IS NULL OR profissional.id = :profissionalId)
              AND (:pacienteId IS NULL OR paciente.id = :pacienteId)
              AND (:realizada IS NULL OR a.realizada = :realizada)
            ORDER BY a.data, a.horario NULLS LAST, a.id
            """)
    List<AulaResponseDTO> findAgendaPorPeriodo(
            @Param("inicio") LocalDate inicio,
            @Param("fim") LocalDate fim,
            @Param("profissionalId") Long profissionalId,
            @Param("pacienteId") Long pacienteId,
            @Param("realizada") Boolean realizada);

    /**
     * Aulas do profissional que disputam o horário de uma aula: mesmo dia e início estritamente dentro da janela
     * {@code (de, ate)}. Os limites nulos abrem a janela naquele lado — é o caso de uma aula perto da meia-noite, em que
     * subtrair ou somar a duração daria a volta no relógio. A própria aula é excluída por {@code aulaId}, e aulas de
     * paciente inativo não ocupam vaga. O {@code cast} tipa o parâmetro no {@code IS NULL}: sem ele o PostgreSQL não
     * infere o tipo de um {@code LocalTime} nulo e recusa a consulta. A aula de quem avisou que não vem (#275) libera a
     * vaga para encaixe, com qualquer desfecho.
     */
    @Query(
            """
            SELECT COUNT(a)
            FROM Aula a
            WHERE a.profissional.id = :profissionalId
              AND a.data = :data
              AND a.horario IS NOT NULL
              AND (cast(:de as LocalTime) IS NULL OR a.horario > :de)
              AND (cast(:ate as LocalTime) IS NULL OR a.horario < :ate)
              AND a.id <> :aulaId
              AND a.paciente.ativo = true
              AND a.statusConfirmacao <> com.carlesso.pilatesapi.entity.enums.StatusConfirmacao.NAO_VEM
            """)
    long countConcorrentesDoProfissional(
            @Param("profissionalId") Long profissionalId,
            @Param("data") LocalDate data,
            @Param("de") LocalTime de,
            @Param("ate") LocalTime ate,
            @Param("aulaId") Long aulaId);

    @Query(
            """
            SELECT a.pagamento.id, COUNT(a)
            FROM Aula a
            WHERE a.pagamento.id IN :ids
              AND a.paciente.ativo = true
            GROUP BY a.pagamento.id
            """)
    List<Object[]> countGroupedByPagamentoId(@Param("ids") List<Long> ids);

    /**
     * Contadores das aulas de cada pagamento para o {@code PagamentoResponseDTO} (#243): quantas já foram realizadas
     * (inclui as de feriado e as reservadas) e quantas estão sem profissional — as ainda por realizar e as de feriado ou
     * reservadas, que geram repasse e por isso ainda aceitam a atribuição (#244, #263), e as de ausência (#275). Uma
     * consulta para a página toda.
     */
    @Query(
            """
            SELECT a.pagamento.id AS pagamentoId,
                   SUM(CASE WHEN a.realizada = true THEN 1 ELSE 0 END) AS realizadas,
                   SUM(CASE WHEN a.profissional IS NULL
                                 AND (a.realizada = false OR a.feriado = true OR a.reservada = true
                                      OR a.statusConfirmacao
                                         = com.carlesso.pilatesapi.entity.enums.StatusConfirmacao.NAO_VEM)
                            THEN 1 ELSE 0 END) AS semProfissional
            FROM Aula a
            WHERE a.pagamento.id IN :ids
            GROUP BY a.pagamento.id
            """)
    List<ContadoresAulasPagamentoProjection> contarPorPagamento(@Param("ids") Collection<Long> ids);

    interface ContadoresAulasPagamentoProjection {
        Long getPagamentoId();

        Long getRealizadas();

        Long getSemProfissional();
    }

    @Query(
            """
            SELECT a.id AS aulaId,
                   a.data AS data,
                   paciente.id AS pacienteId,
                   paciente.nome AS pacienteNome,
                   pagamento.id AS pagamentoId,
                   pagamento.valor AS valorPagamento,
                   a.valorBase AS valorBase,
                   a.reservada AS reservada,
                   COUNT(aulaPagamento.id) AS quantidadeAulasPagamento
            FROM Aula a
            JOIN a.paciente paciente
            JOIN a.pagamento pagamento
            JOIN Aula aulaPagamento ON aulaPagamento.pagamento = pagamento
                                  AND aulaPagamento.paciente.ativo = true
            WHERE a.profissional.id = :profissionalId
              AND a.realizada = true
              AND a.data BETWEEN :inicio AND :fim
              AND paciente.ativo = true
            GROUP BY a.id,
                     a.data,
                     paciente.id,
                     paciente.nome,
                     pagamento.id,
                     pagamento.valor,
                     a.valorBase,
                     a.reservada
            ORDER BY a.data
            """)
    List<ProfissionalPagamentoAulaProjection> findRelatorioPagamentoByProfissionalIdAndPeriodo(
            @Param("profissionalId") Long profissionalId,
            @Param("inicio") LocalDate inicio,
            @Param("fim") LocalDate fim);

    @Query(
            """
            SELECT a
            FROM Aula a
            WHERE a.profissional.id = :profissionalId
              AND a.realizada = true
              AND a.data BETWEEN :inicio AND :fim
              AND a.paciente.ativo = true
            ORDER BY a.data
            """)
    List<Aula> findByProfissionalIdAndRealizadaTrueAndDataBetweenOrderByData(
            @Param("profissionalId") Long profissionalId,
            @Param("inicio") LocalDate inicio,
            @Param("fim") LocalDate fim);

    @Query(
            """
            select count(a)
            from Aula a
            where a.realizada = :realizada
              and a.data between :inicio and :fim
              and a.paciente.ativo = true
            """)
    long countByRealizadaAndDataBetweenAndPacienteAtivoTrue(
            @Param("realizada") boolean realizada, @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /**
     * Aulas por mês de {@code data}, separando realizadas das não realizadas — o mesmo par do {@code AulasResumo}.
     *
     * <p>Sem o filtro de paciente ativo que o resumo aplica: numa série histórica ele faria a inativação de hoje
     * apagar aulas que de fato aconteceram meses atrás.
     */
    @Query(
            """
            select extract(year from a.data) as ano,
                   extract(month from a.data) as mes,
                   sum(case when a.realizada = true then 1 else 0 end) as realizadas,
                   sum(case when a.realizada = false then 1 else 0 end) as agendadas
            from Aula a
            where a.data between :inicio and :fim
            group by extract(year from a.data), extract(month from a.data)
            """)
    List<AulasMensalProjection> countPorMes(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /**
     * Aulas realizadas por profissional no período, do maior total para o menor. Profissional inativo entra se teve
     * aulas; aula sem profissional fica de fora (o join é interno). Sem filtro de paciente ativo, pela mesma razão de
     * {@link #countPorMes}.
     */
    @Query(
            """
            select new com.carlesso.pilatesapi.dto.AulasPorProfissionalDTO(profissional.id, profissional.nome, count(a))
            from Aula a
            join a.profissional profissional
            where a.realizada = true
              and a.data between :inicio and :fim
            group by profissional.id, profissional.nome
            order by count(a) desc, profissional.nome asc, profissional.id asc
            """)
    List<AulasPorProfissionalDTO> countRealizadasPorProfissional(
            @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    interface AulasMensalProjection {
        Integer getAno();

        Integer getMes();

        Long getRealizadas();

        Long getAgendadas();
    }

    interface ProfissionalPagamentoAulaProjection {
        Long getAulaId();

        LocalDate getData();

        Long getPacienteId();

        String getPacienteNome();

        Long getPagamentoId();

        BigDecimal getValorPagamento();

        /** Parte do valor do pagamento que a aula representa (#263); nula nas aulas anteriores à V57. */
        BigDecimal getValorBase();

        Boolean getReservada();

        Long getQuantidadeAulasPagamento();
    }

    /**
     * Profissional das próximas aulas não realizadas (a partir de {@code hoje}), por paciente, para o relatório de
     * pacientes (#230). Vem ordenado por paciente, data e horário: a primeira linha de cada paciente é a da próxima
     * aula com profissional definido.
     */
    @Query(
            """
            SELECT a.paciente.id AS pacienteId, p.id AS profissionalId, p.nome AS profissionalNome
            FROM Aula a JOIN a.profissional p
            WHERE a.realizada = false AND a.data >= :hoje
            ORDER BY a.paciente.id, a.data, a.horario
            """)
    List<ProximaAulaProfissionalProjection> findProfissionaisDasProximasAulas(@Param("hoje") LocalDate hoje);

    /**
     * Aulas no período (datas inclusivas), uma linha por aula, para o relatório de frequência (#233). Os filtros de
     * profissional e paciente são aplicados em memória pelo serviço: o período já limita o volume. A aula reservada
     * (#263) fica de fora: o paciente avisou a ausência, então ela não é presença nem falta.
     */
    @Query(
            """
            SELECT pa.id AS pacienteId, pa.nome AS pacienteNome, pa.ativo AS pacienteAtivo,
                   pr.id AS profissionalId, a.data AS data, a.realizada AS realizada
            FROM Aula a JOIN a.paciente pa LEFT JOIN a.profissional pr
            WHERE a.data BETWEEN :inicio AND :fim
              AND a.reservada = false
            """)
    List<AulaFrequenciaProjection> findParaFrequencia(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    interface AulaFrequenciaProjection {
        Long getPacienteId();

        String getPacienteNome();

        Boolean getPacienteAtivo();

        Long getProfissionalId();

        LocalDate getData();

        Boolean getRealizada();
    }

    /**
     * Aulas do período sem evolução registrada, para o relatório de aulas sem evolução (#234, #293): as realizadas e, de
     * paciente ativo, as não realizadas com data até {@code hoje} — quem chama descarta a de hoje cujo horário não
     * terminou. A aula com sessão vinculada (#246) usa o vínculo: sai do relatório só se a sessão dela tem evolução,
     * ainda que outra sessão do paciente no mesmo dia tenha. A aula sem vínculo — anterior à #246, ou que a V50 não
     * conseguiu vincular — cai para a correspondência por paciente + data, contra as sessões avulsas: uma sessão
     * vinculada a outra aula é dela. Vale só a evolução estruturada ({@code EvolucaoSessao}), não o campo legado
     * {@code sessoes_pilates.evolucao}. Inclui a realizada de paciente inativo e a aula sem profissional; exclui a de
     * feriado (#244), a reservada (#263) e a de quem avisou que não vem (#275), que não tiveram atendimento; ordena por
     * data, horário (sem horário por último) e paciente.
     */
    @Query(
            """
            SELECT a.id AS aulaId, a.data AS data, a.horario AS horario, a.realizada AS realizada,
                   pa.id AS pacienteId, pa.nome AS pacienteNome,
                   pr.id AS profissionalId, pr.nome AS profissionalNome
            FROM Aula a JOIN a.paciente pa LEFT JOIN a.profissional pr
            LEFT JOIN SessaoPilates vinculada ON vinculada.aula = a
            WHERE (a.realizada = true OR (pa.ativo = true AND a.data <= :hoje))
              AND a.feriado = false AND a.reservada = false
              AND a.statusConfirmacao <> com.carlesso.pilatesapi.entity.enums.StatusConfirmacao.NAO_VEM
              AND a.data BETWEEN :inicio AND :fim
              AND NOT EXISTS (
                  SELECT 1 FROM EvolucaoSessao e JOIN e.sessao s
                  WHERE (vinculada.id IS NOT NULL AND s.id = vinculada.id)
                     OR (vinculada.id IS NULL AND s.aula IS NULL AND s.paciente.id = pa.id AND s.data = a.data))
            ORDER BY a.data ASC, a.horario ASC NULLS LAST, pa.nome ASC, a.id ASC
            """)
    List<AulaSemEvolucaoProjection> findSemEvolucao(
            @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim, @Param("hoje") LocalDate hoje);

    /**
     * Aulas do período <b>com</b> evolução, por profissional: o complemento de {@link #findSemEvolucao}, com as mesmas
     * exclusões e a mesma correspondência aula ↔ sessão, para o percentual em dia (#293). Conta também a aula não
     * realizada que já tem evolução, até {@code hoje}.
     */
    @Query(
            """
            SELECT pr.id AS profissionalId, pr.nome AS profissionalNome, COUNT(a.id) AS quantidade
            FROM Aula a JOIN a.paciente pa LEFT JOIN a.profissional pr
            LEFT JOIN SessaoPilates vinculada ON vinculada.aula = a
            WHERE (a.realizada = true OR a.data <= :hoje)
              AND a.feriado = false AND a.reservada = false
              AND a.statusConfirmacao <> com.carlesso.pilatesapi.entity.enums.StatusConfirmacao.NAO_VEM
              AND a.data BETWEEN :inicio AND :fim
              AND EXISTS (
                  SELECT 1 FROM EvolucaoSessao e JOIN e.sessao s
                  WHERE (vinculada.id IS NOT NULL AND s.id = vinculada.id)
                     OR (vinculada.id IS NULL AND s.aula IS NULL AND s.paciente.id = pa.id AND s.data = a.data))
            GROUP BY pr.id, pr.nome
            """)
    List<AulasComEvolucaoProjection> contarComEvolucaoPorProfissional(
            @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim, @Param("hoje") LocalDate hoje);

    interface AulasComEvolucaoProjection {
        Long getProfissionalId();

        String getProfissionalNome();

        long getQuantidade();
    }
}
