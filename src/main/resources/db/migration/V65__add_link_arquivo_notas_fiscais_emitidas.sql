-- Link do arquivo da NFSE emitida (#295).
--
-- Endereço (http/https) do arquivo da nota no serviço de armazenamento da clínica. Opcional; as notas
-- existentes ficam sem o campo.
ALTER TABLE notas_fiscais_emitidas ADD COLUMN link_arquivo VARCHAR(2048);
