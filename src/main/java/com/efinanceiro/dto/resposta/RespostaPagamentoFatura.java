package com.efinanceiro.dto.resposta;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Pagamento de fatura como aparece no extrato da conta que pagou (só leitura).
 */
public record RespostaPagamentoFatura(
        Long cartaoId,
        String nomeCartao,
        LocalDate vencimento,
        BigDecimal valorPago,
        LocalDate pagaEm,
        Long contaId,
        String nomeConta
) {
}
