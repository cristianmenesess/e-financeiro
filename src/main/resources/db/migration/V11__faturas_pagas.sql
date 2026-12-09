-- Faturas de cartão pagas: compra no cartão só desconta do saldo quando a fatura dela é paga
CREATE TABLE faturas_pagas (
    id BIGSERIAL PRIMARY KEY,
    usuario_id BIGINT NOT NULL REFERENCES usuarios (id),
    cartao_id BIGINT NOT NULL REFERENCES cartoes (id) ON DELETE CASCADE,
    vencimento DATE NOT NULL,
    -- Conta de onde saiu o pagamento. Nulo = cada compra desconta da própria conta (faturas
    -- anteriores a esta migração, que já descontavam assim)
    conta_id BIGINT REFERENCES contas (id) ON DELETE SET NULL,
    valor_pago NUMERIC(12, 2) NOT NULL,
    pago_em DATE NOT NULL,
    criado_em TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_faturas_pagas_cartao_vencimento UNIQUE (cartao_id, vencimento)
);

CREATE INDEX idx_faturas_pagas_usuario_id ON faturas_pagas (usuario_id);
CREATE INDEX idx_faturas_pagas_conta_id ON faturas_pagas (conta_id);

-- Até aqui toda fatura vencida já descontava do saldo: elas entram como pagas, pra o saldo de
-- ninguém mudar com a migração
INSERT INTO faturas_pagas (usuario_id, cartao_id, vencimento, conta_id, valor_pago, pago_em)
SELECT t.usuario_id,
       t.cartao_id,
       t.data_transacao,
       NULL,
       SUM(CASE WHEN t.tipo = 'SAIDA' THEN t.valor ELSE -t.valor END),
       t.data_transacao
FROM transacoes t
WHERE t.cartao_id IS NOT NULL
  AND t.data_transacao <= CURRENT_DATE
GROUP BY t.usuario_id, t.cartao_id, t.data_transacao;

-- Usuário restrito da aplicação (quando existir): só lê e grava dados, então precisa de permissão na
-- tabela nova. Quem roda esta migração é o dono do banco (DB_FLYWAY_USUARIO)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'efinanceiro_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON faturas_pagas TO efinanceiro_app;
        GRANT USAGE, SELECT ON SEQUENCE faturas_pagas_id_seq TO efinanceiro_app;
    END IF;
END $$;
