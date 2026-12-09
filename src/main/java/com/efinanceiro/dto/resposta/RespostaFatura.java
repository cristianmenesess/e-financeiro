package com.efinanceiro.dto.resposta;

import com.efinanceiro.dominio.SituacaoFatura;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Uma fatura de cartão: total atual (saídas menos estornos), situação e, se paga, os dados do
 * pagamento. Conta do pagamento nula numa fatura paga = fatura paga antes de existir o pagamento
 * (cada compra descontou da própria conta).
 */
public record RespostaFatura(
        LocalDate vencimento,
        BigDecimal total,
        SituacaoFatura situacao,
        BigDecimal valorPago,
        LocalDate pagaEm,
        Long contaPagamentoId,
        String nomeContaPagamento
) {
}
