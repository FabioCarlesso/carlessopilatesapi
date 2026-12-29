# Contexto do Projeto — Carlesso Pilates API

Histórico técnico do projeto: o modelo de dados tabela a tabela e as decisões de design com o porquê de cada
uma. Para stack, estrutura de pacotes, rotas, configuração, execução e testes, veja o
[índice da documentação](README.md) — este arquivo não é mais a fonte desses assuntos.

## Objetivo

API REST para gerenciar pacientes e profissionais de um estúdio de pilates. Permite cadastro, consulta, atualização parcial e inativação (soft delete) de pacientes e profissionais, com gestão de planos de pagamento, cobranças, geração automática de aulas, prontuário clínico com anamnese, avaliação, plano de tratamento, sessões, evoluções e reavaliações periódicas, relatório de pagamento de profissionais e relatório de emissão de NFSEs.

---

## Modelo de dados

> As tabelas de negócio têm também as colunas de auditoria `data_criacao`, `data_atualizacao`, `criado_por` e
> `alterado_por` (`V43`, #109); as tabelas abaixo só as listam onde já existiam antes. Ver
> [`regras-de-negocio.md`](regras-de-negocio.md#auditoria-de-criação-e-alteração).

### Tabela `pacientes`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `nome` | VARCHAR | NOT NULL |
| `email` | VARCHAR | UNIQUE quando preenchido (índice parcial `WHERE email IS NOT NULL`) |
| `cpf` | VARCHAR | UNIQUE quando preenchido (índice parcial `WHERE cpf IS NOT NULL`) |
| `telefone` | VARCHAR | — |
| `data_nascimento` | DATE | — |
| `ativo` | BOOLEAN | NOT NULL, default `true` |
| `data_cadastro` | DATE | Preenchida no cadastro; nula para pacientes anteriores à `V41` |
| `data_inativacao` | DATE | Preenchida ao inativar, limpa ao reativar; nula para inativações anteriores à `V41` |
| `logradouro` | VARCHAR | — |
| `numero` | VARCHAR | — |
| `bairro` | VARCHAR | — |
| `cidade` | VARCHAR | — |
| `uf` | VARCHAR(2) | — |
| `cep` | VARCHAR | — |

O endereço é um `@Embeddable` (`Endereco`), suas colunas ficam diretamente na tabela `pacientes`.

### Tabela `profissionais`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `nome` | VARCHAR(255) | NOT NULL |
| `email` | VARCHAR(255) | NOT NULL, UNIQUE |
| `cpf` | VARCHAR(14) | NOT NULL, UNIQUE |
| `telefone` | VARCHAR | — |
| `tipo_contrato` | VARCHAR(30) | NOT NULL (`CLT`, `PJ`, `AUTONOMO`) |
| `percentual_pagamento_aula` | NUMERIC(5,2) | NOT NULL |
| `data_inicio` | DATE | NOT NULL |
| `ativo` | BOOLEAN | NOT NULL, default `true` |

### Tabela `planos`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `tipo` | VARCHAR(20) | NOT NULL |
| `valor` | DECIMAL(10,2) | NOT NULL |
| `frequencia_semanal` | VARCHAR(20) | NOT NULL |
| `data_inicio` | DATE | NOT NULL |
| `ativo` | BOOLEAN | NOT NULL, default `true` |
| `horario` | TIME | nullable — horário das aulas em todos os dias do plano |

Join table `plano_dias_semana`: `plano_id` + `dia_semana` (MONDAY, TUESDAY…)

### Tabela `users`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `name` | VARCHAR | NOT NULL |
| `email` | VARCHAR | NOT NULL, UNIQUE |
| `password` | VARCHAR | NOT NULL, BCrypt |
| `ativo` | BOOLEAN | NOT NULL, default `true` |
| `token_version` | BIGINT | NOT NULL, default `0` |

Usuários inativos são preservados no banco, mas não podem autenticar nem usar tokens JWT emitidos antes da inativação. `token_version` é incrementado quando a senha é trocada ou redefinida; access tokens com versão anterior deixam de autorizar rotas protegidas e refresh tokens com versão anterior deixam de renovar a sessão.

### Tabela `user_roles`

| Campo | Tipo | Restrição |
|---|---|---|
| `user_id` | BIGINT | FK → `users.id`, `ON DELETE CASCADE` |
| `role` | VARCHAR(30) | NOT NULL — `ADMIN`, `PROFISSIONAL`, `RECEPCAO`, `FINANCEIRO` ou `PACIENTE` (reservado) |

PK composta `(user_id, role)`. Um usuário tem um ou mais papéis e acessa a soma das áreas deles; mapeada como `@ElementCollection` em `User.roles`.

### Tabela `pagamentos`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK |
| `paciente_id` | BIGINT | NOT NULL, FK |
| `plano_id` | BIGINT | NOT NULL, FK |
| `valor` | DECIMAL(10,2) | NOT NULL |
| `status` | VARCHAR(20) | NOT NULL |
| `data_pagamento` | DATE | nullable |
| `forma_pagamento` | VARCHAR(20) | nullable (enum `FormaPagamento`, gravada na confirmação) |
| `data_vencimento` | DATE | NOT NULL |
| `periodo_inicio` | DATE | NOT NULL |
| `periodo_fim` | DATE | NOT NULL |

Constraint: `UNIQUE (plano_id, periodo_inicio)`

### Tabela `aulas`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK |
| `paciente_id` | BIGINT | NOT NULL, FK |
| `pagamento_id` | BIGINT | NOT NULL, FK |
| `profissional_id` | BIGINT | nullable, FK → profissionais |
| `data` | DATE | NOT NULL |
| `horario` | TIME | nullable — vazio em aulas anteriores à #106 e nas de plano sem horário |
| `realizada` | BOOLEAN | NOT NULL, default `false` |

Constraint: `UNIQUE (paciente_id, data)`

### Tabela `anamneses`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, UNIQUE, FK → pacientes |
| `queixa_principal` | TEXT | NOT NULL |
| `historico_doencas` | TEXT | — |
| `historico_cirurgias` | TEXT | — |
| `historico_lesoes` | TEXT | — |
| `medicamentos_uso` | TEXT | — |
| `alergias` | TEXT | — |
| `nivel_atividade_fisica` | VARCHAR(50) | — |
| `restricoes_medicas` | TEXT | — |
| `objetivos` | TEXT | NOT NULL |
| `observacoes` | TEXT | — |
| `regioes_dor` | TEXT[] | NOT NULL DEFAULT '{}' (#248) |
| `condicoes_saude` | TEXT[] | NOT NULL DEFAULT '{}' (#248) |
| `nivel_atividade_fisica_opcao` | VARCHAR(40) | — (#248) |
| `objetivos_opcoes` | TEXT[] | NOT NULL DEFAULT '{}' (#248) |
| `*_complemento` dos quatro acima | TEXT | — (#248) |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |
| `ativo` | BOOLEAN | NOT NULL, default `true` |

Relacionamento `@OneToOne` com `Paciente`. Cada paciente possui no máximo uma anamnese principal (constraint `UNIQUE paciente_id`).

### Tabela `avaliacoes_fisioterapeuticas`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `data_avaliacao` | DATE | NOT NULL |
| `queixa_funcional` | TEXT | NOT NULL |
| `avaliacao_postural` | TEXT | — |
| `mobilidade_articular` | TEXT | — |
| `forca_muscular` | TEXT | — |
| `flexibilidade` | TEXT | — |
| `equilibrio` | TEXT | — |
| `coordenacao_motora` | TEXT | — |
| `padrao_respiratorio` | TEXT | — |
| `escala_dor` | INTEGER | NOT NULL, CHECK 0..10 |
| `testes_funcionais_realizados` | TEXT | — |
| `diagnostico_fisioterapeutico` | TEXT | NOT NULL |
| `observacoes_gerais` | TEXT | — |
| `achados_posturais` | TEXT[] | NOT NULL DEFAULT '{}' (#248) |
| `padrao_respiratorio_opcao` | VARCHAR(40) | — (#248) |
| `equilibrio_opcao` | VARCHAR(40) | — (#248) |
| `coordenacao_motora_opcao` | VARCHAR(40) | — (#248) |
| `testes_funcionais` | JSONB | NOT NULL DEFAULT '[]', itens `{teste, resultado}` (#248) |
| `*_complemento` dos cinco acima | TEXT | — (#248) |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@ManyToOne` com `Paciente`. Um paciente pode possuir múltiplas avaliações para manter histórico clínico.

### Tabela `planos_tratamento`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `data_inicio` | DATE | NOT NULL |
| `data_fim_prevista` | DATE | — |
| `objetivos_tratamento` | TEXT | NOT NULL |
| `intervencoes_planejadas` | TEXT | — |
| `numero_sessoes_previstas` | INTEGER | — |
| `frequencia_sessoes` | VARCHAR(100) | — |
| `responsavel_tratamento` | VARCHAR(255) | — |
| `observacoes` | TEXT | — |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@ManyToOne` com `Paciente`. Um paciente pode possuir múltiplos planos de tratamento para manter histórico clínico.

### Tabela `sessoes_pilates`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `profissional_id` | BIGINT | nullable, FK → profissionais |
| `plano_tratamento_id` | BIGINT | nullable, FK → planos_tratamento |
| `aula_id` | BIGINT | nullable, UNIQUE, FK → aulas (`ON DELETE SET NULL`) |
| `tipo` | VARCHAR(20) | NOT NULL (`PILATES`, `FISIOTERAPIA`) |
| `status` | VARCHAR(20) | NOT NULL, default `AGENDADA` (`AGENDADA`, `REALIZADA`, `CANCELADA`) |
| `data` | DATE | NOT NULL |
| `horario` | TIME | — |
| `local` | VARCHAR(100) | — |
| `duracao_minutos` | INTEGER | — |
| `observacoes` | TEXT | — |
| `evolucao` | TEXT | legado, não exposto no contrato REST |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@ManyToOne` com `Paciente`, `Profissional` (nullable) e `PlanoTratamento` (nullable), e `@OneToOne` opcional com a `Aula` que a sessão registra (#246). Um paciente pode possuir múltiplas sessões para manter histórico clínico.

### Tabela `evolucoes_sessao`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `sessao_id` | BIGINT | NOT NULL, UNIQUE, FK → sessoes_pilates |
| `data_hora_registro` | TIMESTAMP | NOT NULL |
| `exercicios_realizados` | TEXT | — |
| `equipamentos_utilizados` | TEXT | — |
| `cargas_molas` | TEXT | — |
| `dor_antes` | INTEGER | nullable, CHECK 0..10 |
| `dor_depois` | INTEGER | nullable, CHECK 0..10 |
| `relatos_queixas_paciente` | TEXT | — |
| `resposta_paciente` | TEXT | — |
| `intercorrencias` | TEXT | — |
| `orientacoes` | TEXT | — |
| `observacoes_fisioterapeuta` | TEXT | — |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@OneToOne` com `SessaoPilates`. Cada sessão possui no máximo uma evolução (constraint `UNIQUE sessao_id`).

### Tabela `reavaliacoes`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `avaliacao_fisioterapeutica_id` | BIGINT | nullable, FK → avaliacoes_fisioterapeuticas |
| `plano_tratamento_id` | BIGINT | nullable, FK → planos_tratamento |
| `data_reavaliacao` | DATE | NOT NULL |
| `comparativo_avaliacao_anterior` | TEXT | — |
| `evolucao_dor` | TEXT | — |
| `evolucao_forca` | TEXT | — |
| `evolucao_mobilidade` | TEXT | — |
| `evolucao_funcional` | TEXT | — |
| `objetivos_alcancados` | TEXT | — |
| `pontos_atencao` | TEXT | — |
| `ajustes_recomendados` | TEXT | — |
| `observacoes_gerais` | TEXT | — |
| `regioes_dor` / `regioes_dor_complemento` | TEXT[] / TEXT | NOT NULL DEFAULT '{}' / — (#248) |
| `achados_posturais` | TEXT[] | NOT NULL DEFAULT '{}' (#248) |
| `padrao_respiratorio_opcao` | VARCHAR(40) | — (#248) |
| `equilibrio_opcao` | VARCHAR(40) | — (#248) |
| `coordenacao_motora_opcao` | VARCHAR(40) | — (#248) |
| `testes_funcionais` | JSONB | NOT NULL DEFAULT '[]', itens `{teste, resultado}` (#248) |
| `*_complemento` dos campos do exame físico | TEXT | — (#248) |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@ManyToOne` obrigatório com `Paciente` e relacionamentos opcionais com `AvaliacaoFisioterapeutica` e `PlanoTratamento`. Um paciente pode possuir múltiplas reavaliações periódicas para comparação longitudinal da evolução clínica.

### Tabela `preferencias_usuario`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `user_id` | BIGINT | NOT NULL, UNIQUE, FK → users `ON DELETE CASCADE` |
| `idioma` | VARCHAR(20) | NOT NULL (`PT_BR`, `EN_US`, `ES_ES`) |
| `tema` | VARCHAR(20) | NOT NULL (`CLARO`, `ESCURO`) |
| `notificacoes_email` | BOOLEAN | NOT NULL |
| `notificacoes_push` | BOOLEAN | NOT NULL |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Relacionamento `@OneToOne` com `User` (1:1, owning side em `preferencias_usuario`). Cada usuário possui no máximo um registro de preferências — quando não existe, o GET retorna os valores padrão definidos no service.

### Tabela `notas_fiscais_emitidas`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → pacientes |
| `pagamento_id` | BIGINT | FK → pagamentos, UNIQUE; nulo no registro manual |
| `situacao` | VARCHAR(20) | NOT NULL, `RASCUNHO` ou `EMITIDA` |
| `version` | BIGINT | NOT NULL |
| `competencia` | DATE | NOT NULL (primeiro dia do mês; `MM/AAAA` na API) |
| `numero_nota` | VARCHAR(60) | — |
| `data_emissao` | DATE | nula só em `RASCUNHO` |
| `valor` | DECIMAL(10,2) | — (quando informado, deve ser > 0) |
| `observacoes` | TEXT | — |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

As demais colunas são a cópia dos dados da nota de um pagamento (`DadosNotaFiscal`, V67), nulas no registro manual.

O índice único parcial `(paciente_id, competencia) WHERE pagamento_id IS NULL` garante uma única nota do registro manual por paciente em cada competência (registro idempotente via `POST /api/nfse-emitidas`). As `EMITIDA` são a fonte de verdade do campo `notaAnteriorEmitida` do relatório de NFSE.

### Tabela `password_reset_tokens`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `user_id` | BIGINT | NOT NULL, FK → users `ON DELETE CASCADE` |
| `token_hash` | VARCHAR(64) | NOT NULL, UNIQUE (hash SHA-256 do token; o token em texto puro nunca é persistido) |
| `expires_at` | TIMESTAMP | NOT NULL |
| `used_at` | TIMESTAMP | nullable (marcado no uso; token de uso único) |
| `created_at` | TIMESTAMP | NOT NULL |

Relacionamento `@ManyToOne` com `User`. Cada solicitação de "esqueci minha senha" gera um novo registro; tokens não são reutilizados entre solicitações.

### Tabela `refresh_tokens`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `user_id` | BIGINT | NOT NULL, FK → users `ON DELETE CASCADE` |
| `token_hash` | VARCHAR(64) | NOT NULL, UNIQUE (hash SHA-256; o token em texto puro nunca é persistido) |
| `family_id` | UUID | NOT NULL (cadeia de rotações nascida em um mesmo login) |
| `token_version` | BIGINT | NOT NULL (versão do usuário na emissão) |
| `expires_at` | TIMESTAMP | NOT NULL (nunca além de `family_expires_at`) |
| `family_expires_at` | TIMESTAMP | NOT NULL (teto absoluto da sessão, fixado no login e herdado pela cadeia) |
| `used_at` | TIMESTAMP | nullable (marcado na rotação) |
| `revoked_at` | TIMESTAMP | nullable (logout, reuso detectado, troca de senha ou inativação) |
| `created_at` | TIMESTAMP | NOT NULL |

Relacionamento `@ManyToOne` com `User`. Cada rotação gera um registro novo na mesma família, em vez de atualizar o hash no lugar: é a linha antiga, com `used_at` preenchido, que permite reconhecer o reuso de um token já rotacionado e revogar a família.

### Tabela `bloqueios_agenda`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `data_inicio` | DATE | NOT NULL |
| `data_fim` | DATE | NOT NULL (inclusiva; igual a `data_inicio` num feriado de um dia) |
| `hora_inicio` | TIME | — (nula junto com `hora_fim` = dia inteiro) |
| `hora_fim` | TIME | — |
| `motivo` | VARCHAR(200) | NOT NULL |
| `data_criacao` | TIMESTAMP | NOT NULL |
| `data_atualizacao` | TIMESTAMP | — |

Tabela isolada: sem FK para nenhuma outra entidade e sem constraint impedindo sobreposição. O bloqueio é **informativo** — não participa da geração de aulas nem do agendamento de sessões (decisão da #171) —, então nada o referencia e registrar "feriado" e "manutenção" no mesmo dia é caso de uso, não erro. `hora_inicio`/`hora_fim` já nascem no modelo mesmo sem efeito prático, para que a chegada do horário na aula (#106) não exija nova migration.

### Tabela `lista_espera`

| Campo | Tipo | Restrição |
|---|---|---|
| `id` | BIGINT | PK, auto-increment |
| `paciente_id` | BIGINT | NOT NULL, FK → `pacientes` |
| `dia_semana` | VARCHAR(20) | NOT NULL (`DayOfWeek` como string) |
| `hora_inicio` | TIME | NOT NULL |
| `hora_fim` | TIME | NOT NULL (posterior a `hora_inicio`) |
| `data_entrada` | TIMESTAMP | NOT NULL, definida pelo servidor |
| `observacao` | VARCHAR(500) | — |
| `ativo` | BOOLEAN | NOT NULL, default `true` |

A unicidade de `(paciente_id, dia_semana, hora_inicio, hora_fim)` entre as linhas ativas vive no índice parcial da `V37`, não na entidade: JPA não expressa predicado em `@UniqueConstraint`, e uma constraint total quebraria a reentrada na fila depois da remoção lógica.

`data_entrada` é `TIMESTAMP` e não `DATE` porque é a **única** fonte de ordem da fila: duas inscrições no mesmo dia precisam de desempate (`id` fecha o empate restante). Ela nunca é lida do corpo da requisição — o `ListaEsperaRequestDTO` sequer tem o campo —, senão o cliente escolheria a própria posição. A saída da fila é lógica (`ativo = false`) e não física, para preservar o registro de quem foi chamado a partir da lista; o contrato HTTP continua sendo `DELETE`, como pediu o frontend (#172).

### Índices

| Índice | Tabela / Coluna | Motivação |
|---|---|---|
| `idx_planos_paciente_id` | `planos(paciente_id)` | FK sem cobertura de índice composto existente |
| `idx_pagamentos_paciente_id` | `pagamentos(paciente_id)` | FK sem cobertura de índice composto existente |
| `idx_aulas_pagamento_id` | `aulas(pagamento_id)` | FK sem cobertura de índice composto existente |
| `idx_aulas_profissional_id` | `aulas(profissional_id)` | FK nullable; filtra aulas vinculadas a um profissional |
| `idx_pagamentos_status` | `pagamentos(status)` | Scheduler diário e relatório NFSE filtram por `PENDENTE`/`VENCIDO`/`PAGO` |
| `idx_pagamentos_data_vencimento` | `pagamentos(data_vencimento)` | Scheduler das 06:00 faz range scan diário nessa coluna |
| `idx_aulas_realizada` | `aulas(realizada)` | Relatório de pagamento de profissional filtra `realizada = true` |
| `idx_avaliacoes_fisioterapeuticas_paciente_id` | `avaliacoes_fisioterapeuticas(paciente_id)` | Listagem de avaliações por paciente |
| `idx_planos_tratamento_paciente_id` | `planos_tratamento(paciente_id)` | Listagem de planos de tratamento por paciente |
| `idx_sessoes_pilates_paciente_id` | `sessoes_pilates(paciente_id)` | Listagem de sessões por paciente |
| `idx_sessoes_pilates_data` | `sessoes_pilates(data)` | Busca e ordenação de sessões por data |
| `idx_notas_fiscais_emitidas_paciente` | `notas_fiscais_emitidas(paciente_id)` | Listagem de NFSEs por paciente e lookup do relatório de NFSE |
| `idx_password_reset_tokens_user_id` | `password_reset_tokens(user_id)` | Suporte a possíveis consultas administrativas/cleanup por usuário |
| `idx_refresh_tokens_user_id` | `refresh_tokens(user_id)` | FK; cobre o `ON DELETE CASCADE` e consultas por usuário |
| `idx_refresh_tokens_family_id` | `refresh_tokens(family_id)` | Revogação da família inteira (reuso, logout, troca de senha) |
| `idx_refresh_tokens_family_expires_at` | `refresh_tokens(family_expires_at)` | Limpeza diária das sessões vencidas pelo teto absoluto |
| `idx_bloqueios_agenda_periodo` | `bloqueios_agenda(data_inicio, data_fim)` | Única consulta da tabela: interseção com o período de `GET /bloqueios` |
| `idx_lista_espera_dia_hora` | `lista_espera(dia_semana, hora_inicio)` | Filtro de `GET /lista-espera`: dia da semana + interseção da faixa horária |
| `idx_lista_espera_paciente` | `lista_espera(paciente_id)` | FK usada pelo filtro `pacienteId` e pelo join que recorta pacientes inativos |
| `uk_sessoes_pilates_aula` | `sessoes_pilates(aula_id)` | `UNIQUE` (#246): uma aula tem no máximo uma sessão; sustenta o `409` de dois atendimentos simultâneos e serve à busca da sessão pela aula |
| `lista_espera_ativa_uidx` | `lista_espera(paciente_id, dia_semana, hora_inicio, hora_fim) WHERE ativo` | Único **parcial**: garante o `409` de duplicidade sob concorrência, que a checagem do service sozinha não sustenta. O predicado permite reentrar na fila após a remoção lógica |
> **Nota:** colunas `plano_dias_semana(plano_id)`, `pagamentos(plano_id)`, `aulas(paciente_id)` e `anamneses(paciente_id)` **não** possuem índice dedicado porque já são o prefixo esquerdo de índices compostos existentes ou possuem índice automático de constraint `UNIQUE`, que o PostgreSQL pode usar para buscas na coluna isolada.

---

## Regras de negócio

Consolidadas em [`regras-de-negocio.md`](regras-de-negocio.md), fonte única do assunto.

---

## Decisões de design

- **Soft delete**: `DELETE` não remove o registro — apenas seta `ativo = false`.
- **Atualização parcial via PUT**: DTOs de update têm todos os campos opcionais; o service só sobrescreve os campos não-nulos.
- **DTOs como records**: todos os DTOs de request e response são Java records.
- **Factory method**: `*ResponseDTO.from(Entity)` centraliza o mapeamento entidade → DTO.
- **Tratamento de erros**: toda resposta de erro é `application/problem+json` (RFC 9457, `ProblemDetail` do Spring Framework), com `type` estável do catálogo `TipoProblema`, `timestamp` e, em validação, a lista `campos` de `{campo, mensagem}` — o detalhe está em [`arquitetura.md`](arquitetura.md#tratamento-de-erros). Substituiu o corpo ad-hoc `{"erro": "..."}` (#99), que obrigava o frontend a interpretar mensagens em português para reagir a um erro. A troca foi feita sem período de convivência com o formato antigo: o `extrairMensagemErro` do frontend já lia `detail` antes de `erro`, então as mensagens continuam chegando ao usuário e ninguém lia `campos`. O `GlobalExceptionHandler` segue estendendo `ResponseEntityExceptionHandler` para preservar status e headers das exceções do Spring MVC; os 401/403 da autorização por URL são escritos pelo `ProblemaHttpWriter` no `SecurityConfig`, e o `/error` (firewall, exceção em filtro) é servido pelo `ProblemaErrorController` no lugar do `BasicErrorController` — antes o 401 saía com o corpo padrão do `/error` do Spring Boot. `@ResponseStatus` em exceções customizadas é respeitado, e 5xx nunca vazam detalhe interno.
- **Refresh token opaco e rotativo, não JWT**: o refresh precisa ser revogável (logout, reuso, troca de senha), e revogar exige estado no servidor de qualquer jeito; um token opaco com hash no banco dá isso sem um segundo segredo de assinatura. A rotação com família segue a recomendação do OAuth 2.0 Security BCP para clientes públicos (SPA): o reuso de um token já rotacionado denuncia o vazamento e derruba a cadeia. O access token continua JWT stateless e curto — revogá-lo exigiria consultar o banco a cada requisição, que é justamente o que o par curto/longo evita. A detecção de reuso tem uma tolerância de segundos para não derrubar sessões por retentativa de rede, e cada família tem teto absoluto para que a rotação não estenda uma sessão roubada indefinidamente.
- **Credencial dedicada ao scrape de métricas**: com o access token de 15 min, um JWT fixo no `prometheus.yml` deixou de ser viável. `APP_METRICS_SCRAPE_TOKEN` é um segredo estático aceito só em `/actuator/prometheus` (`MetricsScrapeTokenFilter`, `ROLE_METRICS`), comparado em tempo constante; vazá-lo expõe métricas, nunca dados de negócio nem outras rotas do Actuator.
- **Rate limit por IP em memória, X-Forwarded-For só de proxy confiável**: o limite por e-mail não pega credential stuffing (o atacante varia o e-mail), então os endpoints públicos de autenticação ganharam um balde por IP, mais folgado para não punir NAT. O estado continua no heap, como o por e-mail — com check-and-count atômico (`JanelaDeslizante`), para que concorrência não fure o limite: a aplicação roda em instância única e um Redis só para isso seria infraestrutura nova sem ganho hoje — a limitação está registrada em [`regras-de-negocio.md`](regras-de-negocio.md) e precisa ser revista antes de qualquer réplica. O IP é resolvido pela aplicação (`ClientIpResolver`), e não pelo `RemoteIpValve` do Tomcat (`server.forward-headers-strategy=native` com `server.tomcat.remoteip.*`), que faria o mesmo trabalho: a válvula trocaria o `getRemoteAddr()` da aplicação inteira por causa de um recurso só, configura proxies por regex em vez de CIDR e não é exercitada pelo MockMvc, então o comportamento ficaria sem teste de integração. Em ambos os casos a confiança é opt-in por lista explícita; aqui a confiança é opt-in por lista explícita, e o cabeçalho de quem não está nela é ignorado — confiar nele sem proxy seria entregar ao atacante a chave do limite.
- **Paginação pela autoconfiguração do Boot, sem `@EnableSpringDataWebSupport`**: o formato `{content, page:{...}}` vem de `spring.data.web.pageable.serialization-mode=via-dto`. A anotação fazia o mesmo, mas registrava o próprio `PageableHandlerMethodArgumentResolver` e desligava a `SpringDataWebAutoConfiguration`, então `spring.data.web.pageable.default-page-size` (`APP_PAGINACAO_TAMANHO_PADRAO`) era ignorado. Os controllers também trocaram `@PageableDefault(sort = ...)` por `@SortDefault`: o primeiro fixa `size=10` por conta própria. `PaginacaoPadraoControllerTest` e `PaginacaoPropriedadesTest` guardam as duas coisas.
- **Listagens por paciente paginadas, sem período de convivência** (#100): pagamentos, aulas, sessões, avaliações, reavaliações, planos de tratamento e NFS-e trocaram o array por `Page` no mesmo formato de `/pacientes`, numa mudança casada com o frontend, como na troca de formato de erro da #99. A alternativa de responder array sem `page`/`size` e página com eles deixaria a mesma rota com dois contratos no OpenAPI. A ordenação padrão vai do mais recente para o mais antigo (as aulas antes saíam da mais antiga: com paginação, a primeira página seria a de anos atrás). Os campos aceitos em `sort` são uma lista fechada por serviço, e `id` entra sempre como último critério (`PaginacaoGuard`): sem a lista, um campo desconhecido viraria `500`; sem o desempate, registros da mesma data trocariam de página. As consultas com `JOIN FETCH` declaram `countQuery`, e as aulas projetam direto no DTO, como a agenda, para não arrastar a cadeia EAGER `pagamento → plano → diasSemana`. As evoluções ficaram de fora porque a decisão da #158 continua de pé: nenhum gatilho dela foi atingido.
- **Controllers paginados devolvem `PagedModel<T>`, não `Page<T>`**: o JSON é o mesmo — é o `PagedModel` que o modo `via-dto` já serializava —, mas com `Page<T>` o springdoc publicava um único `PagedModel` com `content: object[]`, e o contrato não dizia o tipo dos itens. Com o tipo explícito no retorno, cada rota ganha seu `PagedModel<Dto>`. Vale para todas as listagens paginadas, não só as da #100; `OpenApiPaginacaoContratoTest` guarda isso. Os serviços seguem devolvendo `Page`, que é o que os repositórios produzem.
- **Nulos no fim só nas consultas JPQL**: `sort=horario,desc` abria a página de sessões com as que não têm horário, porque o PostgreSQL usa `NULLS FIRST` em `desc`. O `PaginacaoGuard.comNulosNoFimEDesempatePorId` marca cada critério com `nullsLast`, mas só serve para `@Query`: na Criteria API (consultas derivadas e `Specification`) o Spring Data recusa precedência de nulos com `UnsupportedOperationException`. Por isso pagamentos usa `comDesempatePorId`, sem `nullsLast`, e pode, porque todos os seus campos ordenáveis são obrigatórios. Um campo anulável que entre na lista de pagamentos vai exigir mover a consulta para JPQL.
- **`LocalTime` é `string`/`time` no OpenAPI, por configuração global**: o springdoc descrevia o tipo como o objeto `{hour, minute, second, nano}` em sessões, bloqueios de agenda e lista de espera, embora o JSON traga `"09:00:00"`. Em vez de um `@Schema` por campo, o `OpenApiConfig` troca o schema do tipo com `SpringDocUtils.replaceWithSchema`, de modo que um `LocalTime` novo já nasce certo. `OpenApiHorarioContratoTest` guarda isso.
- **Horário da aula: um por plano, duração fixa e capacidade por profissional** (#106): o plano ganhou um único `horario`, copiado para as aulas na geração, em vez de um horário por dia da semana — a alternativa trocaria a coleção `diasSemana` por pares dia/hora e quebraria o contrato do plano, para um caso (aluno que treina em horários diferentes na semana) que a remarcação já cobre aula a aula. A aula guarda só o início; a duração é uma configuração (`app.agenda.duracao-aula-minutos`), não uma coluna, porque o estúdio não varia a duração por aula. A regra de conflito é capacidade por profissional (`app.agenda.capacidade-por-horario`), e não exclusividade como a issue propunha: no pilates um profissional atende a turma inteira. A constraint `(paciente_id, data)` ficou como estava, mantendo uma aula por dia por paciente e a colisão da remarcação (#170) intacta. Sem constraint de banco possível para a capacidade, a checagem serializa por lock pessimista no profissional.
- **Horário do estúdio, não da JVM, nos registros exibidos sem conversão**: `registradoEm` dos contatos de cobrança é gravado com um `Clock` no fuso `app.fuso-horario` (`America/Sao_Paulo`), porque o frontend mostra a hora como veio e o container roda em UTC. As datas de auditoria (`EntidadeAuditavel`) seguem o mesmo fuso, pelo `DateTimeProvider` do `JpaAuditingConfig` (#109). Os demais `LocalDateTime.now()` fora da auditoria — `dataEntrada` da lista de espera, preferências, tokens e a foto postural — continuam no fuso da JVM; migrá-los é decisão à parte.
- **Locking otimista com versão enviada pelo cliente, e checagem explícita** (#101): o `@Version` sozinho só pega a corrida entre a leitura e o flush de uma mesma transação — a edição concorrente real nasce minutos antes, no `GET` de cada recepcionista. Por isso a `version` vai e volta no contrato e o `VersaoGuard` a compara com a do registro. A comparação é explícita porque atribuir a versão do cliente à entidade gerenciada não funciona: o Hibernate ignora a alteração manual do campo `@Version` e usa a que carregou. Os updates gravam com `saveAndFlush` para a resposta já sair com a versão incrementada; sem o flush ela levaria a antiga e o save seguinte do mesmo cliente tomaria `409`. Versão ausente é aceita (modo legado) em vez de recusada: recusar exigiria deploy casado com o frontend em todas as telas de edição de uma vez, e o modo legado mantém o comportamento anterior até lá.
- **Indicadores do dashboard sem backfill e sem filtro de paciente ativo** (#202): a evasão precisava de datas que o modelo não guardava, então a `V41` criou `data_cadastro` e `data_inativacao` em `pacientes` e as deixou nulas nas linhas existentes. Preencher com a data do deploy inventaria um pico de cadastros e de evasão nesse mês, e não há fonte para a data real; a série de pacientes começa a valer a partir da migration, e o OpenAPI avisa disso. Pela mesma razão de fidelidade ao passado, as séries de aulas e o ranking por profissional não aplicam o filtro `paciente.ativo = true` que o `/dashboard/resumo` e as demais consultas de aulas usam: no histórico, inativar um paciente hoje apagaria aulas que de fato aconteceram. As séries saem em um único `/dashboard/indicadores` porque compartilham o parâmetro `meses` e a tela; o ranking ficou separado porque tem período próprio (`inicio`/`fim`). As agregações são `group by extract(year/month ...)` no banco, e o service só completa os meses sem linha com zero.
- **Relatório financeiro reusa o relatório de repasse, um profissional por vez** (#108): o repasse do consolidado é a soma dos `ProfissionalService.gerarRelatorioPagamento` de cada profissional com aula realizada no período, não uma consulta agregada própria. Duas regras de repasse — uma por profissional, outra consolidada — acabariam divergindo, e o critério de aceite é justamente que as duas batam. O custo é uma consulta por profissional, irrelevante no tamanho do estúdio; se um dia pesar, a saída é uma consulta única que devolva as aulas de todos e passe pelo mesmo cálculo. A receita fica no regime de caixa (`dataPagamento`), como o dashboard, e o repasse no dia da aula, como o relatório individual: misturar os dois critérios num mês isolado é aceito e documentado em [`regras-de-negocio.md`](regras-de-negocio.md#relatório-financeiro-consolidado).
- **Aula e sessão vinculadas, não fundidas** (#246): a aula (agenda e financeiro) e a sessão com a evolução (prontuário) eram cadastros sem ligação, e o profissional criava a sessão à parte, com o mesmo paciente e a mesma data — daí o relatório de aulas sem evolução casar os dois por paciente + data. Fundir as tabelas numa entidade só daria um registro único, mas misturaria ciclos de vida diferentes: a aula nasce do pagamento, conta no pacote, no repasse e na frequência, e só existe para quem tem plano; a sessão é documento clínico, existe sem aula (avaliação, reposição fora da agenda) e não pode sumir com uma mudança financeira. A migração de dados também seria arriscada, porque a correspondência antiga é ambígua quando há duas sessões no dia. Por isso a sessão ganhou `aula_id` (anulável e único), o atendimento (`POST /aulas/{id}/atendimento`) cria a sessão já vinculada, e a experiência fica unificada na tela sem mexer no modelo financeiro. O vínculo fica do lado da sessão, e não como `@OneToOne` inverso na aula: o lado inverso não é LAZY sem instrumentação de bytecode, e cada aula carregada buscaria a sessão. As respostas de aula leem `sessaoId`/`temEvolucao` por `LEFT JOIN` nas consultas projetadas e por uma consulta em lote nas montadas a partir da entidade. As sessões existentes foram vinculadas pela V50 só quando a correspondência era inequívoca; o relatório usa o vínculo quando existe e cai para paciente + data nas demais. O atendimento fica com `ADMIN` e `PROFISSIONAL`, a interseção da agenda (realizar a aula) com o prontuário (registrar a evolução).
- **Opções da avaliação em enums, gravadas como texto em `text[]`/`jsonb`** (#248): as listas são enums Java com `rotulo` e `ativa`, e `CampoOpcoesAvaliacao` liga cada campo ao seu enum — é dele que saem o catálogo `GET /avaliacoes/opcoes` e a validação da escrita, então o que o FE oferece e o que a API aceita não divergem. Uma tabela de opções no banco permitiria editar sem deploy, mas a tela de administração ficou fora de escopo e a clínica muda as listas raramente; trocar depois é localizado. Seleção múltipla vai em coluna `text[]` (`@JdbcTypeCode(SqlTypes.ARRAY)` em `List<String>`, que o Hibernate 7 mapeia nativamente, inclusive no H2 dos testes), em vez de `@ElementCollection`: uma tabela por campo × três entidades seriam ~10 tabelas e um SELECT extra por coleção a cada leitura, e o `text[]` continua consultável (`'HERNIA_DE_DISCO' = ANY(condicoes_saude)`) e indexável com GIN. Os testes funcionais são pares teste/resultado e foram para `jsonb`. A entidade guarda o `name()` como `String`, não o enum: a validação acontece na escrita, e a leitura nunca quebra se uma constante sumir por engano. A regra para evoluir é nunca apagar nem renomear uma constante — aposentar com `ativa = false`, que continua aceita na escrita para que a edição de um registro antigo não falhe. Os campos do exame físico são um `@Embeddable` (`ExameFisicoOpcoes`) comum à avaliação e à reavaliação, com os mesmos nomes de coluna, para que as duas sejam comparáveis campo a campo. Onde o nome do contrato colidia com um campo de texto livre que precisa continuar (`nivelAtividadeFisica` e `objetivos` da anamnese; `equilibrio`, `coordenacaoMotora` e `padraoRespiratorio` da avaliação), o campo estruturado ganhou o sufixo `Opcao`/`Opcoes`; o catálogo publica o nome real em `campo` e o do texto livre em `campoComplemento`. A seleção única é limpa com texto vazio porque, no PUT parcial, `null` significa "não mexer".
- **Configuração fiscal em linha única, com `PUT` integral e versão obrigatória** (#302): os dados da NFS-e do estúdio são um só conjunto, então a tabela tem `CHECK (id = 1)` em vez de uma lista de perfis. Virar propriedade de ambiente evitaria a tabela, mas exigiria deploy para trocar uma alíquota. O `PUT` substitui tudo, diferente dos demais, porque a tela edita o formulário inteiro e apagar um opcional precisa ser possível. O `GET` sem cadastro responde `204`, e não `404`, para a tela distinguir "ainda não configurado" de rota inexistente. Os códigos são `VARCHAR` validados por expressão regular, não enums: a Receita muda os domínios a cada nota técnica, e um valor novo pede só ajustar a validação.
- **Nota por pagamento na mesma tabela, com cópia dos dados** (#303): rascunho e nota emitida ficam em `notas_fiscais_emitidas`, em vez de uma tabela nova, porque `notaAnteriorEmitida` e a listagem por paciente precisam ver as duas origens. A nota guarda cópia de tudo, inclusive do prestador, e não referências ao cadastro: um documento fiscal não pode mudar porque o paciente trocou de endereço. As regras ficam num só lugar (`NotaFiscalValidador`), que alimenta as pendências da consulta e o `422` da emissão, para a tela não liberar o que a API recusaria. O rascunho aceita valor inválido de propósito, para ninguém perder o que digitou. O `emitir` recebe a nota inteira, e não só o número: se o cadastro mudar entre a consulta e a emissão, fica registrado o que a pessoa conferiu. As gravações travam o pagamento (`findByIdForUpdate`), então dois primeiros salvamentos simultâneos terminam em `200` e `409`, sem depender da colisão no índice.
- **DDL via Flyway**: `spring.jpa.hibernate.ddl-auto=validate` — o Flyway gerencia o schema; o Hibernate apenas valida.
- **Deploy pela Railway, sem registry de imagens** (#103): a issue propunha publicar a imagem no GHCR e subir a produção por `docker compose` a partir dela, para que o que roda fosse o que a CI testou e houvesse rollback rápido. A produção, porém, roda na Railway, que builda o `Dockerfile` do commit e já cobre os dois pontos: *Wait for CI* segura o deploy até a CI passar, e o rollback do painel reaproveita a imagem do deploy anterior. Publicar no GHCR só faria sentido trocando a fonte do serviço para imagem, o que traria pacote, tag e credencial para gerir sem ganho real; a diferença que sobra — a Railway rebuildar a partir do mesmo commit em vez de reusar o artefato da CI — é pequena com um `Dockerfile` determinístico. A configuração do serviço vive no painel, e o que ela precisa ter está em [`deploy.md`](deploy.md#produção--railway).
- **Papéis de negócio por URL, com `denyAll` no fim** (#131): o `USER` genérico virou `PROFISSIONAL`, `RECEPCAO` e `FINANCEIRO`, acumuláveis — a fisioterapeuta que também cuida do financeiro precisa dos dois, e sem acúmulo a única saída seria dar `ADMIN` a ela —, e a regra padrão deixou de ser `authenticated()`. A autorização continua toda no `SecurityConfig`, sem `@EnableMethodSecurity`: as regras são por área (prefixo de URL), o arquivo já concentrava as exceções de ADMIN e uma matriz num lugar só é mais fácil de revisar que anotações espalhadas por 20 controllers. O `denyAll` final faz o esquecimento falhar fechado — controller novo responde `403` até ganhar regra. Os `USER` existentes foram para `RECEPCAO`, o papel de equipe sem prontuário, porque errar para menos acesso só custa uma promoção pelo admin, e errar para mais expõe dado de saúde. `PACIENTE` entra no enum com `visivel = false` como reserva para a #173, que vai precisar de autorização por *ownership*, não só por papel
- **Aulas na criação da cobrança, não na confirmação** (#284): gerar só no `PAGO` deixava fora da agenda quem treina antes do vencimento, e a vaga parecia livre. A cobrança anterior à mudança continua gerando na confirmação, sem migration. O ajuste de pacote altera as aulas existentes em vez de apagar e gerar tudo de novo, o que perderia remarcações, trocas de profissional e confirmações.
- **Forma de pagamento opcional na confirmação, por ora** (#215): a forma entrou no corpo do `PATCH /pagamentos/{id}/pagar`, e não no `POST /pagamentos`, porque a cobrança é gerada pelo scheduler sem saber como o paciente vai pagar — a forma só vira fato na confirmação. Ela nasce opcional para não quebrar o frontend publicado, que manda só `{ "dataPagamento" }`; exigir já obrigaria um deploy casado com a carlessopilatesfe#132. Quando a #132 estiver publicada, a forma passa a ser obrigatória na confirmação (`@NotNull` no DTO e `@Valid` na rota). A coluna continua anulável mesmo depois disso: os pagamentos confirmados antes da #215 não têm forma e não há fonte para reconstruí-la.
- **Transações de leitura**: métodos de consulta nos services usam `@Transactional(readOnly = true)` para evitar flush desnecessário e permitir otimizações de conexão.
- **Autoria com o e-mail do usuário, sem FK e sem renomear as datas** (#109): o autor gravado é o principal que o `JwtAuthenticationFilter` já põe no `SecurityContext` — o e-mail —, então o `AuditorAware` não consulta o banco a cada escrita. Gravar o id exigiria essa consulta e um join para exibir; uma FK para `users` faria a autoria depender do usuário continuar existindo, e o registro de quem alterou um prontuário não pode sumir com ele. As colunas `data_criacao`/`data_atualizacao` existentes foram reaproveitadas, e os campos JSON mantiveram os nomes, porque o frontend os lê e separa pelo nome nos formulários do prontuário; a autoria entrou só como campos novos. `modifyOnCreate = false` preserva o contrato anterior de `dataAtualizacao` nula até a primeira alteração. O histórico de valores (Envers) ficou para uma issue futura.
- **Indicador de saúde de mail desligado enquanto não houver SMTP**: o starter de mail no classpath registra o `MailHealthIndicator` por padrão. Sem SMTP contratado (`spring.mail.host` vazio), ele falha continuamente e derruba o `/actuator/health` agregado para `DOWN`, ainda que app e banco estejam sãos — os probes seguem `UP` porque usam grupos restritos. Por isso `management.health.mail.enabled=false` é declarado uma vez no `application.properties` principal, valendo para todos os perfis; o `application.properties` de teste repete a chave porque sombreia o principal no classpath, e o `MailHealthPropriedadesTest` guarda essa duplicação obrigatória. Ao contratar SMTP, reative com `=true` no perfil desejado e ajuste o teste junto. O healthcheck externo deve apontar para `/actuator/health/readiness` — ver [`operacao.md`](operacao.md).
- **Spring Boot 3.5 e springdoc 2.10** (#93): a linha 3.4 saiu do suporte OSS, então o parent foi para a última 3.5.x e o springdoc para a versão compilada contra ela (a linha 3.x do springdoc é do Boot 4). A troca de versão não exigiu mudança de comportamento, só a remoção do que a 3.5 marcou como obsoleto: o `DaoAuthenticationProvider` recebe o `UserDetailsService` no construtor, os filtros opcionais de pacientes e profissionais devolvem `Specification.unrestricted()` no lugar de `Specification.where(null)` (que sai no Spring Data 4), o `GlobalExceptionHandler` lê `getParameterValidationResults()` e o teste de atomicidade de pagamento usa `@MockitoSpyBean`. Saiu também `spring.mvc.throw-exception-if-no-handler-found`: desde o Boot 3.2 a propriedade é ignorada, porque o `DispatcherServlet` já lança `NoHandlerFoundException` por padrão — o 404 em `problem+json` continua vindo do `spring.web.resources.add-mappings=false`. O BOM da 3.5 traz o Testcontainers 1.21.4, que negocia a versão da API com Docker Engine recente; o contorno `-Dapi.version=1.44` no `mvn verify` deixou de ser necessário.
- **Runtime em tag fixada da linha 21 LTS** (#225): o `Dockerfile` usa `eclipse-temurin:21.0.13.1_2-jre-alpine` em vez da tag flutuante `21-jre-alpine`. O motivo imediato foi a CVE-2026-114938 (heap overflow no JIT do HotSpot, CVSS 8.1, corrigida no 21.0.13.1): com a tag flutuante, a correção dependeria de a Railway não reaproveitar a camada da imagem antiga em cache, e o histórico do git não mostraria quando ela entrou. A tag fixada também dá ao Dependabot o que propor, mas ele passou a ignorar os majors do `eclipse-temurin`, porque o major é a linha da JDK: a #226 trocou `21-jre-alpine` por `24-jre-alpine` como se fosse um bump comum e levou a produção para o JDK 24.0.2, não-LTS e sem atualizações desde setembro de 2025. A JDK de runtime acompanha a do build (`maven:3.9-eclipse-temurin-21`) e a da CI (`setup-java` 21), e uma troca de linha, como para o 25 LTS, é decisão à mão e mexe nos três lugares juntos.
- **OpenPDF na linha 3.x, não na 4.x** (#287): a 4.0.0 proposta pelo Dependabot é compilada para Java 25 (class file 69) e não carrega na JDK 21 do projeto, nem trocando os imports. A 3.0.8 é a última linha compilada para Java 21, mas desde a 3.0 o OpenPDF publica as classes em `org.openpdf.*` em vez de `com.lowagie.*`, então o salto a partir da 1.3.34 trocou os imports dos cinco exportadores de PDF e dos seus testes. A API usada (`Document`, `PdfPTable`, `PdfWriter`, eventos de página, `PdfReader`/`PdfTextExtractor` nos testes) não mudou além do pacote. Os 19 PDFs gerados pelos testes dos exportadores saíram idênticos pixel a pixel nas duas versões; a única diferença visível é o cabeçalho, que passou de PDF 1.5 para 2.0, o padrão da 3.x. O Dependabot ignora as versões `>= 4.0.0` do `openpdf`; ir para a 4.x depende da troca de linha da JDK, decidida à mão como a do runtime.
- **Spring Boot 4.1 e springdoc 3.2** (#214): a 3.5 foi a ponte (#93) e o salto para a 4.x foi feito em commits separados por assunto, para que um bisect aponte a etapa culpada. O que pediu decisão:
  - **Flyway pelo starter**: no Boot 4 a autoconfiguração saiu do módulo base, e o `flyway-core` avulso continuaria compilando com as migrations paradas e nenhum erro na subida. O `spring-boot-starter-flyway` a traz de volta; o `flyway-database-postgresql` continua. Os testes com Testcontainers rodam com `ddl-auto=validate`, então um Flyway inativo derrubaria a suíte em vez de passar em silêncio.
  - **Starters modulares, sem o `-classic`**: o Boot oferece `spring-boot-starter-classic`/`-test-classic` para migrar sem mexer em dependências, mas eles trazem todos os módulos de volta e só adiam a troca. O `pom.xml` declara o que a aplicação usa (`webmvc`, `flyway`) e os pares `-test` dos slices (`webmvc-test`, `data-jpa-test`, `flyway-test`, `security-test`, `actuator-test`).
  - **Jackson 3 no código, Jackson 2 só no JJWT**: o `ObjectMapper` injetado passou a ser o `JsonMapper` do Jackson 3 (`tools.jackson`). O `jjwt-jackson` 0.13.0, a última versão publicada, só existe para o Jackson 2 e instancia o próprio mapper, sem depender do bean do Spring; ficou como está. Trocá-lo pelo `jjwt-gson` acrescentaria uma biblioteca de JSON para tirar uma que o swagger-core do springdoc mantém no classpath de qualquer jeito.
  - **Padrões do Jackson 3, menos a ordem alfabética**: em vez de `spring.jackson.use-jackson2-defaults=true`, que devolveria todos os padrões antigos, a aplicação adota os do Jackson 3 — enums por `toString()` e `null` em primitivo recusado não alteram nada aqui, porque nenhum enum sobrescreve `toString()` e nenhum DTO de entrada tem campo primitivo. A exceção é `spring.jackson.mapper.sort-properties-alphabetically=false`: os records já saem na ordem de declaração, mas o `ProblemDetail` passaria a começar por `detail`.
  - **`type` explícito no `about:blank`**: o `ProblemDetail` do Spring Framework 7 nasce sem `type`, e os status fora do catálogo deixariam de trazer o campo no JSON. A RFC trata a ausência como `about:blank`, mas o contrato publicado diz que o campo vem, então `Problemas.doStatus` o preenche.
  - **Contrato OpenAPI**: o `/api-docs` gerado antes e depois só difere no schema `ProblemDetail`, que deixou de marcar `title`, `detail`, `instance` e `properties` como anuláveis (o Spring 7 trocou as anotações de nulidade pelas do JSpecify, que o swagger-core não lê). Esse schema só aparece na rota interna `/error`; as rotas de negócio usam o schema `Problema` do `OpenApiConfig`, que não mudou.
  - **Sem mudança no `SecurityConfig`**: a DSL já era a de lambdas e o `DaoAuthenticationProvider` já recebia o `UserDetailsService` no construtor desde a #93. Os padrões de URL são compatíveis com o `PathPatternRequestMatcher`, que virou o padrão do Spring Security 7.
- **Aula reservada como "realizada sem atendimento", com valor base por aula** (#263): a reserva de horário reaproveita o modelo da aula de feriado (#244) — `realizada = true` e um marcador próprio (`reservada`) —, porque os efeitos que a clínica pediu (consome o pacote, gera repasse, não é falta) já eram os do feriado. A diferença é que a reservada ocupa a vaga: a contagem de capacidade (`countConcorrentesDoProfissional`) conta toda aula com profissional e horário, realizada ou não, e a geração e a troca de profissional passam pela checagem de vaga para ela, como para a aula normal. O repasse, que dividia o valor do pagamento igualmente pelas aulas, daria a média numa cobrança mista (R$ 355 ÷ 8 em vez de R$ 50 e R$ 35); a alternativa de calcular o peso na hora do relatório faria a conversão de uma aula mudar retroativamente o repasse das outras. Por isso cada aula guarda a sua parte (`valor_base`) na geração, e a conversão só soma o complemento à aula convertida. As aulas anteriores à V57 ficaram sem valor base e no cálculo antigo, para não reescrever repasses de meses fechados. O complemento é um `Pagamento` com `tipo = COMPLEMENTO`, e não uma tabela nova, para entrar sem mudança nos relatórios de recebimentos, financeiro e NFS-e, que já leem os pagamentos `PAGO`.
- **Exclusão física de cobrança em aberto, com a geração automática desligada** (#271, #272): a cobrança `PENDENTE`/`VENCIDO` ainda não tem aulas, repasse nem NFS-e, então apagá-la não deixa nada órfão além dos contatos de cobrança, que vão junto. Um status `CANCELADO` guardaria o registro, mas obrigaria a filtrá-lo em todas as listagens, relatórios e no XLSX e exigiria migration, para um caso que é sempre erro de lançamento. O obstáculo era o scheduler: apagar a última cobrança de um plano ativo faria a renovação voltar no dia seguinte. Como a clínica preferiu, depois da virada, lançar a renovação à mão, a geração foi desligada pela própria configuração (`cron-cobrancas-futuras = -`, o `Scheduled.CRON_DISABLED` do Spring), sem apagar o código, e religá-la é só definir a variável. O cron de `VENCIDO` continua sem aceitar `-`. A cobrança `COMPLEMENTO` não é apagada porque o valor dela já compõe o `valor_base` da aula convertida.

---
