package com.carlesso.pilatesapi.entity.enums;

/** Situação da nota de um pagamento (#303). */
public enum SituacaoNotaFiscal {
    /** Pagamento sem nota salva: só aparece na API, nunca é gravada. */
    PENDENTE,
    RASCUNHO,
    EMITIDA
}
