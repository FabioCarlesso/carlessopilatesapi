# Banco de dados (Flyway)

O projeto utiliza **Flyway** para versionamento e execução automática das migrações. As migrações são divididas em dois diretórios:

- `src/main/resources/db/migration/` — DDL estrutural, aplicado em **todos** os ambientes
- `src/main/resources/db/seed/` — dados de teste, aplicados **apenas** no perfil `dev`

## Migrations estruturais (`db/migration/`)

| Arquivo | Descrição |
|---|---|
| `V1__create_pacientes_table.sql` | Criação da tabela `pacientes` com todos os campos e constraints |
| `V3__create_planos_table.sql` | Criação da tabela `planos` com join table `plano_dias_semana` |
| `V4__create_pagamentos_table.sql` | Criação da tabela `pagamentos` com constraint de unicidade `(plano_id, periodo_inicio)` |
| `V5__create_aulas_table.sql` | Criação da tabela `aulas` com constraint de unicidade `(paciente_id, data)` |
| `V6__create_profissionais_table.sql` | Criação da tabela `profissionais` com tipo de contrato e percentual por aula |
| `V8__alter_pacientes_uf_to_varchar.sql` | Altera coluna `uf` da tabela `pacientes` para `VARCHAR(2)` |
| `V9__alter_profissionais_percentual_precision.sql` | Ajusta precisão do percentual de pagamento por aula para `NUMERIC(5,2)` |
| `V10__add_profissional_to_aulas.sql` | Vincula profissional às aulas realizadas |
| `V11__create_users_table.sql` | Cria tabela `users` para autenticação e autorização |
| `V13__add_indexes_on_foreign_keys.sql` | Adiciona índices para FKs e filtros recorrentes |
| `V14__create_anamneses_table.sql` | Cria tabela `anamneses` vinculada a pacientes |
| `V15__create_avaliacoes_fisioterapeuticas_table.sql` | Cria histórico de avaliações fisioterapêuticas do paciente |
| `V16__create_planos_tratamento_table.sql` | Cria tabela de planos de tratamento do paciente |
| `V17__create_sessoes_pilates_table.sql` | Cria tabela de sessões de Pilates/Fisioterapia |
| `V18__create_evolucoes_sessao_table.sql` | Cria tabela de evoluções de sessão vinculada a sessões |
| `V19__create_reavaliacoes_table.sql` | Cria tabela de reavaliações periódicas vinculada a pacientes, avaliações e planos de tratamento |
| `V20__add_ativo_to_users.sql` | Adiciona coluna `ativo` à tabela `users` |
| `V21__insert_admin_inicial.sql` | Mantém a versão Flyway reservada; o admin inicial de produção é criado pela aplicação com `APP_INITIAL_ADMIN_PASSWORD` |
| `V22__alter_pacientes_email_cpf_nullable.sql` | Torna `email` e `cpf` opcionais (drop NOT NULL e drop das constraints únicas totais) para suportar importação de pacientes de sistemas externos sem esses dados |
| `V23__add_pacientes_email_cpf_partial_unique.sql` | Recria a unicidade como índice **parcial** (`WHERE col IS NOT NULL`) — múltiplos pacientes podem ter `email`/`cpf` nulos, mas valores preenchidos seguem únicos. `PacienteService.cadastrar` também valida e retorna 409 antes de chegar no banco |
| `V24__add_token_version_to_users.sql` | Adiciona coluna `token_version` em `users` para invalidar JWTs anteriores após troca/redefinição de senha |
| `V25__create_preferencias_usuario_table.sql` | Cria tabela `preferencias_usuario` (1:1 com `users`) para idioma, tema e preferências de notificação |
| `V26__create_notas_fiscais_emitidas_table.sql` | Cria tabela `notas_fiscais_emitidas` para persistir a última NFSE emitida por paciente/competência |
| `V27__create_password_reset_tokens_table.sql` | Cria tabela `password_reset_tokens` para o fluxo de recuperação de senha; token salvo apenas como hash SHA-256 |
| `V28__create_avaliacoes_posturais_table.sql` | Cria tabela `avaliacoes_posturais` (simetrógrafo virtual): landmarks em `JSONB`, soft delete e índice parcial de unicidade `(avaliacao_fisioterapeutica_id, vista) WHERE ativo = true` |
| `V29__add_foto_and_proporcao_to_avaliacoes_posturais.sql` | Adiciona `foto`/`foto_content_type` (MVP em `bytea`, upload em issue própria) e `proporcao_imagem` — razão largura/altura usada para calcular ângulos fiéis sobre coordenadas normalizadas |
| `V30__create_avaliacoes_posturais_fotos_table.sql` | Move a foto da análise postural para a tabela própria `avaliacoes_posturais_fotos` (o `bytea` fora da tabela principal mantém listagens e buscas sem carregar o binário) e remove a coluna `foto` criada na `V29`; `foto_content_type` permanece como marcador barato de "foto presente" |
| `V31__add_numero_registro_to_profissionais.sql` | Adiciona `numero_registro` (nullable) em `profissionais` — número no conselho profissional (CREFITO, CREF etc.) |
| `V32__add_profissional_snapshot_to_evolucoes_sessao.sql` | Adiciona o snapshot `profissional_id`/`profissional_nome`/`profissional_numero_registro` em `evolucoes_sessao`, com índice na FK e backfill best-effort a partir da sessão |
| `V33__add_index_on_aulas_data.sql` | Cria `idx_aulas_data` para a agenda por período (`GET /aulas?inicio=&fim=`); a UNIQUE `(paciente_id, data)` não cobre o filtro só por data |
| `V34__add_version_to_aulas.sql` | Adiciona `version` (`BIGINT NOT NULL DEFAULT 0`) em `aulas` para locking otimista — a linha ganhou um terceiro escritor concorrente com `PATCH /aulas/{id}/remarcar` |
| `V35__create_bloqueios_agenda_table.sql` | Cria tabela `bloqueios_agenda` (feriados, manutenção, eventos) com índice `(data_inicio, data_fim)` para a consulta por interseção de período. Sem FK nem constraint de sobreposição: o bloqueio é informativo e dois registros podem cobrir o mesmo dia |
| `V36__create_lista_espera_table.sql` | Cria tabela `lista_espera` (interessados por dia da semana e faixa de horário) com FK para `pacientes` e índices `(dia_semana, hora_inicio)` e `(paciente_id)`. `data_entrada` é `TIMESTAMP` — a ordem de chegada precisa desempatar inscrições do mesmo dia — e `ativo` sustenta a remoção lógica |
| `V37__add_unique_lista_espera_ativa.sql` | Cria o índice único **parcial** `lista_espera_ativa_uidx` em `(paciente_id, dia_semana, hora_inicio, hora_fim) WHERE ativo` — fecha a janela entre a checagem de duplicidade e o `INSERT`, que requisições concorrentes atravessavam. O predicado é o que permite reentrar na fila depois da remoção lógica |
| `V38__create_refresh_tokens_table.sql` | Cria tabela `refresh_tokens` (hash SHA-256 do token, `family_id` da cadeia de rotações, `token_version` do usuário na emissão, `family_expires_at` como teto absoluto da sessão, `used_at`/`revoked_at`) com índices em `user_id`, `family_id` e `family_expires_at` (limpeza diária) |
| `V39__create_contatos_cobranca_table.sql` | Cria tabela `contatos_cobranca` (histórico de contatos de cobrança por pagamento, #197) com FK para `pagamentos` e índice em `pagamento_id`. `registrado_por` guarda o e-mail do usuário como snapshot, sem FK para `users`, e `registrado_em` é `TIMESTAMP` para desempatar contatos do mesmo dia |
| `V42__add_horario_aulas_planos.sql` | Adiciona `horario` (`TIME`, anulável) em `planos` e `aulas` (#106). Sem backfill: aulas e planos existentes ficam sem horário, porque um valor padrão inventaria agenda e conflitos de capacidade que nunca existiram |
| `V41__add_datas_cadastro_inativacao_pacientes.sql` | Adiciona `data_cadastro` e `data_inativacao` (`DATE`, anuláveis) em `pacientes`, para as séries de novos cadastros e evasão do dashboard (#202). Sem backfill: as linhas existentes ficam nulas e não entram nas séries |
| `V43__add_auditoria_autoria.sql` | Adiciona `criado_por` e `alterado_por` (`VARCHAR(255)`, anuláveis) nas nove tabelas que já tinham `data_criacao`/`data_atualizacao` — reaproveitando essas colunas e seus valores — e as quatro colunas em `pacientes`, `profissionais`, `planos`, `pagamentos`, `aulas` e `lista_espera` (#109). O autor é o e-mail do usuário, sem FK para `users`, como em `contatos_cobranca.registrado_por`. Sem backfill: linhas existentes ficam com autor e, onde não havia, `data_criacao` nulos |
| `V40__add_version_to_entidades_editaveis.sql` | Adiciona `version` (`BIGINT NOT NULL DEFAULT 0`) para locking otimista (#101) em `pacientes`, `profissionais`, `anamneses`, `avaliacoes_fisioterapeuticas`, `planos_tratamento`, `sessoes_pilates`, `evolucoes_sessao`, `reavaliacoes`, `users` e `preferencias_usuario`. O `DEFAULT 0` preenche as linhas existentes sem tocar nos dados |
| `V44__create_user_roles_table.sql` | Move o papel da coluna `users.role` para a tabela `user_roles` (`user_id`, `role`, PK composta, FK com `ON DELETE CASCADE`), porque um usuário pode acumular papéis (#131), e remove a coluna. Na cópia, o `USER` genérico, que deixou de existir, vira `RECEPCAO` — o papel de menor privilégio da equipe, sem acesso a prontuário; o admin acrescenta `PROFISSIONAL` ou `FINANCEIRO` depois em `PUT /users/{id}` |
| `V45__add_forma_pagamento_pagamentos.sql` | Adiciona `forma_pagamento` (`VARCHAR(20)`, anulável) em `pagamentos`, gravada na confirmação com um valor do enum `FormaPagamento` (#215). Sem backfill: pagamentos já confirmados não têm como recuperar a forma real e ficam com `null` |
| `V46__create_disponibilidades_profissional_table.sql` | Cria tabela `disponibilidades_profissional` (#216): faixas semanais de atendimento com FK para `profissionais`, `dia_semana` (`VARCHAR(20)`, nome do `DayOfWeek`), `hora_inicio`/`hora_fim` (`TIME`), `version` e as quatro colunas de auditoria. `CHECK` no domínio de `dia_semana` e em `hora_inicio < hora_fim`; índice `(profissional_id, dia_semana, hora_inicio)`. Sem exclusion constraint de sobreposição: a regra é da aplicação, serializada por `SELECT ... FOR UPDATE` no profissional, como a capacidade (#106) |
| `V47__add_preferencia_nota_fiscal_pacientes.sql` | Cria `tomadores` (#229): quem recebe a NFSE quando não é o próprio paciente, com `nome`, `cpf_cnpj` (`VARCHAR(14)`, só dígitos, `UNIQUE` e `CHECK` de 11 ou 14 dígitos), `email`, `telefone`, `observacoes`, `ativo`, `version` e as quatro colunas de auditoria. Em `pacientes`, adiciona `cpf_na_nota` (`BOOLEAN NOT NULL DEFAULT FALSE`, inclusive para os existentes — o estúdio marca quem deseja) e `tomador_id` (FK para `tomadores`, com índice): um tomador atende vários pacientes; nulo = a nota sai no próprio paciente |
| `V48__add_tipo_bloqueio_e_feriado_aulas.sql` | Aula de feriado (#244). Em `bloqueios_agenda`, adiciona `tipo` (`VARCHAR(20) NOT NULL DEFAULT 'OUTRO'`, `CHECK` em `FERIADO`/`OUTRO`; os existentes viram `OUTRO`). Em `aulas`, adiciona `feriado` (`BOOLEAN NOT NULL DEFAULT FALSE`) e `bloqueio_feriado_id` (FK para `bloqueios_agenda` com `ON DELETE SET NULL`, indexada): o bloqueio que marcou a aula, para desfazer só essas |
| `V49__add_profissional_padrao_pacientes.sql` | Fisioterapeuta padrão (#245): `pacientes.profissional_padrao_id` (FK para `profissionais`, indexada), nulo para todos os existentes |
| `V50__add_aula_sessoes_pilates.sql` | Atendimento a partir da aula (#246): `sessoes_pilates.aula_id` (FK para `aulas`, anulável, `ON DELETE SET NULL`) com a `UNIQUE` `uk_sessoes_pilates_aula` — uma aula tem no máximo uma sessão; nula na sessão avulsa. Vincula as sessões existentes só quando a correspondência é inequívoca: uma única sessão não cancelada do paciente na data de uma aula que não é de feriado. As demais seguem avulsas |
| `V51__add_paciente_reavaliacao_avaliacoes_posturais.sql` | Análise postural sem avaliação (#247). Em `avaliacoes_posturais`, adiciona `paciente_id` (FK para `pacientes`, `NOT NULL`, indexada), preenchido nas análises existentes a partir da avaliação fisioterapêutica; `avaliacao_fisioterapeutica_id` passa a anulável e entra `reavaliacao_id` (FK para `reavaliacoes`, anulável, indexada). O `CHECK` `ck_avaliacoes_posturais_um_vinculo` admite no máximo um dos dois vínculos, e o índice parcial `avaliacoes_posturais_reavaliacao_vista_uidx` repete na reavaliação a regra de uma análise ativa por vista; a análise solta fica fora dos dois índices |
| `V52__add_opcoes_avaliacao.sql` | Opções pré-definidas (#248). Em `anamneses`: `regioes_dor`, `condicoes_saude`, `objetivos_opcoes` (`TEXT[] NOT NULL DEFAULT '{}'`), `nivel_atividade_fisica_opcao` (`VARCHAR(40)`) e um `*_complemento` (`TEXT`) para cada. Em `avaliacoes_fisioterapeuticas` e `reavaliacoes`, as mesmas colunas nas duas: `achados_posturais` (`TEXT[]`), `padrao_respiratorio_opcao`, `equilibrio_opcao`, `coordenacao_motora_opcao` (`VARCHAR(40)`), `testes_funcionais` (`JSONB NOT NULL DEFAULT '[]'`, pares `{teste, resultado}`) e os complementos; `reavaliacoes` ganha também `regioes_dor` + complemento. Os valores são o `name()` dos enums de opção, sem `CHECK` (a lista evolui no código). Os registros existentes ficam com listas vazias e o texto livre anterior intacto; nada é migrado. O sufixo `_opcao` evita colidir com as colunas de texto `nivel_atividade_fisica`, `equilibrio`, `coordenacao_motora` e `padrao_respiratorio`, que continuam |
| `V53__create_pontos_dor_table.sql` | Pontos de dor do mapa corporal (#249): tabela `pontos_dor` com `paciente_id` (FK para `pacientes`) e `avaliacao_fisioterapeutica_id`/`reavaliacao_id` (FKs com `ON DELETE CASCADE`), com o `CHECK ck_pontos_dor_um_registro` exigindo exatamente um dos dois. `vista` (`VARCHAR(20)` com `CHECK` nas quatro vistas), `x`/`y` (`NUMERIC(7,6)`, `CHECK` entre 0 e 1), `desenho_versao` (`INTEGER`, ≥ 1), `intensidade` (0 a 10, anulável), `observacao` (`VARCHAR(200)`) e as quatro colunas de auditoria. Índices nas três FKs. Tabela nova, sem backfill |
| `V54__add_users_profissional_id.sql` | Vínculo do usuário com o profissional (#255): `users.profissional_id` (FK para `profissionais`, anulável) com o índice único parcial `uk_users_profissional_id` (`WHERE profissional_id IS NOT NULL`) — um profissional tem no máximo um usuário. Nulo para todos os existentes; o vínculo é feito pelo admin |
| `V55__add_achados_avaliacoes_posturais.sql` | Achados posturais por vista (#256): `avaliacoes_posturais.achados` (`TEXT[] NOT NULL DEFAULT '{}'`) com o `name()` de `AchadoPosturalVista`. Mesma convenção da `V52`: sem `CHECK` com os valores (a lista evolui no código e a pertinência à vista é validada na escrita); as análises existentes ficam com lista vazia |
| `V56__add_pagamentos_aulas_pacote.sql` | Pacote da própria cobrança (#262): `pagamentos.aulas_pacote` (`INTEGER NOT NULL`, `CHECK ck_pagamentos_aulas_pacote_positivo` > 0). Backfill com o pacote do plano de cada pagamento (`UMA_VEZ`/`DUAS_VEZES`/`TRES_VEZES` = 4/8/12, vezes 1/3/12 de `MENSAL`/`TRIMESTRAL`/`ANUAL`), que era o que valia para eles; a cobrança proporcional grava menos |
| `V57__add_reserva_horario.sql` | Reserva de horário (#263). Em `pagamentos`: `tipo` (`VARCHAR(20) NOT NULL DEFAULT 'PACOTE'`, `CHECK ck_pagamentos_tipo` em `PACOTE`/`COMPLEMENTO`), `reserva_inicio`/`reserva_fim` (`DATE`, `CHECK ck_pagamentos_reserva_periodo`: as duas juntas e fim ≥ início), `percentual_reserva` (`NUMERIC(5,2)`) e `aula_complemento_id` (FK para `aulas`, `ON DELETE SET NULL`, com índice). Em `aulas`: `reservada` (`BOOLEAN NOT NULL DEFAULT false`) e `valor_base` (`NUMERIC(10,2)`, nulo nas existentes — o repasse delas segue a divisão igual). O `UNIQUE (plano_id, periodo_inicio)` da V4 (`pagamentos_plano_id_periodo_inicio_key`) foi trocado pelo índice único parcial `uk_pagamentos_pacote_plano_periodo_inicio` (`WHERE tipo = 'PACOTE'`): complementos do mesmo plano podem cair na mesma data. Todos os pagamentos existentes viram `PACOTE`, sem reserva |
| `V58__create_pagamento_correcoes_table.sql` | Correções de pagamento pago (#267): tabela `pagamento_correcoes` com `pagamento_id` (FK para `pagamentos`, com índice), `valor_anterior`/`valor_novo` (`NUMERIC(10,2)`, `CHECK` valor novo > 0), `aulas_anterior`/`aulas_novo`, `periodo_fim_anterior`/`periodo_fim_novo`, `aulas_removidas` (`CHECK` aulas novo > 0 e removidas ≥ 0), `motivo` (`VARCHAR(500)`), `registrado_por` e `registrado_em`. Log de inclusão, como `contatos_cobranca` (V39). Tabela nova, sem backfill |
| `V59__add_bloqueio_agenda_profissional.sql` | Bloqueio da agenda do profissional (#274). Em `bloqueios_agenda`, adiciona `profissional_id` (FK opcional para `profissionais`, indexada; nulo = estúdio, como todos os existentes) e `dias_semana` (`VARCHAR(80)`, nomes de `DayOfWeek` separados por vírgula via `DiasSemanaConverter`; nulo = avulso). `motivo` e `data_fim` passam a aceitar nulo. `CHECK`s: motivo obrigatório no bloqueio do estúdio, `data_fim` obrigatória no avulso, `data_fim >= data_inicio` e `FERIADO` só do estúdio e avulso. Sem backfill |
| `V60__add_confirmacao_aula.sql` | Confirmação e ausência da aula (#275). Em `aulas`, adiciona `status_confirmacao` (`VARCHAR(20)`, não nulo, padrão `PENDENTE`, que vale para todas as aulas existentes), `desfecho_ausencia` (`REALIZADA`/`REPOSICAO`), `confirmacao_observacao` (`VARCHAR(200)`), `confirmacao_por`, `confirmacao_em` e `reposicao` (boolean, padrão `false`). `CHECK`s: valores dos dois enums, desfecho presente se e só se `NAO_VEM`, e `realizada` igual a desfecho `REALIZADA` quando há desfecho. Índice parcial `(paciente_id, data)` nas reposições pendentes |
| `V61__add_modalidade_observacao_aula.sql` | Modalidade e observação da aula (#276). Em `aulas`, adiciona `modalidade` (`VARCHAR(20)`, não nulo, padrão `PRESENCIAL`, que vale para todas as aulas existentes; `CHECK ck_aulas_modalidade` em `PRESENCIAL`/`ONLINE`/`DOMICILIAR`) e `observacao` (`VARCHAR(200)`, opcional). Sem backfill |
| `V62__create_recados_table.sql` | Recados da equipe (#277): tabela `recados` com `texto` (`VARCHAR(500)`), `profissional_id` (FK opcional para `profissionais`, indexada; nulo = geral), `paciente_id` (FK opcional para `pacientes`), `data_lembrete`, `resolvido` (padrão `false`), `resolvido_por`, `resolvido_em`, `version` e a auditoria de `EntidadeAuditavel`. `CHECK ck_recados_resolucao`: `resolvido_em` presente se e só se resolvido. Índice `(resolvido, data_lembrete)`. Tabela nova, sem backfill |
| `V63__add_cor_profissionais.sql` | Cor do profissional na agenda (#278). Em `profissionais`, adiciona `cor` (`VARCHAR(7)`, opcional; `CHECK ck_profissionais_cor`: nula ou `#RRGGBB` em maiúsculas). Todos os profissionais existentes ficam sem cor, e o FE cai na paleta automática. Sem backfill |
| `V64__add_relatos_queixas_evolucao.sql` | Relatos e queixas do paciente na evolução (#289). Em `evolucoes_sessao`, adiciona `relatos_queixas_paciente` (`TEXT`, opcional). As evoluções existentes ficam sem o campo. Sem backfill |
| `V65__add_link_arquivo_notas_fiscais_emitidas.sql` | Link do arquivo da NFSE emitida (#295). Em `notas_fiscais_emitidas`, adiciona `link_arquivo` (`VARCHAR(2048)`, opcional). As notas existentes ficam sem link. Sem backfill |
| `V66__create_configuracao_fiscal_table.sql` | Configuração fiscal do estúdio para a NFS-e (#302): tabela `configuracao_fiscal` com um único registro (`CHECK` de `id = 1`), dados do prestador, códigos fiscais em texto com os tamanhos do leiaute 1.02 da DPS, `aliquota_simples_nacional` (`NUMERIC(4,2)`), `modelo_descricao_servico` (`VARCHAR(2000)`), `version` e as quatro colunas de auditoria. Nasce vazia: os valores são preenchidos pela aplicação |
| `V67__add_nota_fiscal_por_pagamento.sql` | Nota ligada ao pagamento (#303). Em `notas_fiscais_emitidas`: `pagamento_id` (FK, único), `situacao` (`RASCUNHO` ou `EMITIDA`; as existentes viram `EMITIDA`), `version`, a cópia dos dados da nota (36 colunas opcionais) e `data_emissao` opcional só no rascunho (`CHECK`). O `UNIQUE (paciente_id, competencia)` vira índice parcial, só para as notas sem pagamento. Endereço opcional em `tomadores` e `municipio_codigo_ibge` em `pacientes` e `tomadores`. Sem backfill do vínculo |

## Migrations de seed (`db/seed/`) — apenas perfil `dev`

| Arquivo | Descrição |
|---|---|
| `V7__insert_profissionais_teste.sql` | Carga inicial com 3 profissionais de teste |
| `V12__insert_users_perfis_acesso.sql` | Insere 5 usuários de teste com perfis `ADMIN` e `USER` (senha: `senha1234`); a `V44` converte os `USER` em `RECEPCAO` |
| `V44_1__atualizar_perfis_usuarios_seed.sql` | Dá aos usuários de teste o papel que o nome descreve: `financeiro@` vira `FINANCEIRO` e `consulta@` vira `PROFISSIONAL`. A `V12` não é editada para não quebrar o checksum de bancos dev já migrados |

> **Numeração das seeds.** No perfil `dev` o Flyway lê `db/migration` e `db/seed` no mesmo espaço de versões, então
> uma seed não pode reaproveitar o número de uma migration estrutural — os números inteiros são das migrations (e há
> faixas reservadas por issue no roteiro). Seed nova usa a versão decimal logo após a migration de que depende
> (`V44_1` roda depois da `V44` e antes da `V45`). O `FlywayMigrationsConsistencyTest` verifica as duas pastas juntas.
>
> A seed `V44_1` se chamava `V45__atualizar_perfis_usuarios_seed.sql` e colidia com a `V45` estrutural. Num banco
> dev que já a tinha aplicado como versão 45, apague esse registro antes de subir a aplicação — a seed é idempotente
> e roda de novo como 44.1, e a `V45` estrutural é aplicada em seguida:
>
> ```sql
> DELETE FROM flyway_schema_history WHERE version = '45' AND script = 'V45__atualizar_perfis_usuarios_seed.sql';
> ```
>
> Alternativa: zerar o volume com `docker compose down -v`.

> A seed antiga de pacientes (`V2__insert_pacientes_teste.sql`) foi removida em favor da importação a partir de sistemas externos via `scripts/import_seufisio.py`. Para zerar um ambiente dev existente que ainda tenha esses pacientes, derrube o volume com `docker compose down -v` e suba novamente.

### Usuários de seed (perfil `dev`)

Os usuários criados pela `V12` (com os papéis ajustados pela `V44` e pela `V44_1`) usam a senha `senha1234` e
representam os perfis disponíveis:

| E-mail | Perfil |
|---|---|
| `admin@carlessopilates.com` | `ADMIN` |
| `operacional@carlessopilates.com` | `ADMIN` |
| `recepcao@carlessopilates.com` | `RECEPCAO` |
| `financeiro@carlessopilates.com` | `FINANCEIRO` |
| `consulta@carlessopilates.com` | `PROFISSIONAL` |

Em produção não há seed: o admin inicial é criado pela aplicação a partir de `APP_INITIAL_ADMIN_EMAIL` e
`APP_INITIAL_ADMIN_PASSWORD` — ver [`deploy.md`](deploy.md).

> Nos testes automatizados o Flyway fica desabilitado (`spring.flyway.enabled=false`), pois o banco H2 é gerenciado pelo Hibernate com `ddl-auto=create-drop`.

## Ver também

- [`desenvolvimento.md`](desenvolvimento.md#estratégia-de-testes) — como as migrations são exercitadas nos testes
- [`deploy.md`](deploy.md) — perfis `dev`/`prod` e variáveis de ambiente
- [`context.md`](context.md) — modelo de dados
