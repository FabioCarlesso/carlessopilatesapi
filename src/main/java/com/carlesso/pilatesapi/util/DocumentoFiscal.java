package com.carlesso.pilatesapi.util;

/** Dígitos verificadores de CPF e CNPJ, este numérico ou alfanumérico. Recebe o documento sem máscara. */
public final class DocumentoFiscal {

    private DocumentoFiscal() {}

    public static boolean cpfValido(String cpf) {
        return cpf != null
                && cpf.matches("[0-9]{11}")
                && cpf.chars().distinct().count() > 1
                && digito(cpf, 9, 11) == cpf.charAt(9) - '0'
                && digito(cpf, 10, 11) == cpf.charAt(10) - '0';
    }

    public static boolean cnpjValido(String cnpj) {
        return cnpj != null
                && cnpj.matches("[0-9A-Z]{12}[0-9]{2}")
                && cnpj.chars().distinct().count() > 1
                && digito(cnpj, 12, 9) == cnpj.charAt(12) - '0'
                && digito(cnpj, 13, 9) == cnpj.charAt(13) - '0';
    }

    /** Módulo 11, com pesos de 2 até {@code maiorPeso} da direita para a esquerda; a letra vale o código ASCII - 48. */
    private static int digito(String documento, int tamanho, int maiorPeso) {
        int soma = 0;
        int peso = 2;
        for (int i = tamanho - 1; i >= 0; i--) {
            soma += (documento.charAt(i) - '0') * peso;
            peso = peso == maiorPeso ? 2 : peso + 1;
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }
}
