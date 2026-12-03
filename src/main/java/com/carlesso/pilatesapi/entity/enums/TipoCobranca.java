package com.carlesso.pilatesapi.entity.enums;

/**
 * Tipo da cobrança (#263). {@code PACOTE} é a cobrança do pacote de aulas, a de sempre; {@code COMPLEMENTO} é a
 * diferença cobrada quando uma aula reservada é convertida em aula normal. O complemento não gera aulas, não entra na
 * renovação do scheduler nem nos contadores de pacote.
 */
public enum TipoCobranca {
    PACOTE,
    COMPLEMENTO
}
