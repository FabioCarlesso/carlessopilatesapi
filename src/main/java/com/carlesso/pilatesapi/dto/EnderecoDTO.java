package com.carlesso.pilatesapi.dto;

import com.carlesso.pilatesapi.entity.Endereco;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Endereço do paciente e do tomador. O update substitui o endereço inteiro. */
public record EnderecoDTO(
        @Size(max = 255) String logradouro,
        @Size(max = 20) String numero,
        @Size(max = 100) String bairro,
        @Size(max = 100) String cidade,
        @Size(max = 2) String uf,
        @Size(max = 9) String cep,
        @Schema(description = "Código IBGE do município, usado na NFS-e", example = "3550308")
                @Pattern(regexp = "([0-9]{7})?", message = "deve ter 7 dígitos")
                String municipioCodigoIbge) {

    public static EnderecoDTO from(Endereco e) {
        return e == null
                ? null
                : new EnderecoDTO(
                        e.getLogradouro(),
                        e.getNumero(),
                        e.getBairro(),
                        e.getCidade(),
                        e.getUf(),
                        e.getCep(),
                        e.getMunicipioCodigoIbge());
    }

    public Endereco toEntity() {
        String codigoIbge = municipioCodigoIbge == null || municipioCodigoIbge.isBlank() ? null : municipioCodigoIbge;
        return new Endereco(logradouro, numero, bairro, cidade, uf, cep, codigoIbge);
    }
}
