-- Transferência entre contas próprias: terceiro tipo de transação, que só move saldo de uma conta
-- (conta_id = origem) pra outra (conta_destino_id) e não é entrada nem saída
ALTER TABLE transacoes ALTER COLUMN tipo TYPE VARCHAR(15);
ALTER TABLE transacoes ADD COLUMN conta_destino_id BIGINT REFERENCES contas (id);
ALTER TABLE transacoes ALTER COLUMN categoria_id DROP NOT NULL;
ALTER TABLE transacoes ADD CONSTRAINT ck_transacoes_transferencia CHECK (
    (tipo = 'TRANSFERENCIA' AND conta_destino_id IS NOT NULL AND categoria_id IS NULL AND cartao_id IS NULL)
    OR (tipo <> 'TRANSFERENCIA' AND conta_destino_id IS NULL AND categoria_id IS NOT NULL)
);
CREATE INDEX idx_transacoes_conta_destino_id ON transacoes (conta_destino_id);

-- Subcategorias: um nível só (Alimentação > Mercado). Excluir a mãe deixa as filhas no primeiro nível
ALTER TABLE categorias ADD COLUMN categoria_pai_id BIGINT REFERENCES categorias (id) ON DELETE SET NULL;
CREATE INDEX idx_categorias_categoria_pai_id ON categorias (categoria_pai_id);

-- Orçamento: limite mensal (o mesmo todo mês) de gasto numa categoria, somando as subcategorias dela
CREATE TABLE orcamentos (
    id BIGSERIAL PRIMARY KEY,
    usuario_id BIGINT NOT NULL REFERENCES usuarios (id),
    categoria_id BIGINT NOT NULL REFERENCES categorias (id) ON DELETE CASCADE,
    valor_limite NUMERIC(12, 2) NOT NULL CHECK (valor_limite > 0),
    criado_em TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_orcamentos_usuario_categoria UNIQUE (usuario_id, categoria_id)
);

CREATE INDEX idx_orcamentos_categoria_id ON orcamentos (categoria_id);

-- Tags livres (#viagem, #reforma), criadas na hora em que são usadas numa transação
CREATE TABLE tags (
    id BIGSERIAL PRIMARY KEY,
    usuario_id BIGINT NOT NULL REFERENCES usuarios (id),
    nome VARCHAR(30) NOT NULL,
    criado_em TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_tags_usuario_nome UNIQUE (usuario_id, nome)
);

CREATE TABLE transacao_tags (
    transacao_id BIGINT NOT NULL REFERENCES transacoes (id) ON DELETE CASCADE,
    tag_id BIGINT NOT NULL REFERENCES tags (id) ON DELETE CASCADE,
    PRIMARY KEY (transacao_id, tag_id)
);

CREATE INDEX idx_transacao_tags_tag_id ON transacao_tags (tag_id);

-- Usuário restrito da aplicação (quando existir): permissão nas tabelas novas
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'efinanceiro_app') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON orcamentos, tags, transacao_tags TO efinanceiro_app;
        GRANT USAGE, SELECT ON SEQUENCE orcamentos_id_seq, tags_id_seq TO efinanceiro_app;
    END IF;
END $$;
