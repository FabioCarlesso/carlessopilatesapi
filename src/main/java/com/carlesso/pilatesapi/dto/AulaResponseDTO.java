package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Aula;
import com.carlesso.pilatesapi.entity.Profissional;
import com.carlesso.pilatesapi.entity.enums.DesfechoAusencia;
import com.carlesso.pilatesapi.entity.enums.ModalidadeAula;
import com.carlesso.pilatesapi.entity.enums.StatusConfirmacao;
import com.carlesso.pilatesapi.entity.enums.StatusPagamento;
import com.carlesso.pilatesapi.security.SomenteCobrancaSerializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import tools.jackson.databind.annotation.JsonSerialize;

public record AulaResponseDTO(
        Long id,
        Long pacienteId,
        String pacienteNome,
        Long profissionalId,
        String profissionalNome,
        Long pagamentoId,
        LocalDate data,
        LocalTime horario,
        boolean realizada,
        boolean feriado,
        @Schema(
                        description =
                                "Aula do período de ausência, com o horário reservado (#263): ocupa a vaga, consome o"
                                        + " pacote e gera repasse, sem atendimento; pode ser convertida em aula normal")
                boolean reservada,
        @Schema(description = "Sessão do atendimento vinculada à aula (#246); nulo enquanto não houver atendimento")
                Long sessaoId,
        @Schema(description = "A sessão vinculada já tem evolução registrada (#246); `false` sem sessão vinculada")
                boolean temEvolucao,
        @Schema(description = "Confirmação da aula pela recepção (#275)") StatusConfirmacao statusConfirmacao,
        @Schema(description = "Desfecho da ausência; preenchido só com `statusConfirmacao = NAO_VEM` (#275)")
                DesfechoAusencia desfechoAusencia,
        String confirmacaoObservacao,
        @Schema(description = "E-mail de quem marcou a confirmação ou a ausência") String confirmacaoPor,
        LocalDateTime confirmacaoEm,
        @Schema(description = "A aula é a reposição de uma ausência justificada, já remarcada (#275)")
                boolean reposicao,
        @Schema(description = "Telefone do paciente, para o contato da confirmação (#275)") String pacienteTelefone,
        @Schema(
                        description = "Posição da aula entre as aulas do mesmo pagamento, em ordem de data (o \"1\" de"
                                + " \"1/4\"); calculada, muda se uma aula for remarcada para depois de outra")
                Long numeroNoPacote,
        @Schema(description = "Quantas aulas o pagamento da aula tem (o \"4\" de \"1/4\")") Long aulasPacote,
        @Schema(description = "Onde a aula acontece (#276)") ModalidadeAula modalidade,
        @Schema(description = "Observação curta da agenda (#276)") String observacao,
        @Schema(
                        description =
                                "Situação gravada do pagamento da aula (#286); nula para quem não acessa cobranças"
                                        + " (`PROFISSIONAL` sem outro papel)",
                        nullable = true)
                @JsonSerialize(using = SomenteCobrancaSerializer.class)
                StatusPagamento statusPagamento) {

    /**
     * Monta a resposta a partir da entidade. O vínculo com a sessão vem à parte porque fica do lado da sessão
     * ({@code sessoes_pilates.aula_id}): mapeá-lo na aula como {@code OneToOne} inverso faria o Hibernate buscar a
     * sessão a cada aula carregada, já que o lado inverso não é LAZY sem instrumentação de bytecode. A posição no
     * pacote também vem à parte, contada no banco para o lote.
     */
    public static AulaResponseDTO from(
            Aula aula, Long sessaoId, boolean temEvolucao, Long numeroNoPacote, Long aulasPacote) {
        Profissional profissional = aula.getProfissional();
        return new AulaResponseDTO(
                aula.getId(),
                aula.getPaciente().getId(),
                aula.getPaciente().getNome(),
                profissional != null ? profissional.getId() : null,
                profissional != null ? profissional.getNome() : null,
                aula.getPagamento().getId(),
                aula.getData(),
                aula.getHorario(),
                aula.isRealizada(),
                aula.isFeriado(),
                aula.isReservada(),
                sessaoId,
                temEvolucao,
                aula.getStatusConfirmacao(),
                aula.getDesfechoAusencia(),
                aula.getConfirmacaoObservacao(),
                aula.getConfirmacaoPor(),
                aula.getConfirmacaoEm(),
                aula.isReposicao(),
                aula.getPaciente().getTelefone(),
                numeroNoPacote,
                aulasPacote,
                aula.getModalidade(),
                aula.getObservacao(),
                aula.getPagamento().getStatus());
    }

    /** Aula sem confirmação registrada nem detalhes: o formato anterior à #275. */
    public AulaResponseDTO(
            Long id,
            Long pacienteId,
            String pacienteNome,
            Long profissionalId,
            String profissionalNome,
            Long pagamentoId,
            LocalDate data,
            LocalTime horario,
            boolean realizada,
            boolean feriado,
            boolean reservada,
            Long sessaoId,
            boolean temEvolucao) {
        this(
                id,
                pacienteId,
                pacienteNome,
                profissionalId,
                profissionalNome,
                pagamentoId,
                data,
                horario,
                realizada,
                feriado,
                reservada,
                sessaoId,
                temEvolucao,
                StatusConfirmacao.PENDENTE,
                null,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                ModalidadeAula.PRESENCIAL,
                null,
                null);
    }

    /** Aula sem reserva: o formato anterior à #263. */
    public AulaResponseDTO(
            Long id,
            Long pacienteId,
            String pacienteNome,
            Long profissionalId,
            String profissionalNome,
            Long pagamentoId,
            LocalDate data,
            LocalTime horario,
            boolean realizada,
            boolean feriado,
            Long sessaoId,
            boolean temEvolucao) {
        this(
                id,
                pacienteId,
                pacienteNome,
                profissionalId,
                profissionalNome,
                pagamentoId,
                data,
                horario,
                realizada,
                feriado,
                false,
                sessaoId,
                temEvolucao);
    }

    /** O paciente avisou que não vem (#275): a aula não ocupa a vaga do horário. */
    public boolean naoVem() {
        return statusConfirmacao == StatusConfirmacao.NAO_VEM;
    }
}
