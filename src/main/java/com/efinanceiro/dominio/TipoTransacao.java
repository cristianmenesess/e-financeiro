package com.efinanceiro.dominio;

public enum TipoTransacao {
    ENTRADA,
    SAIDA,
    // Só em transação: move saldo entre duas contas do usuário, sem ser entrada nem saída
    TRANSFERENCIA
}
