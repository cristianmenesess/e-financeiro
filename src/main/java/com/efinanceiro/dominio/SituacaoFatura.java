package com.efinanceiro.dominio;

/**
 * Situação de uma fatura de cartão.
 * ABERTA: fatura atual, ainda recebendo compras. FUTURA: depois da atual (parcelas, assinaturas).
 * FECHADA: já fechou e ainda não venceu. ATRASADA: venceu sem pagamento. PAGA: paga.
 * SEM_VALOR: fechou sem nada a pagar (sem compras, ou estornos cobrindo as compras).
 */
public enum SituacaoFatura {
    ABERTA,
    FUTURA,
    FECHADA,
    ATRASADA,
    PAGA,
    SEM_VALOR
}
