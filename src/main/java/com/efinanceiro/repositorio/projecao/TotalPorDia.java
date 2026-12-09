package com.efinanceiro.repositorio.projecao;

import com.efinanceiro.dominio.TipoTransacao;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Total de um tipo de transação num dia, somado no banco.
 */
public record TotalPorDia(LocalDate data, TipoTransacao tipo, BigDecimal total) {
}
