package com.efinanceiro.dto.resposta;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Entradas e saídas somadas de um dia — base do gráfico de tendência.
 */
public record RespostaTotalDia(
        LocalDate data,
        BigDecimal entradas,
        BigDecimal saidas
) {
}
