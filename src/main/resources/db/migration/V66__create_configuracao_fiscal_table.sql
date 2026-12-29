-- Configuração fiscal do estúdio para a NFS-e (#302).
--
-- Um único registro (CHECK no id) com os dados que se repetem em todas as notas: prestador, regime tributário, códigos do
-- serviço e tributação. São a sugestão inicial de cada nota; mudar a configuração não altera notas já salvas.
-- A tabela nasce vazia: os valores são preenchidos pela aplicação (PUT /api/configuracao-fiscal), nunca por migration ou
-- seed, porque o repositório é público.
-- Códigos em texto, para preservar os zeros à esquerda; tamanhos do leiaute 1.02 da DPS. O CNPJ aceita letras (CNPJ
-- alfanumérico). O domínio de cada código é validado na aplicação, que acompanha as mudanças do leiaute.
CREATE TABLE configuracao_fiscal (
    id                               BIGINT        PRIMARY KEY,
    cnpj                             VARCHAR(14)   NOT NULL,
    razao_social                     VARCHAR(300)  NOT NULL,
    inscricao_municipal              VARCHAR(15),
    municipio_nome                   VARCHAR(150)  NOT NULL,
    municipio_uf                     VARCHAR(2)    NOT NULL,
    municipio_codigo_ibge            VARCHAR(7)    NOT NULL,
    opcao_simples_nacional           VARCHAR(1)    NOT NULL,
    regime_apuracao_simples_nacional VARCHAR(1),
    regime_especial_tributacao       VARCHAR(1)    NOT NULL,
    codigo_tributacao_nacional       VARCHAR(6)    NOT NULL,
    codigo_tributacao_municipal      VARCHAR(3),
    codigo_nbs                       VARCHAR(9),
    tributacao_issqn                 VARCHAR(1)    NOT NULL,
    retencao_issqn                   VARCHAR(1)    NOT NULL,
    cst_pis_cofins                   VARCHAR(2),
    retencao_pis_cofins              VARCHAR(1),
    informar_ibs_cbs                 BOOLEAN       NOT NULL,
    cst_ibs_cbs                      VARCHAR(3),
    classificacao_tributaria_ibs_cbs VARCHAR(6),
    indicador_operacao_ibs_cbs       VARCHAR(6),
    indicador_destinatario           VARCHAR(1),
    aliquota_simples_nacional        NUMERIC(4,2),
    modelo_descricao_servico         VARCHAR(2000) NOT NULL,
    version                          BIGINT        NOT NULL DEFAULT 0,
    data_criacao                     TIMESTAMP,
    data_atualizacao                 TIMESTAMP,
    criado_por                       VARCHAR(255),
    alterado_por                     VARCHAR(255),
    CONSTRAINT ck_configuracao_fiscal_registro_unico CHECK (id = 1)
);
