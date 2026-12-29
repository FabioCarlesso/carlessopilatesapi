package com.carlesso.pilatesapi.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class Endereco {

    private String logradouro;
    private String numero;
    private String bairro;
    private String cidade;
    private String uf;
    private String cep;

    /** Exigido na NFS-e de tomador com CNPJ (#303). */
    @Column(name = "municipio_codigo_ibge", length = 7)
    private String municipioCodigoIbge;

    public Endereco() {}

    public Endereco(
            String logradouro,
            String numero,
            String bairro,
            String cidade,
            String uf,
            String cep,
            String municipioCodigoIbge) {
        this.logradouro = logradouro;
        this.numero = numero;
        this.bairro = bairro;
        this.cidade = cidade;
        this.uf = uf;
        this.cep = cep;
        this.municipioCodigoIbge = municipioCodigoIbge;
    }

    public String getLogradouro() {
        return logradouro;
    }

    public void setLogradouro(String logradouro) {
        this.logradouro = logradouro;
    }

    public String getNumero() {
        return numero;
    }

    public void setNumero(String numero) {
        this.numero = numero;
    }

    public String getBairro() {
        return bairro;
    }

    public void setBairro(String bairro) {
        this.bairro = bairro;
    }

    public String getCidade() {
        return cidade;
    }

    public void setCidade(String cidade) {
        this.cidade = cidade;
    }

    public String getUf() {
        return uf;
    }

    public void setUf(String uf) {
        this.uf = uf;
    }

    public String getCep() {
        return cep;
    }

    public void setCep(String cep) {
        this.cep = cep;
    }

    public String getMunicipioCodigoIbge() {
        return municipioCodigoIbge;
    }

    public void setMunicipioCodigoIbge(String municipioCodigoIbge) {
        this.municipioCodigoIbge = municipioCodigoIbge;
    }
}
