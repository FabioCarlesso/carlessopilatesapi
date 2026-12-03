package com.carlesso.pilatesapi.entity.converter;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Dias da semana gravados numa coluna só, como nomes de {@link DayOfWeek} separados por vírgula e em ordem de segunda a
 * domingo ({@code "TUESDAY,THURSDAY"}). Conjunto vazio vira {@code null}.
 *
 * <p>Uma coluna, e não uma tabela de coleção, para que a migration consiga exigir por {@code CHECK} que o bloqueio
 * avulso tenha data final (V59): a regra cruza {@code data_fim} com a presença de dias, e um {@code CHECK} não enxerga
 * outra tabela.
 */
@Converter
public class DiasSemanaConverter implements AttributeConverter<Set<DayOfWeek>, String> {

    @Override
    public String convertToDatabaseColumn(Set<DayOfWeek> dias) {
        if (dias == null || dias.isEmpty()) {
            return null;
        }
        return EnumSet.copyOf(dias).stream().map(DayOfWeek::name).collect(Collectors.joining(","));
    }

    @Override
    public Set<DayOfWeek> convertToEntityAttribute(String coluna) {
        if (coluna == null || coluna.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(coluna.split(","))
                .map(String::trim)
                .map(DayOfWeek::valueOf)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }
}
