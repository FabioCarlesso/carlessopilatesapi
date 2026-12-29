package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PagamentoRepository extends JpaRepository<Pagamento, Long>, JpaSpecificationExecutor<Pagamento> {

    /**
     * Listagem global paginada (issue #196). Paciente e plano são {@code @ManyToOne} EAGER: sem o grafo, cada linha da
     * página dispararia selects próprios para carregá-los. O grafo vale só para a consulta de conteúdo — a de
     * {@code count} da paginação não faz join.
     */
    @Override
    @EntityGraph(attributePaths = {"paciente", "plano"})
    Page<Pagamento> findAll(Specification<Pagamento> spec, Pageable pageable);

    /**
     * Pagamento com lock de escrita, para regras que decidem pelo status e gravam em seguida. Sem o lock, registrar um
     * contato de cobrança e confirmar o pagamento ao mesmo tempo leriam os dois {@code PENDENTE}, e o contato entraria
     * num pagamento que acabou de virar {@code PAGO}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Pagamento p where p.id = :id")
    Optional<Pagamento> findByIdForUpdate(@Param("id") Long id);

    List<Pagamento> findByPacienteId(Long pacienteId);

    Page<Pagamento> findByPacienteId(Long pacienteId, Pageable pageable);

    List<Pagamento> findByStatusAndDataVencimentoBefore(StatusPagamento status, LocalDate data);

    /** Só os pacotes: complementos (#263) do mesmo plano podem cair na mesma data (índice único parcial da V57). */
    boolean existsByPlanoAndPeriodoInicioAndTipo(Plano plano, LocalDate periodoInicio, TipoCobranca tipo);

    /**
     * Última cobrança do plano do {@code tipo} informado. A renovação e o ajuste de pacote usam {@code PACOTE}: o
     * complemento de uma aula convertida (#263) não é período do plano.
     */
    Optional<Pagamento> findTopByPlanoAndTipoOrderByPeriodoFimDesc(Plano plano, TipoCobranca tipo);

    /** Cobranças complementares das aulas informadas (#263): as aulas reservadas já convertidas. */
    List<Pagamento> findByAulaComplementoIdIn(Collection<Long> aulaIds);

    /** Ids, entre as {@code aulas}, das convertidas de reservada, que têm cobrança complementar (#263). */
    default Set<Long> idsConvertidas(List<Aula> aulas) {
        if (aulas.isEmpty()) {
            return Set.of();
        }
        return findByAulaComplementoIdIn(aulas.stream().map(Aula::getId).toList()).stream()
                .map(complemento -> complemento.getAulaComplemento().getId())
                .collect(Collectors.toSet());
    }

    /**
     * Fim do último período cobrado do paciente em <b>outros</b> planos (#266), em qualquer status: na troca de plano,
     * o mês já cobrado no plano antigo não pode ser cobrado de novo no novo. Nulo sem cobrança em outro plano.
     */
    @Query(
            """
            select max(p.periodoFim)
            from Pagamento p
            where p.paciente.id = :pacienteId
              and p.plano.id <> :planoId
              and p.tipo = com.carlesso.pilatesapi.entity.enums.TipoCobranca.PACOTE
            """)
    LocalDate findFimDoUltimoPeriodoEmOutrosPlanos(
            @Param("pacienteId") Long pacienteId, @Param("planoId") Long planoId);

    @Query(
            """
            select p
            from Pagamento p
            join fetch p.paciente paciente
            join fetch p.plano
            left join fetch paciente.tomador
            where p.status = :status
              and p.dataPagamento between :inicio and :fim
            order by paciente.nome asc, p.dataPagamento asc, p.id asc
            """)
    List<Pagamento> findPagamentosConfirmadosParaRelatorioNfse(
            @Param("status") StatusPagamento status, @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    long countByStatus(StatusPagamento status);

    @Query(
            """
            select coalesce(sum(p.valor), 0)
            from Pagamento p
            where p.status = :status
              and p.dataPagamento between :inicio and :fim
            """)
    java.math.BigDecimal sumValorByStatusAndDataPagamentoBetween(
            @Param("status") StatusPagamento status, @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /** Receita confirmada por mês de {@code dataPagamento}: mesmo critério do {@code receitaMesAtual} do resumo. */
    @Query(
            """
            select extract(year from p.dataPagamento) as ano,
                   extract(month from p.dataPagamento) as mes,
                   coalesce(sum(p.valor), 0) as total
            from Pagamento p
            where p.status = :status
              and p.dataPagamento between :inicio and :fim
            group by extract(year from p.dataPagamento), extract(month from p.dataPagamento)
            """)
    List<ReceitaMensalProjection> sumValorPorMes(
            @Param("status") StatusPagamento status, @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /**
     * Quantidade e soma dos pagamentos {@code PAGO} com {@code dataPagamento} no período: a receita do relatório
     * financeiro (#108), no mesmo critério de caixa do dashboard e sem filtro de paciente ativo.
     */
    @Query(
            """
            select count(p) as quantidade, coalesce(sum(p.valor), 0) as total
            from Pagamento p
            where p.status = com.carlesso.pilatesapi.entity.enums.StatusPagamento.PAGO
              and p.dataPagamento between :inicio and :fim
            """)
    TotalPagamentosProjection totalizarRecebidos(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /**
     * Quantidade e soma dos pagamentos em aberto ({@code PENDENTE} ou {@code VENCIDO}) com {@code dataVencimento} no
     * período e anterior a {@code hoje}: a inadimplência do relatório financeiro (#108). O {@code PENDENTE} já vencido
     * entra porque o scheduler que o marca como {@code VENCIDO} só roda com a aplicação acordada.
     */
    @Query(
            """
            select count(p) as quantidade, coalesce(sum(p.valor), 0) as total
            from Pagamento p
            where p.status in (com.carlesso.pilatesapi.entity.enums.StatusPagamento.PENDENTE,
                               com.carlesso.pilatesapi.entity.enums.StatusPagamento.VENCIDO)
              and p.dataVencimento between :inicio and :fim
              and p.dataVencimento < :hoje
            """)
    TotalPagamentosProjection totalizarVencidos(
            @Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim, @Param("hoje") LocalDate hoje);

    /**
     * Pagamentos {@code PAGO} com {@code dataPagamento} no período, com paciente e plano: as linhas do relatório de
     * recebimentos (#231). Mesmo critério de {@link #totalizarRecebidos}, para que o total bata com a receita do
     * relatório financeiro. Sem filtro de paciente ativo.
     */
    @Query(
            """
            select p
            from Pagamento p
            join fetch p.paciente paciente
            join fetch p.plano
            where p.status = com.carlesso.pilatesapi.entity.enums.StatusPagamento.PAGO
              and p.dataPagamento between :inicio and :fim
            order by p.dataPagamento asc, paciente.nome asc, p.id asc
            """)
    List<Pagamento> findRecebidosNoPeriodo(@Param("inicio") LocalDate inicio, @Param("fim") LocalDate fim);

    /**
     * Cobrança de pacote que vai mais longe de cada paciente ativo, em qualquer plano e status: a cobertura do relatório
     * de planos sem cobrança (#292). Contar os outros planos evita apontar quem só trocou de plano no meio do período
     * (#266); em aberto também conta, porque já foi lançada. Uma linha por paciente; no empate, a de maior id.
     */
    @Query(
            """
            select p.id as pagamentoId, p.paciente.id as pacienteId, p.periodoFim as periodoFim,
                   p.aulasPacote as aulasPacote
            from Pagamento p
            where p.paciente.ativo = true
              and p.tipo = com.carlesso.pilatesapi.entity.enums.TipoCobranca.PACOTE
              and not exists (
                  select 1 from Pagamento o
                  where o.paciente.id = p.paciente.id
                    and o.tipo = com.carlesso.pilatesapi.entity.enums.TipoCobranca.PACOTE
                    and (o.periodoFim > p.periodoFim or (o.periodoFim = p.periodoFim and o.id > p.id)))
            """)
    List<CoberturaPacienteProjection> findCoberturaDosPacientesAtivos();

    interface CoberturaPacienteProjection {
        Long getPagamentoId();

        Long getPacienteId();

        LocalDate getPeriodoFim();

        Integer getAulasPacote();
    }

    interface TotalPagamentosProjection {
        long getQuantidade();

        java.math.BigDecimal getTotal();
    }

    interface ReceitaMensalProjection {
        Integer getAno();

        Integer getMes();

        java.math.BigDecimal getTotal();
    }
}
