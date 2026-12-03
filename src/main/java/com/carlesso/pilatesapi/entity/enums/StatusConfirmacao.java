package com.carlesso.pilatesapi.entity.enums;

/** Confirmação da aula pela recepção (#275), o verde e o riscado da planilha. */
public enum StatusConfirmacao {
    /** Ainda não confirmada: o estado de toda aula nova e de toda aula anterior à V60. */
    PENDENTE,
    /** O paciente confirmou que vem. */
    CONFIRMADA,
    /** O paciente avisou que não vem; o {@link DesfechoAusencia} diz o que acontece com a aula. */
    NAO_VEM
}
