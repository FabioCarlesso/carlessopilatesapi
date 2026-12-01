package com.carlesso.pilatesapi.dto;

/**
 * Resposta da conversão de uma aula reservada (#263): a aula, agora normal e pendente, e a cobrança complementar da
 * diferença, criada {@code PENDENTE}.
 */
public record ConversaoReservaResponseDTO(AulaResponseDTO aula, PagamentoResponseDTO complemento) {}
