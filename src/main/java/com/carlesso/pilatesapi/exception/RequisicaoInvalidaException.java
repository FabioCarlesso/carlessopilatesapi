package com.carlesso.pilatesapi.exception;

import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import java.util.List;

/**
 * Validação que cruza campos, fora do alcance das anotações do DTO: {@code 400} com todos eles em {@code campos}, no
 * mesmo formato do Bean Validation.
 */
public class RequisicaoInvalidaException extends IllegalArgumentException {

    private final transient List<CampoInvalido> campos;

    public RequisicaoInvalidaException(List<CampoInvalido> campos) {
        super(TipoProblema.VALIDACAO.titulo());
        this.campos = List.copyOf(campos);
    }

    public List<CampoInvalido> getCampos() {
        return campos;
    }
}
