package com.carlesso.pilatesapi.repository;

import com.carlesso.pilatesapi.entity.PagamentoCorrecao;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PagamentoCorrecaoRepository extends JpaRepository<PagamentoCorrecao, Long> {

    /** Histórico do pagamento, da correção mais recente para a mais antiga; o {@code id} desempata. */
    List<PagamentoCorrecao> findByPagamentoIdOrderByRegistradoEmDescIdDesc(Long pagamentoId);

    /** Pagamentos da lista que têm correção registrada: o {@code corrigido} da resposta, numa consulta só. */
    @Query("select distinct c.pagamento.id from PagamentoCorrecao c where c.pagamento.id in :pagamentoIds")
    List<Long> findPagamentoIdsCorrigidos(@Param("pagamentoIds") Collection<Long> pagamentoIds);
}
