package com.efinanceiro.repositorio.projecao;

import java.math.BigDecimal;

/**
 * Gasto somado de uma categoria, com a categoria mãe dela (nula se for de primeiro nível).
 */
public record GastoPorCategoria(Long categoriaId, Long categoriaPaiId, BigDecimal total) {
}
