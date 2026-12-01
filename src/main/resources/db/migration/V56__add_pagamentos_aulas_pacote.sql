-- Tamanho do pacote de aulas da própria cobrança (#262).
-- Até aqui o pacote vinha sempre do plano (frequência × meses do tipo, #243), e um mês com menos sessões — o paciente
-- que faz 8 e vai viajar, fazendo 5 — não tinha como ser cobrado proporcionalmente. A cobrança passa a guardar o seu
-- pacote; os pagamentos existentes recebem o pacote do plano, que é o que valia para eles.
ALTER TABLE pagamentos ADD COLUMN aulas_pacote INTEGER;

UPDATE pagamentos p
SET aulas_pacote =
        (CASE pl.frequencia_semanal
             WHEN 'UMA_VEZ' THEN 4
             WHEN 'DUAS_VEZES' THEN 8
             WHEN 'TRES_VEZES' THEN 12
         END)
        * (CASE pl.tipo
               WHEN 'MENSAL' THEN 1
               WHEN 'TRIMESTRAL' THEN 3
               WHEN 'ANUAL' THEN 12
           END)
FROM planos pl
WHERE pl.id = p.plano_id;

ALTER TABLE pagamentos ALTER COLUMN aulas_pacote SET NOT NULL;
ALTER TABLE pagamentos ADD CONSTRAINT ck_pagamentos_aulas_pacote_positivo CHECK (aulas_pacote > 0);
