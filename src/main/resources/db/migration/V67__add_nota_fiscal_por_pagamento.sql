-- Nota ligada ao pagamento, com rascunho e cópia própria dos dados (#303).
--
-- Até aqui a tabela aceitava uma nota por paciente e competência, e o segundo pagamento do mês sobrescrevia a primeira.
-- Agora cada pagamento pode ter a sua (no máximo uma), e a regra antiga vale só para as notas sem pagamento, do registro
-- manual (POST /api/nfse-emitidas). As notas existentes viram EMITIDA e continuam sem pagamento: a correspondência com
-- os pagamentos antigos é ambígua.
-- Só o rascunho pode ficar sem data de emissão, e só existe rascunho de nota ligada a um pagamento.
-- As colunas de dados são a cópia do que foi para a nota, com tamanhos do leiaute 1.02 da DPS ou maiores, para caber o
-- que vem do cadastro. São todas opcionais: o rascunho aceita campos em branco.
ALTER TABLE notas_fiscais_emitidas
    ADD COLUMN pagamento_id BIGINT REFERENCES pagamentos(id),
    ADD COLUMN situacao     VARCHAR(20) NOT NULL DEFAULT 'EMITIDA',
    ADD COLUMN version      BIGINT      NOT NULL DEFAULT 0;

ALTER TABLE notas_fiscais_emitidas
    ADD COLUMN data_competencia                 DATE,
    ADD COLUMN prestador_cnpj                   VARCHAR(14),
    ADD COLUMN prestador_razao_social           VARCHAR(300),
    ADD COLUMN prestador_inscricao_municipal    VARCHAR(15),
    ADD COLUMN opcao_simples_nacional           VARCHAR(1),
    ADD COLUMN regime_apuracao_simples_nacional VARCHAR(1),
    ADD COLUMN regime_especial_tributacao       VARCHAR(1),
    ADD COLUMN tomador_cpf_cnpj                 VARCHAR(14),
    ADD COLUMN tomador_nome                     VARCHAR(300),
    ADD COLUMN tomador_email                    VARCHAR(255),
    ADD COLUMN tomador_telefone                 VARCHAR(30),
    ADD COLUMN tomador_cep                      VARCHAR(9),
    ADD COLUMN tomador_logradouro               VARCHAR(255),
    ADD COLUMN tomador_numero                   VARCHAR(60),
    ADD COLUMN tomador_complemento              VARCHAR(156),
    ADD COLUMN tomador_bairro                   VARCHAR(255),
    ADD COLUMN tomador_municipio_nome           VARCHAR(150),
    ADD COLUMN tomador_municipio_uf             VARCHAR(2),
    ADD COLUMN tomador_municipio_codigo_ibge    VARCHAR(7),
    ADD COLUMN municipio_prestacao_nome         VARCHAR(150),
    ADD COLUMN municipio_prestacao_uf           VARCHAR(2),
    ADD COLUMN municipio_prestacao_codigo_ibge  VARCHAR(7),
    ADD COLUMN codigo_tributacao_nacional       VARCHAR(6),
    ADD COLUMN codigo_tributacao_municipal      VARCHAR(3),
    ADD COLUMN codigo_nbs                       VARCHAR(9),
    ADD COLUMN descricao_servico                VARCHAR(2000),
    ADD COLUMN tributacao_issqn                 VARCHAR(1),
    ADD COLUMN retencao_issqn                   VARCHAR(1),
    ADD COLUMN cst_pis_cofins                   VARCHAR(2),
    ADD COLUMN retencao_pis_cofins              VARCHAR(1),
    ADD COLUMN informar_ibs_cbs                 BOOLEAN,
    ADD COLUMN cst_ibs_cbs                      VARCHAR(3),
    ADD COLUMN classificacao_tributaria_ibs_cbs VARCHAR(6),
    ADD COLUMN indicador_operacao_ibs_cbs       VARCHAR(6),
    ADD COLUMN indicador_destinatario           VARCHAR(1),
    ADD COLUMN aliquota_simples_nacional        NUMERIC(4,2);

ALTER TABLE notas_fiscais_emitidas ALTER COLUMN data_emissao DROP NOT NULL;
ALTER TABLE notas_fiscais_emitidas
    ADD CONSTRAINT ck_notas_fiscais_situacao CHECK (
        (situacao = 'EMITIDA' AND data_emissao IS NOT NULL)
        OR (situacao = 'RASCUNHO' AND pagamento_id IS NOT NULL));

ALTER TABLE notas_fiscais_emitidas DROP CONSTRAINT notas_fiscais_emitidas_paciente_id_competencia_key;
CREATE UNIQUE INDEX uk_notas_fiscais_paciente_competencia_manual
    ON notas_fiscais_emitidas (paciente_id, competencia) WHERE pagamento_id IS NULL;
CREATE UNIQUE INDEX uk_notas_fiscais_pagamento ON notas_fiscais_emitidas (pagamento_id);

-- Endereço opcional do tomador e código IBGE do município, exigido na nota de quem tem CNPJ.
ALTER TABLE pacientes ADD COLUMN municipio_codigo_ibge VARCHAR(7);
ALTER TABLE tomadores
    ADD COLUMN logradouro            VARCHAR(255),
    ADD COLUMN numero                VARCHAR(20),
    ADD COLUMN bairro                VARCHAR(100),
    ADD COLUMN cidade                VARCHAR(100),
    ADD COLUMN uf                    VARCHAR(2),
    ADD COLUMN cep                   VARCHAR(9),
    ADD COLUMN municipio_codigo_ibge VARCHAR(7);
