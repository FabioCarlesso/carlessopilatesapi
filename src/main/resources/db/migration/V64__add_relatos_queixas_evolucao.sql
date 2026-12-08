-- Relatos e queixas do paciente na evolução da sessão (#289).
--
-- Texto livre e opcional, como os demais campos da evolução. As evoluções existentes ficam sem o campo.
ALTER TABLE evolucoes_sessao ADD COLUMN relatos_queixas_paciente TEXT;
