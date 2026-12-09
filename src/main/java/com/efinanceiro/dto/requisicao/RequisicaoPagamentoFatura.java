package com.efinanceiro.dto.requisicao;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;

import java.time.LocalDate;

/**
 * Pagamento de uma fatura de cartão.
 *
 * @param contaId Conta de onde sai o pagamento
 * @param dataPagamento Data do pagamento (padrão: hoje)
 */
public record RequisicaoPagamentoFatura(

        @NotNull(message = "Escolha a conta de onde sai o pagamento")
        Long contaId,

        @PastOrPresent(message = "A data do pagamento não pode ser no futuro")
        LocalDate dataPagamento
) {
}
