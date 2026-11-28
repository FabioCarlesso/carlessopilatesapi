-- Vínculo do usuário com o cadastro de profissional (#255).
-- Até aqui o sistema não sabia "qual profissional sou eu": o e-mail do profissional é opcional e não é chave. O
-- vínculo permite abrir a agenda já filtrada no profissional do usuário logado. Um profissional tem no máximo um
-- usuário; nulo para todos os existentes, o vínculo é feito pelo admin no cadastro do usuário.
ALTER TABLE users ADD COLUMN profissional_id BIGINT REFERENCES profissionais(id);
CREATE UNIQUE INDEX uk_users_profissional_id ON users (profissional_id) WHERE profissional_id IS NOT NULL;
