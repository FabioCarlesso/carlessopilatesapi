package com.carlesso.pilatesapi.entity.enums;

/** O que acontece com a aula do paciente que avisou que não vem (#275). */
public enum DesfechoAusencia {
    /** Ausência sem justificativa: a aula conta como realizada, gera repasse e consome o pacote. */
    REALIZADA,
    /**
     * Ausência justificada (saúde, filho, emergência): a aula fica pendente de reposição, sem prazo, e só gera repasse
     * quando a reposição for realizada.
     */
    REPOSICAO
}
