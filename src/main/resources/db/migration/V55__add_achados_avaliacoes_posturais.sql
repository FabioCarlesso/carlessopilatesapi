-- Achados posturais por vista na análise postural (#256).
--
-- Cada análise postural é de uma vista (FRENTE, COSTAS, LADO_DIREITO, LADO_ESQUERDO) e passa a guardar os achados
-- observados nela: o name() de um AchadoPosturalVista. Mesma convenção da V52: TEXT[] NOT NULL DEFAULT vazio (as
-- análises já gravadas ficam com lista vazia) e sem CHECK com os valores, porque a lista evolui no código e a
-- validação contra a vista é feita na escrita.

ALTER TABLE avaliacoes_posturais
    ADD COLUMN achados TEXT[] NOT NULL DEFAULT '{}';
