package com.carlesso.pilatesapi.service;

import com.carlesso.pilatesapi.dto.RelatorioNfseResponseDTO;
import com.carlesso.pilatesapi.entity.Paciente;
import com.carlesso.pilatesapi.entity.Pagamento;
import com.carlesso.pilatesapi.entity.Tomador;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.exception.BusinessException;
import com.carlesso.pilatesapi.repository.NotaFiscalEmitidaRepository;
import com.carlesso.pilatesapi.repository.PagamentoRepository;
import com.carlesso.pilatesapi.util.CompetenciaUtils;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RelatorioNfseService {

    private final PagamentoRepository pagamentoRepository;
    private final NotaFiscalEmitidaRepository notaFiscalEmitidaRepository;
    private final ConfiguracaoFiscalService configuracaoFiscalService;

    public RelatorioNfseService(
            PagamentoRepository pagamentoRepository,
            NotaFiscalEmitidaRepository notaFiscalEmitidaRepository,
            ConfiguracaoFiscalService configuracaoFiscalService) {
        this.pagamentoRepository = pagamentoRepository;
        this.notaFiscalEmitidaRepository = notaFiscalEmitidaRepository;
        this.configuracaoFiscalService = configuracaoFiscalService;
    }

    static final String PENDENCIA_SEM_CPF = "Paciente deseja CPF/CNPJ na nota, mas o CPF não está cadastrado";

    /**
     * Pagamentos confirmados na competência, de pacientes ativos ou não (o dinheiro entrou e a nota é devida).
     * CPF/CNPJ só sai para quem pediu CPF na nota: o do tomador vinculado, se houver, senão o do paciente; quem
     * pediu e não tem CPF nem tomador vira {@code pendencia} no item, em vez de derrubar o relatório inteiro (#229).
     * Um tomador com vários pacientes aparece em várias linhas, uma por pagamento; {@code tomadorId} filtra as
     * notas dele.
     */
    @Transactional(readOnly = true)
    public List<RelatorioNfseResponseDTO> gerar(
            String competencia, Boolean notaAnteriorEmitida, Boolean cpfNaNota, Long tomadorId) {
        YearMonth periodo = CompetenciaUtils.parse(competencia);
        LocalDate inicio = periodo.atDay(1);
        LocalDate fim = periodo.atEndOfMonth();
        List<Pagamento> pagamentos =
                pagamentoRepository.findPagamentosConfirmadosParaRelatorioNfse(StatusPagamento.PAGO, inicio, fim);
        Set<Long> pacientesComNotaAnterior = buscarPacientesComNotaEmitidaAntes(pagamentos, inicio);

        String descricaoServico = configuracaoFiscalService.descricaoServico(competencia);

        return pagamentos.stream()
                .map(pagamento -> montarItem(pagamento, competencia, descricaoServico, pacientesComNotaAnterior))
                .filter(item ->
                        notaAnteriorEmitida == null || Objects.equals(item.notaAnteriorEmitida(), notaAnteriorEmitida))
                .filter(item -> cpfNaNota == null || item.cpfNaNota() == cpfNaNota)
                .filter(item -> tomadorId == null || tomadorId.equals(item.tomadorId()))
                .toList();
    }

    private Set<Long> buscarPacientesComNotaEmitidaAntes(List<Pagamento> pagamentos, LocalDate inicioCompetencia) {
        List<Long> pacienteIds = pagamentos.stream()
                .map(pagamento -> pagamento.getPaciente().getId())
                .distinct()
                .toList();

        if (pacienteIds.isEmpty()) {
            return Set.of();
        }

        return notaFiscalEmitidaRepository.findPacienteIdsComNotaEmitidaAntes(pacienteIds, inicioCompetencia).stream()
                .collect(Collectors.toSet());
    }

    private RelatorioNfseResponseDTO montarItem(
            Pagamento pagamento, String competencia, String descricaoServico, Set<Long> pacientesComNotaAnterior) {
        Paciente paciente = pagamento.getPaciente();
        validarDadosParaEmissao(pagamento, paciente);

        String nome = paciente.getNome();
        String cpfCnpj = null;
        String pendencia = null;
        Tomador tomador = paciente.isCpfNaNota() ? paciente.getTomador() : null;
        if (tomador != null) {
            nome = tomador.getNome();
            cpfCnpj = tomador.getCpfCnpj();
        } else if (paciente.isCpfNaNota()) {
            if (paciente.getCpf() != null && !paciente.getCpf().isBlank()) {
                cpfCnpj = paciente.getCpf();
            } else {
                pendencia = PENDENCIA_SEM_CPF;
            }
        }

        return new RelatorioNfseResponseDTO(
                nome,
                cpfCnpj,
                pagamento.getValor(),
                competencia,
                descricaoServico,
                pacientesComNotaAnterior.contains(paciente.getId()),
                pagamento.getDataPagamento(),
                "",
                paciente.getId(),
                paciente.isCpfNaNota(),
                pendencia,
                paciente.getNome(),
                tomador == null ? null : tomador.getId());
    }

    private void validarDadosParaEmissao(Pagamento pagamento, Paciente paciente) {
        if (paciente.getNome() == null || paciente.getNome().isBlank()) {
            throw new BusinessException("Nome do paciente deve estar preenchido para emissão da NFSE");
        }
        if (pagamento.getValor() == null || pagamento.getValor().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("ValorPago deve ser maior que zero para emissão da NFSE");
        }
        if (pagamento.getDataPagamento() == null) {
            throw new BusinessException("DataPagamento deve estar preenchida para emissão da NFSE");
        }
    }
}
