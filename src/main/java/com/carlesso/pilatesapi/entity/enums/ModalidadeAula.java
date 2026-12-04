package com.carlesso.pilatesapi.entity.enums;

/** Onde a aula acontece (#276). Só informa a agenda: não muda preço, repasse nem capacidade do horário. */
public enum ModalidadeAula {
    /** No estúdio: o padrão de toda aula nova e de toda aula anterior à V61. */
    PRESENCIAL,
    /** Por vídeo. */
    ONLINE,
    /** Na casa do paciente. */
    DOMICILIAR
}
