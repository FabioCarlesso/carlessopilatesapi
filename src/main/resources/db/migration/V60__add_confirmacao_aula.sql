-- Confirmação e ausência da aula (#275, épico FE #328).
--
-- A recepção confirma as aulas por WhatsApp e anota quem confirmou (verde) e quem avisou que não vem (riscado).
-- status_confirmacao: PENDENTE (padrão, inclusive para todas as aulas existentes), CONFIRMADA ou NAO_VEM.
-- desfecho_ausencia: obrigatório só no NAO_VEM.
--   REALIZADA: ausência sem justificativa; a aula é realizada (repasse e pacote).
--   REPOSICAO: ausência justificada; a aula segue não realizada e pendente de reposição, sem prazo.
-- confirmacao_por / confirmacao_em: quem marcou (e-mail do usuário) e quando, no fuso do estúdio.
-- reposicao: a aula É uma reposição — a pendente que foi remarcada.
ALTER TABLE aulas ADD COLUMN status_confirmacao VARCHAR(20) NOT NULL DEFAULT 'PENDENTE';
ALTER TABLE aulas ADD COLUMN desfecho_ausencia VARCHAR(20);
ALTER TABLE aulas ADD COLUMN confirmacao_observacao VARCHAR(200);
ALTER TABLE aulas ADD COLUMN confirmacao_por VARCHAR(255);
ALTER TABLE aulas ADD COLUMN confirmacao_em TIMESTAMP;
ALTER TABLE aulas ADD COLUMN reposicao BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE aulas ADD CONSTRAINT ck_aulas_status_confirmacao
    CHECK (status_confirmacao IN ('PENDENTE', 'CONFIRMADA', 'NAO_VEM'));
ALTER TABLE aulas ADD CONSTRAINT ck_aulas_desfecho_ausencia
    CHECK (desfecho_ausencia IS NULL OR desfecho_ausencia IN ('REALIZADA', 'REPOSICAO'));
-- O desfecho existe se, e só se, o paciente avisou que não vem.
ALTER TABLE aulas ADD CONSTRAINT ck_aulas_desfecho_so_nao_vem
    CHECK ((status_confirmacao = 'NAO_VEM') = (desfecho_ausencia IS NOT NULL));
-- Ausência com desfecho REALIZADA é aula realizada; com REPOSICAO, não.
ALTER TABLE aulas ADD CONSTRAINT ck_aulas_desfecho_realizada
    CHECK (desfecho_ausencia IS NULL OR realizada = (desfecho_ausencia = 'REALIZADA'));

-- GET /aulas/reposicoes-pendentes: poucas linhas entre todas as aulas.
CREATE INDEX idx_aulas_reposicao_pendente ON aulas (paciente_id, data)
    WHERE status_confirmacao = 'NAO_VEM' AND desfecho_ausencia = 'REPOSICAO';
