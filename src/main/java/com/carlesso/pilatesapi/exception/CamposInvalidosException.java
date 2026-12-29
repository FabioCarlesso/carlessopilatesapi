package com.carlesso.pilatesapi.exception;

import com.carlesso.pilatesapi.exception.Problemas.CampoInvalido;
import java.util.List;

/** Regra de negócio violada em um ou mais campos: {@code 422} com todos eles em {@code campos}. */
public class CamposInvalidosException extends BusinessException {

    private final transient List<CampoInvalido> campos;

    public CamposInvalidosException(String message, List<CampoInvalido> campos) {
        super(message);
        this.campos = List.copyOf(campos);
    }

    public List<CampoInvalido> getCampos() {
        return campos;
    }
}
