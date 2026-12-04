-- Cor configurável do profissional (#278, épico FE #328).
--
-- Na planilha da recepção cada fisio tem uma cor fixa (Claudia em rosa, Camila em azul). Nula = o FE usa a paleta
-- automática, como até aqui; todos os profissionais existentes ficam sem cor. A paleta restrita, que garante o
-- contraste, fica no FE: aqui só o formato #RRGGBB, gravado em maiúsculas.
ALTER TABLE profissionais ADD COLUMN cor VARCHAR(7);

ALTER TABLE profissionais ADD CONSTRAINT ck_profissionais_cor CHECK (cor IS NULL OR cor ~ '^#[0-9A-F]{6}$');
