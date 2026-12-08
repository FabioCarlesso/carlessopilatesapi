package com.carlesso.pilatesapi.dto;

/** Por que o plano está no relatório de planos sem cobrança (#292). A ordem é a das linhas: a mais urgente primeiro. */
public enum SituacaoCobrancaPlano {
    /** O paciente nunca teve cobrança de pacote. */
    SEM_COBRANCA,
    /** O último período cobrado já terminou. */
    ENCERRADO,
    /** O último período cobrado termina dentro da antecedência pedida. */
    A_ENCERRAR
}
