package com.efinanceiro.dto.requisicao;

import com.efinanceiro.dominio.TipoTransacao;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RequisicaoTransacao(

        @NotBlank(message = "A descrição é obrigatória")
        @Size(max = 160, message = "A descrição deve ter no máximo 160 caracteres")
        String descricao,

        @NotNull(message = "O valor é obrigatório")
        @DecimalMin(value = "0.01", message = "O valor deve ser maior que zero")
        @Digits(integer = 10, fraction = 2, message = "O valor deve ter no máximo 10 dígitos inteiros e 2 casas decimais")
        BigDecimal valor,

        @NotNull(message = "O tipo (entrada, saída ou transferência) é obrigatório")
        TipoTransacao tipo,

        @NotNull(message = "A conta é obrigatória")
        Long contaId,

        // Obrigatória em entrada e saída; a transferência não tem categoria (conferido no serviço)
        Long categoriaId,

        Long cartaoId,

        LocalDate dataTransacao,

        // Só na transferência: conta que recebe o valor
        Long contaDestinoId,

        // Tags livres (com ou sem "#"); as que ainda não existem são criadas
        @Size(max = 10, message = "Use no máximo 10 tags por movimentação")
        List<String> tags
)
{}
