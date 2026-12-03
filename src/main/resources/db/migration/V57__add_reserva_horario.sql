-- Reserva de horário (#263).
-- O paciente ausente paga um percentual (70% por padrão) do valor da sessão pelas aulas do período de ausência, e os
-- horários dele ficam guardados: as aulas dessas datas nascem reservadas e ocupam a vaga. Uma aula reservada pode ser
-- convertida em aula normal quando o paciente volta antes, com uma cobrança complementar da diferença.

-- Tipo da cobrança: PACOTE (as de sempre) ou COMPLEMENTO (a diferença de uma aula reservada convertida).
ALTER TABLE pagamentos ADD COLUMN tipo VARCHAR(20) NOT NULL DEFAULT 'PACOTE';
ALTER TABLE pagamentos ADD CONSTRAINT ck_pagamentos_tipo CHECK (tipo IN ('PACOTE', 'COMPLEMENTO'));

-- Período de ausência da cobrança (as duas pontas juntas, inclusivas) e o percentual usado, guardado para que mudar a
-- configuração não altere cobranças e conversões antigas.
ALTER TABLE pagamentos ADD COLUMN reserva_inicio DATE;
ALTER TABLE pagamentos ADD COLUMN reserva_fim DATE;
ALTER TABLE pagamentos ADD COLUMN percentual_reserva NUMERIC(5, 2);
ALTER TABLE pagamentos ADD CONSTRAINT ck_pagamentos_reserva_periodo CHECK (
    (reserva_inicio IS NULL AND reserva_fim IS NULL)
    OR (reserva_inicio IS NOT NULL AND reserva_fim IS NOT NULL AND reserva_fim >= reserva_inicio));

-- Aula reservada e o valor que ela representa na cobrança (base do repasse). Nulo nas aulas existentes: o repasse
-- delas continua sendo o valor do pagamento dividido pelas aulas dele.
ALTER TABLE aulas ADD COLUMN reservada BOOLEAN NOT NULL DEFAULT false;
ALTER TABLE aulas ADD COLUMN valor_base NUMERIC(10, 2);

-- A cobrança complementar aponta para a aula convertida.
ALTER TABLE pagamentos ADD COLUMN aula_complemento_id BIGINT REFERENCES aulas (id) ON DELETE SET NULL;
CREATE INDEX idx_pagamentos_aula_complemento_id ON pagamentos (aula_complemento_id);

-- Um pacote por plano e início continua valendo; complementos do mesmo plano podem cair na mesma data.
ALTER TABLE pagamentos DROP CONSTRAINT pagamentos_plano_id_periodo_inicio_key;
CREATE UNIQUE INDEX uk_pagamentos_pacote_plano_periodo_inicio
    ON pagamentos (plano_id, periodo_inicio) WHERE tipo = 'PACOTE';
