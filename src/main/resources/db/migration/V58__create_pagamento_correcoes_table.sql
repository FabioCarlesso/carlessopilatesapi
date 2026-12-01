-- Correções de pagamento já pago (#267).
-- Até aqui um pagamento PAGO não tinha edição: erro de lançamento (o caso de dezembro da paciente 41, importado com
-- R$ 1000 e 5 aulas num plano de 4 aulas por R$ 800) só se corrigia por SQL. A correção é do ADMIN, com motivo, e cada
-- uma fica registrada aqui com o antes e o depois. É um log de inclusão: não há edição nem exclusão.
-- registrado_por guarda o e-mail como snapshot, como nos contatos de cobrança (V39).
CREATE TABLE pagamento_correcoes (
    id                   BIGSERIAL      PRIMARY KEY,
    pagamento_id         BIGINT         NOT NULL REFERENCES pagamentos(id),
    valor_anterior       NUMERIC(10, 2) NOT NULL,
    valor_novo           NUMERIC(10, 2) NOT NULL,
    aulas_anterior       INTEGER        NOT NULL,
    aulas_novo           INTEGER        NOT NULL,
    periodo_fim_anterior DATE           NOT NULL,
    periodo_fim_novo     DATE           NOT NULL,
    aulas_removidas      INTEGER        NOT NULL DEFAULT 0,
    motivo               VARCHAR(500)   NOT NULL,
    registrado_por       VARCHAR(255)   NOT NULL,
    registrado_em        TIMESTAMP      NOT NULL,
    CONSTRAINT ck_pagamento_correcoes_valor_novo CHECK (valor_novo > 0),
    CONSTRAINT ck_pagamento_correcoes_aulas CHECK (aulas_novo > 0 AND aulas_removidas >= 0)
);

CREATE INDEX idx_pagamento_correcoes_pagamento ON pagamento_correcoes (pagamento_id);
