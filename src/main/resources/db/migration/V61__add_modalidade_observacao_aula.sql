-- Modalidade e observação curta da aula (#276, épico FE #328).
--
-- A planilha da recepção anota em cada aula a modalidade ("ONLINE", "Domiciliar") e uma observação curta
-- ("09/12 apenas", "adiant. quarta"). Toda aula existente é presencial e sem observação.
ALTER TABLE aulas ADD COLUMN modalidade VARCHAR(20) NOT NULL DEFAULT 'PRESENCIAL';
ALTER TABLE aulas ADD COLUMN observacao VARCHAR(200);

ALTER TABLE aulas ADD CONSTRAINT ck_aulas_modalidade CHECK (modalidade IN ('PRESENCIAL', 'ONLINE', 'DOMICILIAR'));
