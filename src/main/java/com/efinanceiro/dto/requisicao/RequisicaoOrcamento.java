package com.efinanceiro.dto.requisicao;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Orçamento mensal de uma categoria de saída. Na edição, a categoria é ignorada (só o limite muda).
 *
 * @param categoriaId Categoria de saída
 * @param valorLimite Limite por mês
 */
public record RequisicaoOrcamento(

        @NotNull(message = "Escolha a categoria do orçamento")
        Long categoriaId,

        @NotNull(message = "O limite é obrigatório")
        @DecimalMin(value = "0.01", message = "O limite deve ser maior que zero")
        @Digits(integer = 10, fraction = 2, message = "O limite deve ter no máximo 10 dígitos inteiros e 2 casas decimais")
        BigDecimal valorLimite
) {
}
