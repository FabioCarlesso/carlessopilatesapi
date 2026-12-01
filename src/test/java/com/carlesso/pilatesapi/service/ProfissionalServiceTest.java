package com.carlesso.pilatesapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.carlesso.pilatesapi.dto.ProfissionalRequestDTO;
import com.carlesso.pilatesapi.dto.ProfissionalResponseDTO;
import com.carlesso.pilatesapi.dto.ProfissionalUpdateDTO;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.TipoContrato;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.exception.ConflictException;
import com.carlesso.pilatesapi.exception.ResourceNotFoundException;
import com.carlesso.pilatesapi.repository.AulaRepository;
import com.carlesso.pilatesapi.repository.AulaRepository.ProfissionalPagamentoAulaProjection;
import com.carlesso.pilatesapi.repository.ProfissionalRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;

@ExtendWith(MockitoExtension.class)
class ProfissionalServiceTest {

    @Mock
    private ProfissionalRepository repository;

    @Mock
    private AulaRepository aulaRepository;

    @InjectMocks
    private ProfissionalService service;

    private Profissional profissional() {
        Profissional p = new Profissional();
        p.setId(1L);
        p.setNome("Paula Mendes");
        p.setEmail("paula@email.com");
        p.setCpf("12345678900");
        p.setTelefone("11999999999");
        p.setTipoContrato(TipoContrato.PJ);
        p.setPercentualPagamentoAula(new BigDecimal("45.00"));
        p.setDataInicio(LocalDate.of(2024, 1, 15));
        p.setNumeroRegistro("350544-F");
        return p;
    }

    private ProfissionalRequestDTO requestDTO(String numeroRegistro) {
        return new ProfissionalRequestDTO(
                "Paula Mendes",
                "paula@email.com",
                "12345678900",
                "11999999999",
                TipoContrato.PJ,
                new BigDecimal("45.00"),
                LocalDate.of(2024, 1, 15),
                numeroRegistro);
    }

