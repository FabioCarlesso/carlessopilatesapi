package com.carlesso.pilatesapi.dto;

/** Por que a aula está no relatório de aulas sem evolução (#293). */
public enum SituacaoAulaSemEvolucao {
    /** O horário já terminou e ninguém registrou a aula. */
    NAO_MARCADA,
    /** Marcada como realizada, sem evolução no prontuário. */
    REALIZADA_SEM_EVOLUCAO
}
