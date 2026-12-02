package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carlesso.pilatesapi.dto.PagamentoCorrecaoRequestDTO;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Plano;
import com.carlesso.pilatesapi.entity.enums.FrequenciaSemanal;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.entity.enums.TipoCobranca;
import com.carlesso.pilatesapi.entity.enums.TipoPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.PagamentoCorrecaoRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.repository.SessaoPilatesRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class PagamentoCorrecaoServiceTest {

    @Mock
    PagamentoRepository pagamentoRepository;

    @Mock
    PagamentoCorrecaoRepository correcaoRepository;

    @Mock
    AulaRepository aulaRepository;

    @Mock
    SessaoPilatesRepository sessaoRepository;

    PagamentoCorrecaoService service;
    Plano plano;

    @BeforeEach
    void setUp() {
        service = new PagamentoCorrecaoService(
                pagamentoRepository, correcaoRepository, aulaRepository, sessaoRepository, Clock.systemDefaultZone());
        Paciente paciente = new Paciente();
        paciente.setNome("Ana");
        plano = new Plano();
        plano.setPaciente(paciente);
        plano.setTipo(TipoPagamento.MENSAL);
        plano.setValor(new BigDecimal("800.00"));
        plano.setFrequenciaSemanal(FrequenciaSemanal.UMA_VEZ);
        plano.setDiasSemana(List.of(DayOfWeek.WEDNESDAY));
    }

    @Test
    void pagamentoEmAberto_recusaComOrientacaoParaOAjusteDePacote() {
        Pagamento pendente = pagamento(1L, StatusPagamento.PENDENTE);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pendente));

        assertThatThrownBy(() -> service.corrigir(1L, pedido("700.00", null), "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("/pacote");
        verify(correcaoRepository, never()).save(any());
    }

    @Test
    void complemento_recusa() {
        Pagamento complemento = pagamento(1L, StatusPagamento.PAGO);
        complemento.setTipo(TipoCobranca.COMPLEMENTO);
        complemento.setAulasPacote(1);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(complemento));

        assertThatThrownBy(() -> service.corrigir(1L, pedido("10.00", null), "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("complementar");
    }

    @Test
    void aulasPacoteAcimaDoAtual_recusaComoEntradaInvalida() {
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(pagamento(1L, StatusPagamento.PAGO)));

        assertThatThrownBy(() -> service.corrigir(1L, pedido("800.00", 5), "admin@email.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("só reduz o pacote");
    }

    @Test
    void reducaoForaDaCobrancaMaisRecente_recusa() {
        Pagamento antigo = pagamento(1L, StatusPagamento.PAGO);
        Pagamento seguinte = pagamento(2L, StatusPagamento.PENDENTE);
        when(pagamentoRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(antigo));
        when(aulaRepository.findTodasDoPagamento(1L)).thenReturn(List.of());
        when(pagamentoRepository.findTopByPlanoAndTipoOrderByPeriodoFimDesc(plano, TipoCobranca.PACOTE))
                .thenReturn(Optional.of(seguinte));

        assertThatThrownBy(() -> service.corrigir(1L, pedido("600.00", 3), "admin@email.com"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("mais recente");
        verify(pagamentoRepository, never()).save(any());
    }

    @Test
    void pagamentoInexistente_404_eHistoricoDeInexistente_404() {
        when(pagamentoRepository.findByIdForUpdate(9L)).thenReturn(Optional.empty());
        when(pagamentoRepository.existsById(9L)).thenReturn(false);

        assertThatThrownBy(() -> service.corrigir(9L, pedido("800.00", null), "admin@email.com"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.listar(9L)).isInstanceOf(ResourceNotFoundException.class);
    }

    private PagamentoCorrecaoRequestDTO pedido(String valor, Integer aulas) {
        return new PagamentoCorrecaoRequestDTO(new BigDecimal(valor), aulas, "Correção");
    }

    private Pagamento pagamento(Long id, StatusPagamento status) {
        Pagamento pagamento = new Pagamento();
        ReflectionTestUtils.setField(pagamento, "id", id);
        pagamento.setPaciente(plano.getPaciente());
        pagamento.setPlano(plano);
        pagamento.setStatus(status);
        pagamento.setValor(new BigDecimal("800.00"));
        pagamento.setAulasPacote(4);
        pagamento.setPeriodoInicio(LocalDate.of(2026, 12, 2));
        pagamento.setPeriodoFim(LocalDate.of(2026, 12, 23));
        pagamento.setDataVencimento(LocalDate.of(2026, 12, 12));
        return pagamento;
    }
}