    @Test
    void cadastrar_deveRetornarProfissionalCriado() {
        var dto = requestDTO("350544-F");
        when(repository.existsByEmail(dto.email())).thenReturn(false);
        when(repository.existsByCpf(dto.cpf())).thenReturn(false);
        when(repository.save(any(Profissional.class))).thenReturn(profissional());

        ProfissionalResponseDTO response = service.cadastrar(dto);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.percentualPagamentoAula()).isEqualByComparingTo("45.00");
        assertThat(response.numeroRegistro()).isEqualTo("350544-F");
        verify(repository).save(any(Profissional.class));
    }

    @Test
    void cadastrar_comNumeroRegistroEmBranco_deveRecusarComCrefitoObrigatorio() {
        var dto = requestDTO("   ");
        when(repository.existsByEmail(dto.email())).thenReturn(false);
        when(repository.existsByCpf(dto.cpf())).thenReturn(false);

        assertThatThrownBy(() -> service.cadastrar(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Número de registro no CREFITO é obrigatório");
        verify(repository, never()).save(any(Profissional.class));
    }

    @Test
    void cadastrar_semNumeroRegistro_deveRecusarComCrefitoObrigatorio() {
        var dto = requestDTO(null);
        when(repository.existsByEmail(dto.email())).thenReturn(false);
        when(repository.existsByCpf(dto.cpf())).thenReturn(false);

        assertThatThrownBy(() -> service.cadastrar(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Número de registro no CREFITO é obrigatório");
        verify(repository, never()).save(any(Profissional.class));
    }

    @Test
    void cadastrar_deveGravarNumeroRegistroSemEspacos() {
        var dto = requestDTO("  350544-F ");
        when(repository.existsByEmail(dto.email())).thenReturn(false);
        when(repository.existsByCpf(dto.cpf())).thenReturn(false);
        when(repository.save(any(Profissional.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.cadastrar(dto).numeroRegistro()).isEqualTo("350544-F");
    }

    @Test
    void cadastrar_emailDuplicado_deveLancarConflito() {
        var dto = requestDTO("350544-F");
        when(repository.existsByEmail(dto.email())).thenReturn(true);

        assertThatThrownBy(() -> service.cadastrar(dto))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("paula@email.com");
    }

    @Test
    void cadastrar_cpfDuplicado_deveLancarConflito() {
        var dto = requestDTO("350544-F");
        when(repository.existsByEmail(dto.email())).thenReturn(false);
        when(repository.existsByCpf(dto.cpf())).thenReturn(true);

        assertThatThrownBy(() -> service.cadastrar(dto))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("12345678900");
    }

    @Test
    void listar_semFiltros_delegaAoRepository() {
        var pageable = PageRequest.of(0, 10);
        when(repository.findAll(org.mockito.ArgumentMatchers.<Specification<Profissional>>any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(profissional())));

        var resultado = service.listar(null, null, null, null, null, pageable);

        assertThat(resultado.getTotalElements()).isEqualTo(1);
    }

    @Test
    void listar_comFiltros_deveConsultarRepositoryComSpecification() {
        var pageable = PageRequest.of(0, 10);
        when(repository.findAll(org.mockito.ArgumentMatchers.<Specification<Profissional>>any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(profissional()), pageable, 1));

        var resultado = service.listar("paula", "email.com", TipoContrato.PJ, new BigDecimal("45.00"), false, pageable);

        assertThat(resultado.getTotalElements()).isEqualTo(1);
        assertThat(resultado.getContent().get(0).tipoContrato()).isEqualTo(TipoContrato.PJ);
        verify(repository).findAll(org.mockito.ArgumentMatchers.<Specification<Profissional>>any(), eq(pageable));
    }

    @Test
    void atualizar_deveAtualizarCamposInformados() {
        when(repository.findById(1L)).thenReturn(Optional.of(profissional()));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = service.atualizar(
                1L,
                new ProfissionalUpdateDTO("Novo Nome", null, null, null, new BigDecimal("50.00"), null, null, null));

        assertThat(response.nome()).isEqualTo("Novo Nome");
        assertThat(response.percentualPagamentoAula()).isEqualByComparingTo("50.00");
        assertThat(response.numeroRegistro()).isEqualTo("350544-F");
    }

    @Test
    void atualizar_deveAtualizarNumeroRegistro() {
        when(repository.findById(1L)).thenReturn(Optional.of(profissional()));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        var response =
                service.atualizar(1L, new ProfissionalUpdateDTO(null, null, null, null, null, null, "123456-TO", null));

        assertThat(response.numeroRegistro()).isEqualTo("123456-TO");
    }

    @Test
    void atualizar_ativoComNumeroRegistroEmBranco_deveRecusar() {
        when(repository.findById(1L)).thenReturn(Optional.of(profissional()));

        assertThatThrownBy(() -> service.atualizar(
                        1L, new ProfissionalUpdateDTO(null, null, null, null, null, null, "  ", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Número de registro no CREFITO é obrigatório");
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void atualizar_ativoSemNumeroNoCadastroENoCorpo_deveRecusar() {
        Profissional semRegistro = profissional();
        semRegistro.setNumeroRegistro(null);
        when(repository.findById(1L)).thenReturn(Optional.of(semRegistro));

        assertThatThrownBy(() -> service.atualizar(
                        1L, new ProfissionalUpdateDTO("Novo Nome", null, null, null, null, null, null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Número de registro no CREFITO é obrigatório");
    }

    @Test
    void atualizar_ativoSemNumeroNoCadastro_aceitaQuandoOCorpoTrazONumero() {
        Profissional semRegistro = profissional();
        semRegistro.setNumeroRegistro(null);
        when(repository.findById(1L)).thenReturn(Optional.of(semRegistro));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        var response =
                service.atualizar(1L, new ProfissionalUpdateDTO(null, null, null, null, null, null, "123456-F", null));

        assertThat(response.numeroRegistro()).isEqualTo("123456-F");
    }

    @Test
    void atualizar_inativoComNumeroRegistroEmBranco_deveLimparOCampo() {
        Profissional inativo = profissional();
        inativo.setAtivo(false);
        when(repository.findById(1L)).thenReturn(Optional.of(inativo));
        when(repository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        var response = service.atualizar(1L, new ProfissionalUpdateDTO(null, null, null, null, null, null, "  ", null));

        assertThat(response.numeroRegistro()).isNull();
    }

    @Test
    void buscarPorId_quandoNaoExiste_deveLancarEntityNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorId(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void ativar_deveDefinirAtivoComoTrue() {
        Profissional p = profissional();
        p.setAtivo(false);
        when(repository.findById(1L)).thenReturn(Optional.of(p));

        service.ativar(1L);

        assertThat(p.isAtivo()).isTrue();
    }

    @Test
    void ativar_semNumeroRegistro_deveRecusarComRegraDeNegocio() {
        Profissional p = profissional();
        p.setAtivo(false);
        p.setNumeroRegistro(null);
        when(repository.findById(1L)).thenReturn(Optional.of(p));

        assertThatThrownBy(() -> service.ativar(1L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Número de registro no CREFITO é obrigatório");
        assertThat(p.isAtivo()).isFalse();
    }

    @Test
    void ativar_quandoNaoExiste_deveLancarEntityNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.ativar(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void inativar_deveDefinirAtivoComoFalse() {
        Profissional p = profissional();
        when(repository.findById(1L)).thenReturn(Optional.of(p));

        service.inativar(1L);

        assertThat(p.isAtivo()).isFalse();
    }

    @Test
    void inativar_quandoNaoExiste_deveLancarEntityNotFound() {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.inativar(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void gerarRelatorioPagamento_deveSomarAulasRealizadasNoPeriodo() {
        Profissional profissional = profissional();
        var aula = aulaRelatorio(10L, LocalDate.of(2025, 2, 3), 5L);
        var outraAula = aulaRelatorio(11L, LocalDate.of(2025, 2, 5), 5L);

        when(repository.findById(1L)).thenReturn(Optional.of(profissional));
        when(aulaRepository.findRelatorioPagamentoByProfissionalIdAndPeriodo(
                        1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(List.of(aula, outraAula));

        var relatorio = service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28));

        assertThat(relatorio.profissional().id()).isEqualTo(1L);
        assertThat(relatorio.profissional().nome()).isEqualTo("Paula Mendes");
        assertThat(relatorio.profissional().numeroRegistro()).isEqualTo("350544-F");
        assertThat(relatorio.periodo().inicio()).isEqualTo(LocalDate.of(2025, 2, 1));
        assertThat(relatorio.periodo().fim()).isEqualTo(LocalDate.of(2025, 2, 28));
        assertThat(relatorio.resumo().totalAulas()).isEqualTo(2);
        assertThat(relatorio.resumo().totalProfissional()).isEqualByComparingTo("22.50");
        assertThat(relatorio.aulas().getFirst().valorBaseAula()).isEqualByComparingTo("25.00");
        assertThat(relatorio.aulas().getFirst().valorProfissional()).isEqualByComparingTo("11.25");
        assertThat(relatorio.geradoEm()).isNotNull();
        verify(aulaRepository)
                .findRelatorioPagamentoByProfissionalIdAndPeriodo(
                        1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28));
        verify(aulaRepository, never()).countGroupedByPagamentoId(any());
    }

    @Test
    void gerarRelatorioPagamento_aulaComValorBase_usaOValorDaAulaEmVezDoRateioIgual() {
        // Cobrança mista da #263: R$ 355 em 5 aulas normais (R$ 50) e 3 reservadas (R$ 35). O rateio igual daria
        // R$ 355 ÷ 8 = R$ 44,375 para todas.
        Profissional profissional = profissional();
        var normal = aulaRelatorio(10L, LocalDate.of(2025, 2, 3), 5L, new BigDecimal("50.00"));
        var reservada = aulaRelatorio(11L, LocalDate.of(2025, 2, 5), 5L, new BigDecimal("35.00"));
        when(repository.findById(1L)).thenReturn(Optional.of(profissional));
        when(aulaRepository.findRelatorioPagamentoByProfissionalIdAndPeriodo(
                        1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(List.of(normal, reservada));

        var relatorio = service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28));

        assertThat(relatorio.aulas().get(0).valorBaseAula()).isEqualByComparingTo("50.00");
        assertThat(relatorio.aulas().get(0).valorProfissional()).isEqualByComparingTo("22.50");
        assertThat(relatorio.aulas().get(1).valorBaseAula()).isEqualByComparingTo("35.00");
        assertThat(relatorio.aulas().get(1).valorProfissional()).isEqualByComparingTo("15.75");
    }

    @Test
    void gerarRelatorioPagamento_deveAgruparPagamentosUnicos() {
        Profissional profissional = profissional();
        var aulaPagamentoA1 = aulaRelatorio(10L, LocalDate.of(2025, 2, 3), 5L);
        var aulaPagamentoA2 = aulaRelatorio(11L, LocalDate.of(2025, 2, 5), 5L);
        var aulaPagamentoB = aulaRelatorio(12L, LocalDate.of(2025, 2, 7), 6L);

        when(repository.findById(1L)).thenReturn(Optional.of(profissional));
        when(aulaRepository.findRelatorioPagamentoByProfissionalIdAndPeriodo(
                        1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28)))
                .thenReturn(List.of(aulaPagamentoA1, aulaPagamentoA2, aulaPagamentoB));

        var relatorio = service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 2, 1), LocalDate.of(2025, 2, 28));

        assertThat(relatorio.pagamentos()).hasSize(2);
        assertThat(relatorio.pagamentos().get(0).pagamentoId()).isEqualTo(5L);
        assertThat(relatorio.pagamentos().get(0).quantidadeAulasNoPeriodo()).isEqualTo(2);
        assertThat(relatorio.pagamentos().get(0).totalProfissional()).isEqualByComparingTo("22.50");
        assertThat(relatorio.pagamentos().get(1).pagamentoId()).isEqualTo(6L);
        assertThat(relatorio.pagamentos().get(1).quantidadeAulasNoPeriodo()).isEqualTo(1);
        assertThat(relatorio.resumo().quantidadePagamentos()).isEqualTo(2);
        assertThat(relatorio.resumo().totalPagamentosBruto()).isEqualByComparingTo("400.00");
    }

    @Test
    void gerarRelatorioPagamento_periodoInvalido_deveLancarBadRequest() {
        assertThatThrownBy(
                        () -> service.gerarRelatorioPagamento(1L, LocalDate.of(2025, 3, 1), LocalDate.of(2025, 2, 28)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("não pode ser maior");
    }

    @Test
    void gerarRelatorioPagamento_periodoMaiorQueLimite_deveLancarBadRequest() {
        assertThatThrownBy(
                        () -> service.gerarRelatorioPagamento(1L, LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("366 dias");
    }

    private ProfissionalPagamentoAulaProjection aulaRelatorio(Long aulaId, LocalDate data, Long pagamentoId) {
        return aulaRelatorio(aulaId, data, pagamentoId, null);
    }

    private ProfissionalPagamentoAulaProjection aulaRelatorio(
            Long aulaId, LocalDate data, Long pagamentoId, BigDecimal valorBase) {
        return new ProfissionalPagamentoAulaProjection() {
            @Override
            public BigDecimal getValorBase() {
                return valorBase;
            }

            @Override
            public Boolean getReservada() {
                return valorBase != null;
            }

            @Override
            public Long getAulaId() {
                return aulaId;
            }

            @Override
            public LocalDate getData() {
                return data;
            }

            @Override
            public Long getPacienteId() {
                return 2L;
            }

            @Override
            public String getPacienteNome() {
                return "Ana";
            }

            @Override
            public Long getPagamentoId() {
                return pagamentoId;
            }

            @Override
            public BigDecimal getValorPagamento() {
                return new BigDecimal("200.00");
            }

            @Override
            public Long getQuantidadeAulasPagamento() {
                return 8L;
            }
        };
    }
}
