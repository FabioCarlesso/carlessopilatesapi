-- Recados da equipe (#277, épico FE #328).
--
-- O bloco de recados da planilha da recepção ("GABI RETORNA 09/12", "VAGNER 04/12 NÃO VEM"): toda a equipe lê, cria,
-- edita e resolve. Só o autor (criado_por) ou o ADMIN exclui.
-- profissional_id: destinatário; nulo = recado geral.
-- data_lembrete: a partir de quando o recado aparece no filtro por dia; nula = aparece sempre enquanto aberto.
-- resolvido_por / resolvido_em: e-mail de quem resolveu e quando, no fuso do estúdio; nulos enquanto aberto.
CREATE TABLE recados (
    id               BIGSERIAL     PRIMARY KEY,
    texto            VARCHAR(500)  NOT NULL,
    profissional_id  BIGINT        REFERENCES profissionais(id),
    paciente_id      BIGINT        REFERENCES pacientes(id),
    data_lembrete    DATE,
    resolvido        BOOLEAN       NOT NULL DEFAULT FALSE,
    resolvido_por    VARCHAR(255),
    resolvido_em     TIMESTAMP,
    version          BIGINT        NOT NULL DEFAULT 0,
    data_criacao     TIMESTAMP,
    data_atualizacao TIMESTAMP,
    criado_por       VARCHAR(255),
    alterado_por     VARCHAR(255),
    -- Autoria da resolução existe se, e só se, o recado está resolvido.
    CONSTRAINT ck_recados_resolucao CHECK (resolvido = (resolvido_em IS NOT NULL))
);

-- O quadro lista os abertos com lembrete até o dia; o filtro por fisio usa o destinatário.
CREATE INDEX idx_recados_resolvido_lembrete ON recados (resolvido, data_lembrete);
CREATE INDEX idx_recados_profissional ON recados (profissional_id);
