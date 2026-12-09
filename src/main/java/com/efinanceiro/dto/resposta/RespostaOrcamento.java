package com.efinanceiro.dto.resposta;

import java.math.BigDecimal;

/**
 * Orçamento de uma categoria no mês pedido: limite, quanto já foi gasto (com as subcategorias) e
 * o percentual consumido (pode passar de 100).
 */
public record RespostaOrcamento(
        Long id,
        Long categoriaId,
        String nomeCategoria,
        BigDecimal valorLimite,
        BigDecimal gasto,
        int percentual
) {
}
