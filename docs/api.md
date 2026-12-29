# API REST

Base URL: `http://localhost:8080`

Os schemas de request e response são gerados pelo **springdoc-openapi** e ficam disponíveis no
[Swagger UI](http://localhost:8080/swagger-ui.html) (`/api-docs` para o JSON). Este documento cobre o que o
OpenAPI não expressa: o mapa de rotas, os contratos de relatório e as regras de preenchimento que não estão
no schema.

> No perfil `prod` a documentação OpenAPI fica desabilitada (`springdoc.*.enabled=false`) e essas rotas
> retornam `404`, para não expor o mapa da API. Este arquivo é a referência nesse cenário.

## Locking otimista (`version`)

Pacientes, profissionais, anamneses, avaliações fisioterapêuticas, planos de tratamento, sessões, evoluções de
sessão, reavaliações, usuários, preferências do usuário e faixas de disponibilidade dos profissionais trazem
`version` na resposta e aceitam `version` no corpo do update (`PUT /pacientes/{id}`, `PUT /profissionais/{id}`,
`PUT /disponibilidades/{id}`, `PUT /anamneses/{id}`,
`PUT /avaliacoes-fisioterapeuticas/{id}`, `PUT /planos-tratamento/{id}`, `PUT /sessoes/{id}`,
`PUT /evolucoes-sessao/{id}`, `PUT /reavaliacoes/{id}`, `PUT /users/{id}` e `PUT /users/me/preferencias`).

- O cliente devolve no update a `version` que recebeu no `GET`. Se o registro mudou nesse meio-tempo, a resposta
  é `409` com `type` `concurrent-modification`: recarregue o registro e reaplique a edição sobre o estado novo.
- A resposta de um update bem-sucedido já traz a `version` incrementada — use-a no próximo save, sem novo `GET`.
- **Modo legado:** update sem `version` (ou com `null`) segue sem a checagem, como antes da #101. É temporário,
  até o frontend passar a enviá-la; ver [`regras-de-negocio.md`](regras-de-negocio.md#locking-otimista).
- `GET /users/me/preferencias` de quem nunca salvou devolve os padrões com `version: null`; o primeiro save
  também vai sem versão.
- `PUT /api/configuracao-fiscal` não tem modo legado: com a configuração já cadastrada, omitir `version` também é `409`.
  O mesmo vale para as gravações de [`/api/nfse/pagamentos`](#nota-de-cada-pagamento); só o `DELETE` do rascunho aceita omiti-la.

## Autoria (`criadoPor` / `alteradoPor`)

As respostas dos dados clínicos — anamnese, avaliação fisioterapêutica, análise postural, plano de tratamento,
sessão, evolução de sessão e reavaliação — trazem, ao lado de `dataCriacao` e `dataAtualizacao`:

- `criadoPor`: e-mail de quem criou o registro, ou `system` para processos automáticos;
- `alteradoPor`: e-mail de quem fez a última alteração, `null` enquanto não houver alteração.

Os quatro campos são só de leitura: enviados no request, são ignorados. `dataCriacao` e `dataAtualizacao` mantêm os
nomes e o formato de antes da #109, porque o frontend depende deles. Registros anteriores à auditoria vêm com autor
`null`. As regras de preenchimento estão em [`regras-de-negocio.md`](regras-de-negocio.md#auditoria-de-criação-e-alteração).

## Autenticação

| Método | Endpoint | Acesso | Descrição |
|---|---|---|---|
| `POST` | `/auth/login` | Público | Valida e-mail/senha e retorna `accessToken` (JWT, 15 min por padrão) e `refreshToken` (opaco, 7 dias por padrão). Retorna `429` após 5 tentativas falhas em 15 min para o mesmo e-mail ou 20 tentativas falhas em 15 min a partir do mesmo IP (com qualquer e-mail) |
| `POST` | `/auth/refresh` | Público | Recebe `refreshToken` e devolve um novo par `accessToken` + `refreshToken` (mesmo corpo do login); o token apresentado deixa de valer. Retorna `401` para token inválido, expirado, revogado, já utilizado (o reuso fora da tolerância de 10 s revoga toda a sessão daquele login), emitido há mais tempo que o teto da sessão (30 dias desde o login) ou emitido antes da última troca de senha |
| `POST` | `/auth/logout` | Público | Recebe `refreshToken` e encerra a sessão daquele login (todos os refresh tokens da cadeia). Sempre `204`, mesmo para token desconhecido ou já revogado. O `accessToken` em uso segue válido até expirar |
| `POST` | `/auth/forgot-password` | Público | Solicita redefinição de senha por e-mail. Sempre retorna `200` com mensagem genérica, mesmo se o e-mail não existir (evita enumeração de usuários). Retorna `429` após 5 solicitações em 15 min para o mesmo e-mail ou 20 solicitações em 15 min a partir do mesmo IP |
| `POST` | `/auth/reset-password` | Público | Redefine a senha a partir de `token`, `novaSenha` (mín. 8 caracteres) e `confirmacaoNovaSenha`. Retorna `422` para token inválido, expirado, já utilizado ou confirmação divergente |
| `GET` | `/users/me` | Autenticado | Retorna dados seguros do usuário autenticado, com `profissionalId` e `profissionalNome` do profissional vinculado (nulos sem vínculo) |
| `PUT` | `/users/me/senha` | Autenticado | Troca a própria senha informando `senhaAtual`, `novaSenha` (mín. 8 caracteres) e `confirmacaoNovaSenha`. Retorna `422` para senha atual incorreta, confirmação divergente ou reuso da senha atual. Access e refresh tokens emitidos antes da troca deixam de valer |
| `GET` | `/users/me/preferencias` | Autenticado | Retorna as preferências do usuário autenticado (idioma, tema e notificações). Usuário sem preferências salvas recebe os valores padrão |
| `PUT` | `/users/me/preferencias` | Autenticado | Atualiza as preferências do usuário autenticado. Valida `idioma` (`PT_BR`, `EN_US`, `ES_ES`) e `tema` (`CLARO`, `ESCURO`); valores inválidos retornam `400` |
| `POST` | `/users` | `ADMIN` | Cria usuário com um ou mais papéis em `roles` (`ADMIN`, `PROFISSIONAL`, `RECEPCAO`, `FINANCEIRO`). Lista vazia retorna `400`; papel reservado (`PACIENTE`), `422`. `profissionalId` opcional vincula o usuário ao cadastro de profissional ([regras](regras-de-negocio.md#vínculo-com-o-profissional)) |
| `GET` | `/users` | `ADMIN` | Lista usuários cadastrados sem expor senha |
| `GET` | `/users/roles` | `ADMIN` | Lista as roles disponíveis (`value` e `label`) para uso em formulários administrativos. `PACIENTE`, reservada para o portal do paciente (#173), não aparece |
| `GET` | `/users/{id}` | `ADMIN` | Busca usuário por ID |
| `PUT` | `/users/{id}` | `ADMIN` | Atualiza nome, e-mail, senha e papéis. `roles`, quando enviado, substitui o conjunto inteiro. Admin não pode alterar os próprios papéis nem tirar `ADMIN` do último ADMIN ativo. `profissionalId` vincula a um profissional (ausente: inalterado); para remover o vínculo use a rota abaixo |
| `PATCH` | `/users/{id}/profissional` | `ADMIN` | Define ou remove o profissional vinculado: corpo `{"profissionalId": 7}`, ou `null` para remover. Campo ausente, `400`; usuário ou profissional inexistente, `404`; profissional já vinculado a outro usuário, `409`; usuário sem o papel `PROFISSIONAL` ou profissional inativo, `422` |
| `PATCH` | `/users/{id}/inativar` | `ADMIN` | Inativa usuário (soft delete) e responde `204`. Admin não pode inativar a própria conta nem o último ADMIN ativo (`422`); id inexistente, `404` |
| `PATCH` | `/users/{id}/ativar` | `ADMIN` | Reativa usuário e responde `204`, inclusive se ele já estiver ativo (idempotente); id inexistente, `404` |
| `DELETE` | `/users/{id}` | `ADMIN` | **Deprecated** (`deprecated: true` no OpenAPI): use `PATCH /users/{id}/inativar`, com as mesmas regras e respostas. Mantida por compatibilidade |
| `GET` | `/admin/health` | `ADMIN` | Endpoint inicial administrativo |

As demais rotas de negócio exigem `Authorization: Bearer <accessToken>`. Tokens ausentes, inválidos, expirados ou emitidos antes da última troca/redefinição de senha retornam `401 Unauthorized` — ao receber `401` por expiração, o cliente chama `POST /auth/refresh` e repete a requisição com o novo `accessToken`; usuário autenticado sem o papel da rota recebe `403 Forbidden` (matriz abaixo).

### Autorização por papel

`ADMIN` acessa todas as áreas. Os demais papéis acessam só as marcadas; fora delas a resposta é `403`. Um usuário
pode acumular papéis e acessa a soma das áreas deles — `RECEPCAO` + `FINANCEIRO` abre agenda e NFSe, mas não o
prontuário. As respostas de usuário (`/users`, `/users/me` e o `user` do login) trazem `profissionalId`/`profissionalNome` do profissional vinculado e `roles` como lista, na ordem
da tabela abaixo. Rota que o
`SecurityConfig` não cita é negada a todos, inclusive ao `ADMIN` (`denyAll`).

| Rotas | `PROFISSIONAL` | `RECEPCAO` | `FINANCEIRO` |
|---|---|---|---|
| `/anamneses`, `/avaliacoes-fisioterapeuticas`, `/avaliacoes-posturais`, `/evolucoes-sessao`, `/reavaliacoes`, `/planos-tratamento`, `GET /avaliacoes/opcoes` | ✓ | | |
| `/pacientes` | ✓ | ✓ | ✓ |
| `GET /tomadores` (leitura); escrita em `/tomadores` | ✓ (só leitura) | ✓ | ✓ |
| `/aulas`, `/sessoes`, `/lista-espera` | ✓ | ✓ | |
| `/aulas/{id}/atendimento` (#246: agenda e prontuário juntos) | ✓ | | |
| `/pacientes/{id}/pontos-dor` (#249: histórico de prontuário debaixo de `/pacientes`) | ✓ | | |
| `/pacientes/{id}/prontuario/pdf` (#250) | ✓ | | |
| `GET /bloqueios` (e `/ocorrencias`) | ✓ | ✓ | ✓ |
| Escrita em `/bloqueios` de **profissional** (#274; o `PROFISSIONAL` só na própria agenda) | ✓ | ✓ | |
| `/recados` (#277; `DELETE` só do autor ou do `ADMIN`) | ✓ | ✓ | ✓ |
| `/planos`, `/pagamentos` (exceto as rotas só de `ADMIN`) | | ✓ | ✓ |
| `/api/relatorios/pacientes` (JSON, PDF e XLSX) | | ✓ | |
| `/api/relatorios/frequencia` (JSON e XLSX) | | ✓ | |
| `/api/relatorios/ocupacao` | | ✓ | |
| `/api/relatorios/planos-sem-cobranca` (JSON e XLSX) | | ✓ | ✓ |
| `/api/nfse/pagamentos`, `/api/nfse-emitidas`, `/api/relatorios/nfse`, `/api/relatorios/financeiro`, `/api/relatorios/recebimentos` | | | ✓ |
| `GET /api/configuracao-fiscal` (#302; o `PUT` é só do `ADMIN`) | | | ✓ |
| `GET /profissionais`, `GET /profissionais/{id}` | ✓ | ✓ | ✓ |
| `GET /profissionais/{id}/disponibilidades` (e `/verificar`) | ✓ | ✓ | ✓ |
| `/profissionais/{id}/relatorio-pagamento` (JSON e PDF) | | | ✓ |
| `/dashboard/resumo` | ✓ | ✓ | ✓ |
| `/users/me`, `/users/me/senha`, `/users/me/preferencias` | ✓ | ✓ | ✓ |

Só de `ADMIN`: `/users/**` (exceto `/users/me*`), `/admin/**`, `/actuator/**` além de health/info, escrita de
bloqueio do estúdio em `/bloqueios`, escrita em `/profissionais` e `/disponibilidades` (inclusive `POST /profissionais/{id}/disponibilidades`), `GET /pagamentos`, `GET /pagamentos/xlsx`, `/pagamentos/{id}/cobrancas`, `/pagamentos/{id}/correcao`, `/pagamentos/{id}/correcoes`, `/api/relatorios/aulas-sem-evolucao`, `PUT /api/configuracao-fiscal`, `/dashboard/indicadores` e
`/dashboard/aulas-por-profissional`. `PACIENTE` só acessa `/users/me*` até o portal do paciente existir.

O cadastro de usuários é restrito a administradores (`POST /users`); não há registro público. Em desenvolvimento, use um dos [usuários de seed](banco-de-dados.md#usuários-de-seed-perfil-dev); em produção, o admin inicial criado a partir de `APP_INITIAL_ADMIN_*`.

## Pacientes

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/pacientes` | Cadastrar novo paciente |
| `GET` | `/pacientes` | Listar e filtrar pacientes (paginado) |
| `GET` | `/pacientes/{id}` | Buscar paciente por ID |
| `PUT` | `/pacientes/{id}` | Atualizar dados do paciente |
| `PATCH` | `/pacientes/{id}/ativar` | Reativar paciente |
| `PATCH` | `/pacientes/{id}/inativar` | Inativar paciente (soft delete) |

Apenas `nome` é obrigatório. `email` e `cpf` são opcionais — alguns sistemas externos não fornecem esses dados na [importação inicial](importacao-seufisio.md); quando informado, `email` precisa ter formato válido. O `PUT` é uma atualização parcial: apenas os campos enviados são alterados.

O `PUT` aceita `cpf` para completar o cadastro de quem foi importado sem ele: ausente ou vazio mantém o atual, e CPF de
outro paciente retorna `409`. Não há como apagar um CPF pelo `PUT`.

Preferência para a NFSE (#229):

| Campo | Onde | Regra |
|---|---|---|
| `cpfNaNota` | `POST`, `PUT`, resposta | O paciente deseja CPF/CNPJ na nota. Padrão `false`; no `PUT`, ausente mantém o atual. Desmarcar **não** desvincula o tomador |
| `tomadorId` | `POST`, resposta | Tomador da nota ([Tomadores](#tomadores)). No cadastro, vincula; tomador inexistente `404`, inativo `422` |
| `tomadorNome`, `tomadorCpfCnpj` | resposta | Dados do tomador vinculado, para exibição |

Fisioterapeuta padrão (#245): `profissionalPadraoId` no `POST` vincula; no `PUT`, ausente ou nulo **mantém** o atual
(o `PUT` é parcial), então remover o padrão é pelo `PATCH /pacientes/{id}/profissional-padrao`. A resposta traz
`profissionalPadraoId` e `profissionalPadraoNome`. `GET /pacientes?profissionalId=7` lista só os pacientes com esse
padrão, combinável com os demais filtros.

| Método | Endpoint | Descrição |
|---|---|---|
| `PATCH` | `/pacientes/{id}/profissional-padrao` | Define (`{"profissionalId": 7}`) ou remove (`{"profissionalId": null}`) o fisioterapeuta padrão (#245). Campo obrigatório mas anulável (omitir = `400`); profissional inexistente `404`, inativo `422` |
| `PATCH` | `/pacientes/{id}/tomador` | Vincula (`{"tomadorId": 3}`) ou desvincula (`{"tomadorId": null}`) o tomador. O campo é obrigatório mas anulável: omitir retorna `400`, como em `PATCH /aulas/{id}/profissional`. Tomador inativo não recebe vínculo novo (`422`); o vínculo que já existe com um tomador inativado depois continua |

## Tomadores

Quem recebe a NFSE quando não é o próprio paciente: o responsável por alunos menores ou a empresa que paga as aulas
(#229). **Um tomador atende vários pacientes**, e cada pagamento deles continua sendo uma nota — o relatório de NFSE
filtra as notas de um tomador por `tomadorId`.

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/tomadores` | Cadastrar. `nome` e `cpfCnpj` obrigatórios; CPF/CNPJ com ou sem máscara, gravado só com dígitos, 11 ou 14 (`400`); duplicado `409` |
| `GET` | `/tomadores` | Listar (paginado, ordenado por nome). Filtros `nome`, `cpfCnpj` (parciais) e `ativo` (omitido = só ativos). Cada item traz `quantidadePacientes` |
| `GET` | `/tomadores/{id}` | Buscar |
| `GET` | `/tomadores/{id}/pacientes` | Pacientes vinculados (ativos ou não), por nome |
| `PUT` | `/tomadores/{id}` | Atualização parcial com `version`: ausente mantém; em `email`, `telefone` e `observacoes`, vazio apaga; `endereco` enviado substitui o endereço inteiro |
| `PATCH` | `/tomadores/{id}/ativar` · `/inativar` | Soft delete. Inativar não desvincula os pacientes; só impede vínculos novos |

O tomador aceita `endereco` opcional, com os mesmos campos do paciente (#303). Nos dois, `municipioCodigoIbge` é o código
IBGE do município, com 7 dígitos (`400`), usado na NFS-e. Campo de endereço maior que a coluna também é `400`.

Leitura (`GET`/`HEAD`) para a equipe toda — o formulário de paciente escolhe o tomador numa lista; escrita para
`ADMIN`, `RECEPCAO` e `FINANCEIRO`.

## Profissionais

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/profissionais` | Cadastrar novo profissional |
| `GET` | `/profissionais` | Listar e filtrar profissionais (paginado) |
| `GET` | `/profissionais/{id}` | Buscar profissional por ID |
| `PUT` | `/profissionais/{id}` | Atualizar dados do profissional |
| `PATCH` | `/profissionais/{id}/ativar` | Reativar profissional |
| `PATCH` | `/profissionais/{id}/inativar` | Inativar profissional (soft delete) |
| `GET` | `/profissionais/{id}/relatorio-pagamento` | Gerar relatório de pagamento por período (JSON) |
| `GET` | `/profissionais/{id}/relatorio-pagamento/pdf` | Exportar relatório de pagamento em PDF |
| `GET` | `/profissionais/{id}/relatorio-pagamento/xlsx` | Exportar relatório de pagamento em Excel (XLSX) |

Campos obrigatórios: `nome`, `email`, `cpf`, `tipoContrato`, `percentualPagamentoAula` e `dataInicio`.

`numeroRegistro` (número no CREFITO, máx. 30 caracteres, sem validação de formato) é obrigatório para profissional
ativo (#250): `POST` sem ele ou em branco → `400`; `PUT /profissionais/{id}` que deixaria o ativo sem número → `400`
(omitir mantém o valor atual; string vazia limpa o campo, o que só é aceito para inativo); `PATCH .../ativar` de quem
não tem número → `422`. O `detail` é "Número de registro no CREFITO é obrigatório". Regra completa em
[Profissionais](regras-de-negocio.md#profissionais).

`cor` (#278) é a cor do profissional na agenda, opcional, no formato `#RRGGBB`. Fora do formato, o `POST` e o `PUT`
retornam `400`. A cor é gravada e devolvida em maiúsculas. No `PUT`, omitir a cor mantém a atual, e a string vazia a
apaga. Sem cor, o FE usa a paleta automática. A paleta restrita, que garante o contraste, fica no FE. Só o `ADMIN`
altera, como o resto do cadastro.

### Disponibilidade semanal

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/profissionais/{id}/disponibilidades` | Listar as faixas do profissional, ordenadas por dia da semana (segunda a domingo) e `horaInicio` |
| `POST` | `/profissionais/{id}/disponibilidades` | Cadastrar faixa — exige `ADMIN`; `201` com `Location: /disponibilidades/{id}` |
| `GET` | `/profissionais/{id}/disponibilidades/verificar?data=AAAA-MM-DD&horario=HH:mm` | Responde `{ "dentroDaDisponibilidade": true\|false }` |
| `PUT` | `/disponibilidades/{id}` | Atualizar faixa (substituição completa) — exige `ADMIN` |
| `DELETE` | `/disponibilidades/{id}` | Excluir faixa permanentemente — exige `ADMIN`; `204` |

Corpo do `POST` e do `PUT`: `diaSemana` (nome do `DayOfWeek` em inglês maiúsculo: `MONDAY` … `SUNDAY`),
`horaInicio` e `horaFim` (`"HH:mm"`, aceita também `"HH:mm:ss"`), todos obrigatórios, e `version` (opcional, só
conferida no `PUT`). A resposta traz `id`, `profissionalId`, `diaSemana`, `horaInicio`, `horaFim` (serializadas como
`"HH:mm:ss"`), `version`, `dataCriacao` e `dataAtualizacao`. A disponibilidade **avisa, não impede**: nenhuma rota de
aula ou sessão a consulta.

- A faixa é semiaberta, `[horaInicio, horaFim)`: `verificar` às 12:00 numa faixa 07:00–12:00 responde `false`.
- `horaInicio` não anterior a `horaFim` responde `422` (`business-rule`). Campo ausente ou `diaSemana` desconhecido,
  `400`.
- Faixa que se sobrepõe a outra do mesmo profissional no mesmo dia responde `409` (`conflict`); faixas que só encostam
  (12:00–14:00 e 14:00–19:00) são aceitas. No `PUT`, a própria faixa não conta como conflito; `version` divergente
  responde `409` `concurrent-modification`.
- Profissional inexistente responde `404` em todas as rotas `/profissionais/{id}/disponibilidades*`; faixa inexistente,
  `404` no `PUT`/`DELETE`. Profissional inativo responde `422` no `POST` e no `PUT`; a leitura e o `DELETE` seguem
  liberados.
- `verificar` usa o dia da semana de `data` e o horário local do estúdio, sem conversão de fuso. Profissional sem
  nenhuma faixa cadastrada responde `true` — sem configuração, não há aviso. `data` ou `horario` ausentes ou
  malformados respondem `400`.

## Planos de Pagamento

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/planos` | Criar plano para paciente |
| `GET` | `/planos/{id}` | Buscar plano por ID |
| `GET` | `/planos/paciente/{id}` | Listar planos do paciente |
| `GET` | `/planos/paciente/{id}/ativo` | Buscar plano ativo do paciente |
| `DELETE` | `/planos/{id}` | Inativar plano |

`horario` é opcional no `POST /planos` (`"08:00:00"`) e vale para todos os `diasSemana`: as aulas geradas pelo
pagamento copiam esse horário. Sem ele, as aulas nascem sem horário e ficam fora da regra de capacidade.

## Pagamentos

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/pagamentos` | Criar pagamento (`PENDENTE`) e gerar as aulas do pacote (#284) |
| `GET` | `/pagamentos/{id}` | Buscar pagamento por ID |
| `GET` | `/pagamentos/paciente/{id}` | Listar pagamentos do paciente (paginado) |
| `PATCH` | `/pagamentos/{id}/pagar` | Confirmar pagamento (as aulas já nasceram na criação, #284); aceita `dataPagamento` e `formaPagamento` opcionais no corpo |
| `PATCH` | `/pagamentos/{id}/pacote` | Ajustar o pacote (`aulasPacote`, `valor` opcional) de uma cobrança ainda não paga — mês proporcional (#262) |
| `DELETE` | `/pagamentos/{id}` | Excluir pagamento `PENDENTE` ou `VENCIDO` lançado por engano, com os contatos de cobrança e as aulas dele (#272, #284) |
| `PATCH` | `/pagamentos/{id}/correcao` | Corrigir valor e, opcionalmente, reduzir o pacote de um pagamento já pago, com `motivo` (#267, `ADMIN`) |
| `GET` | `/pagamentos/{id}/correcoes` | Histórico de correções do pagamento, da mais recente para a mais antiga (#267, `ADMIN`) |
| `GET` | `/pagamentos` | Listagem global paginada (gestão de inadimplência, `ADMIN`); filtros `status`, `vencimentoDe`, `vencimentoAte`, `pacienteId` e `formaPagamento` |
| `GET` | `/pagamentos/xlsx` | Exporta em XLSX a listagem global com os mesmos filtros e `sort`, sem paginação (`ADMIN`) |
| `POST` | `/pagamentos/{id}/cobrancas` | Registrar contato de cobrança do pagamento (`ADMIN`) |
| `GET` | `/pagamentos/{id}/cobrancas` | Histórico de contatos de cobrança do pagamento, do mais recente para o mais antigo (`ADMIN`) |
| `GET` | `/pagamentos/{id}/cobrancas/{contatoId}` | Buscar contato de cobrança (é o alvo do `Location` devolvido no registro; `ADMIN`) |

### Pacote de aulas

Toda resposta de pagamento traz o pacote da cobrança (#243, #262):

- `periodoFim`: data da última aula do pacote (pagamentos criados antes da #243 mantêm o fim do mês).
- `aulasPacote`: tamanho do pacote da cobrança — o do plano (4, 8 ou 12 aulas por mês, vezes os meses do tipo) ou
  menos, no mês proporcional.
- `valorPorAula`: `valor ÷ aulasPacote`, em 2 casas.
- `aulasRealizadas`: aulas do pagamento já realizadas, inclusive as de feriado e as reservadas. Com `aulasPacote`, dá o
  "X de N".
- `aulasSemProfissional`: aulas do pagamento sem profissional, ainda não realizadas, de feriado ou reservadas — por
  exemplo, as que o fisioterapeuta padrão não pôde assumir por lotação ou indisponibilidade (#245). Acima de zero, a
  tela avisa.
- `tipo` (`PACOTE` ou `COMPLEMENTO`), `reservaInicio`/`reservaFim`, `aulasReservadas`, `percentualReserva` e
  `aulaComplementoId`: a [reserva de horário](#reserva-de-horário) (#263). Sem reserva, as datas e o percentual vêm
  nulos e `aulasReservadas` é `0`.

### Cobrança proporcional

O mês com menos sessões que o pacote do plano — o paciente que faz 8 e vai viajar, fazendo 5 (#262):

```
POST /pagamentos
{"pacienteId": 7, "planoId": 3, "dataVencimento": "2026-12-12", "periodoInicio": "2026-12-02", "aulasPacote": 5}

PATCH /pagamentos/42/pacote
{"aulasPacote": 5, "valor": 240.00}
```

- `aulasPacote` vai de 1 até o pacote do plano; ausente, vale o pacote do plano. `0` ou negativo retorna `400` na
  validação do corpo, e acima do pacote do plano, `400` com a mensagem da faixa. No `PATCH` ele é obrigatório.
- `valor` ausente usa o **proporcional**: `valor do plano × aulasPacote ÷ pacote do plano`, em 2 casas (meio para
  cima). Ex.: R$ 400 × 5 ÷ 8 = R$ 250,00. Quem calcula uma sugestão na tela deve usar a mesma ordem — multiplicar
  antes de dividir —, senão o centavo pode divergir (R$ 200 × 5 ÷ 12 = R$ 83,33, e não 5 × R$ 16,67).
- `valor` abaixo do valor do plano só é aceito com pacote reduzido; com o pacote cheio continua `400`.
- O `PATCH` só ajusta cobrança `PENDENTE` ou `VENCIDO` (`PAGO` → `409`: use a correção) e só a mais
  recente do plano (`422`: mudar o fim de uma cobrança que já tem sucessora abriria buraco ou sobreposição). O
  `periodoFim` é recalculado; o `periodoInicio` não muda. As aulas acompanham o pacote novo (#284), com `409` se isso mexeria em aula
  realizada, confirmada ou com sessão, ou se a cobrança tem aula convertida de reservada. Autorização: a mesma do restante de `/pagamentos/**`.

### Reserva de horário

O paciente ausente paga o percentual da reserva (70% por padrão) pelas aulas do período, e os horários ficam
guardados (#263). Vai junto com o pacote, no mesmo `POST` ou `PATCH`:

```
POST /pagamentos
{"pacienteId": 7, "planoId": 3, "dataVencimento": "2026-12-12", "periodoInicio": "2026-12-02",
 "reservaInicio": "2026-12-14", "reservaFim": "2026-12-23"}

PATCH /pagamentos/42/pacote
{"aulasPacote": 8, "reservaInicio": "2026-12-14", "reservaFim": "2026-12-23"}

PATCH /aulas/310/converter-reserva
{"valorComplemento": 15.00}
```

- `reservaInicio` e `reservaFim` são inclusivos e só valem juntos (uma ponta só ou fim antes do início: `400`). O período
  precisa conter ao menos uma data do pacote (`422`). O `PATCH /pacote` é substituição completa: sem as datas, a
  cobrança fica sem reserva.
- `valor` ausente usa o sugerido: `valor do plano × (normais × 100 + reservadas × percentual) ÷ (pacote × 100)`, em 2
  casas, meio para cima (R$ 400, 8 aulas, 3 reservadas a 70%: R$ 355,00). Com reserva, valor abaixo do plano é aceito.
- As aulas das datas reservadas nascem com `reservada = true` e `realizada = true` (`AulaResponseDTO.reservada`):
  ocupam a vaga, não aceitam `realizar`, `remarcar` (`409`) nem atendimento (`422`).
- `PATCH /aulas/{id}/converter-reserva` (corpo opcional; `ADMIN`, `RECEPCAO`, `FINANCEIRO`) devolve
  `{aula, complemento}`: a aula normal e pendente e a cobrança `COMPLEMENTO` `PENDENTE` com a diferença
  (`valor base × (100 − percentual) ÷ percentual`, ou `valorComplemento`). Aula não reservada ou horário sem vaga:
  `409`; `valorComplemento` ≤ 0: `400`.
- A cobrança `COMPLEMENTO` se confirma pelo `PATCH /pagamentos/{id}/pagar` como as outras, mas não gera aulas e não
  aceita `PATCH /pacote` (`422`).

### Correção de pagamento pago

Pagamento `PAGO` não tem edição; erro de lançamento é corrigido pelo `ADMIN`, com motivo (#267):

```
PATCH /pagamentos/34/correcao
{"valor": 800.00, "aulasPacote": 4, "motivo": "Importado com 5 aulas; o plano é 4"}
```

- `valor` (> 0) e `motivo` (até 500 caracteres) são obrigatórios; `aulasPacote` é opcional e só reduz (1 até o pacote
  atual), senão `400`. Sem `aulasPacote`, só o valor muda: nenhuma aula sai e o período fica como está.
- Com `aulasPacote`, ficam as primeiras aulas do pagamento (por data) e as demais são apagadas; o `periodoFim` passa a
  ser a última aula do novo pacote. `409` se alguma aula a apagar foi realizada, é de feriado, tem sessão, foi
  convertida de reservada ou é reservada com data passada — nada é alterado.
- `422`: pagamento não pago (use `PATCH /pagamentos/{id}/pacote`), complemento de aula convertida, ou redução fora da
  cobrança mais recente do plano.
- A resposta é o pagamento com `corrigido: true`; toda resposta de pagamento traz `corrigido`.
- `GET /pagamentos/{id}/correcoes` lista cada correção com valor, aulas e `periodoFim` antes e depois, aulas
  removidas, `motivo`, `registradoPor` e `registradoEm` (hora do estúdio).

### Exclusão de pagamento em aberto

Cobrança `PENDENTE` ou `VENCIDO` lançada por engano é apagada pela área de cobrança (#272):

```
DELETE /pagamentos/42
```

- `204` sem corpo. Os contatos de cobrança e as aulas do pagamento são apagados junto (#284).
- `409`: pagamento já pago (use `PATCH /pagamentos/{id}/correcao`) ou com aula realizada, de feriado,
  reservada com data passada, confirmada, convertida ou com sessão. Nada é apagado.
- `422`: cobrança `COMPLEMENTO` de aula convertida.
- Autorização: a mesma do restante de `/pagamentos/**` (`ADMIN`, `RECEPCAO`, `FINANCEIRO`).

### Confirmação e forma de pagamento

```
PATCH /pagamentos/42/pagar
{"dataPagamento": "2026-10-10", "formaPagamento": "PIX"}
```

- O corpo inteiro é opcional. `dataPagamento` ausente usa a data atual; `formaPagamento` ausente ou `null` confirma o
  pagamento sem forma registrada — é o contrato de quem ainda manda só `{ "dataPagamento" }`.
- `formaPagamento` aceita `PIX`, `CARTAO_CREDITO`, `CARTAO_DEBITO`, `DINHEIRO` e `TRANSFERENCIA`; outro valor retorna
  `400` (corpo malformado, sem `campos`).
- Toda resposta de pagamento (`GET /pagamentos/{id}`, as listagens e a própria confirmação) traz `formaPagamento`, que
  é `null` em pagamentos em aberto e nos confirmados antes da #215.
- A forma não é aceita no `POST /pagamentos`: a cobrança nasce sem ela.

### Listagem global e inadimplência

`GET /pagamentos` alimenta a tela de inadimplência do frontend
([carlessopilatesfe#127](https://github.com/FabioCarlesso/carlessopilatesfe/issues/127)).

```
GET /pagamentos?status=PENDENTE&status=VENCIDO&vencimentoAte=2026-10-12&page=0&size=20
```

- Todos os filtros são opcionais e combináveis. `status` pode ser repetido; valor fora de `PENDENTE`, `PAGO` e
  `VENCIDO` retorna `400`.
- `vencimentoDe` e `vencimentoAte` (`yyyy-MM-dd`) são inclusivos e podem ser usados sozinhos. `vencimentoDe` posterior
  a `vencimentoAte` retorna `400`.
- `formaPagamento` aceita um valor do enum (fora dele, `400`) e só encontra pagamentos confirmados com a forma
  registrada: os em aberto e os confirmados sem forma ficam de fora.
- A resposta é paginada no formato descrito em [Paginação](#paginação), com o mesmo item de `GET /pagamentos/{id}`.
  Dias em atraso não vêm na resposta: o frontend calcula a partir de `dataVencimento`.
- A ordenação padrão é `dataVencimento,asc` (os mais atrasados primeiro), sempre com `id` como desempate. `sort` aceita
  apenas `dataVencimento`, `valor`, `status` e `paciente.nome`; outro campo retorna `400`.

#### Exportação em XLSX

```
GET /pagamentos/xlsx?status=PENDENTE&vencimentoDe=2026-11-25&vencimentoAte=2026-12-02
```

- Mesmos parâmetros da listagem (`status` repetível, `vencimentoDe`, `vencimentoAte`, `pacienteId`, `formaPagamento` e
  `sort`), com as mesmas validações e respostas `400`, mas sem `page`/`size`: a planilha traz todas as linhas do
  filtro, na mesma ordem da listagem. O exemplo acima lista as renovações da semana.
- Teto de 5000 pagamentos: acima disso, `400` pedindo para restringir os filtros.
- Restrita a `ADMIN` (`403` para os demais, inclusive no `HEAD`).
- Resposta `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` com
  `Content-Disposition: attachment; filename="cobrancas-<yyyy-MM-dd>.xlsx"` (data de hoje no fuso do estúdio).
- Uma aba, `Cobranças`: paciente, telefone, valor, vencimento, dias em atraso, status, período (`dd/MM/yyyy a
  dd/MM/yyyy`), quantidade de contatos de cobrança e data do último contato, e uma linha final de total. Dias em
  atraso seguem a regra de [regras de negócio](regras-de-negocio.md).

### Contatos de cobrança

- O corpo do `POST` tem `dataContato` (`yyyy-MM-dd`, obrigatória, não futura) e `observacao` (obrigatória, até 500
  caracteres). Fora disso, `400` com o mapa `campos`.
- `registradoPor` (e-mail do usuário autenticado) e `registradoEm` são do servidor: enviá-los no corpo não muda nada.
- Pagamento inexistente retorna `404`; pagamento `PAGO` não aceita novos contatos e retorna `422`.

## Aulas

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/aulas` | Listar aulas por período (agenda do estúdio); filtros `profissionalId`, `pacienteId` e `realizada` |
| `GET` | `/aulas/{id}` | Buscar aula por ID |
| `GET` | `/aulas/paciente/{id}` | Listar aulas do paciente (paginado) |
| `GET` | `/aulas/pagamento/{id}` | Listar aulas de um pagamento |
| `PATCH` | `/aulas/{id}/realizar` | Marcar aula como realizada, opcionalmente com `profissionalId` (query param) |
| `PATCH` | `/aulas/{id}/profissional` | Atribuir ou desvincular o profissional de uma aula ainda não realizada ou de feriado (corpo; na de feriado, sem checar vaga) |
| `PATCH` | `/aulas/{id}/remarcar` | Trocar a data e/ou o horário de uma aula ainda não realizada (corpo) |
| `PATCH` | `/aulas/{id}/converter-reserva` | Converter aula reservada em aula normal e criar a cobrança complementar (#263; `ADMIN`, `RECEPCAO`, `FINANCEIRO`; corpo opcional `valorComplemento`) |
| `POST` | `/aulas/{id}/atendimento` | Registrar o atendimento da aula: sessão vinculada, realização e evolução opcional (corpo opcional) |
| `GET` | `/aulas/{id}/atendimento` | Buscar o atendimento da aula (aula, sessão e evolução) |
| `PATCH` | `/aulas/{id}/confirmacao` | Registrar confirmação ou ausência, com desfecho (#275; `ADMIN`, `RECEPCAO`; corpo) |
| `GET` | `/aulas/reposicoes-pendentes` | Ausências justificadas ainda não remarcadas (#275); filtro `pacienteId` |
| `PATCH` | `/aulas/{id}/detalhes` | Gravar modalidade e observação da aula (#276; corpo) |

Toda aula na resposta traz `feriado` (#244): `true` quando um bloqueio `FERIADO` de dia inteiro a marcou, sempre com
`realizada: true`. Serve para a tela distinguir a aula de feriado de uma realizada com atendimento. Remarcar para uma
data de feriado devolve a aula já com `realizada: true` e `feriado: true`.

Toda aula na resposta — inclusive a agenda (`GET /aulas`), as listagens por paciente e por pagamento e as rotas de
escrita — traz também `sessaoId` e `temEvolucao` (#246): a sessão do atendimento vinculada à aula (`null` sem
atendimento) e se ela já tem evolução (`false` sem sessão). A tela usa os dois para mostrar "evoluir" ou "ver
evolução" sem uma chamada por aula.

Desde a #275, toda aula na resposta traz também:

- a confirmação: `statusConfirmacao` (`PENDENTE`, `CONFIRMADA` ou `NAO_VEM`), `desfechoAusencia` (`REALIZADA` ou
  `REPOSICAO`, só no `NAO_VEM`), `confirmacaoObservacao`, `confirmacaoPor` (e-mail) e `confirmacaoEm`;
- `reposicao`: a aula é a reposição de uma ausência justificada, já remarcada;
- `pacienteTelefone`, para o botão de WhatsApp da confirmação;
- `numeroNoPacote` e `aulasPacote`, o "1/4" da planilha: a posição da aula entre as aulas do mesmo pagamento, em
  ordem de data, e quantas aulas o pagamento tem. São calculados, e a posição muda se uma aula for remarcada para
  depois de outra.

Desde a #276, toda aula traz também `modalidade` (`PRESENCIAL`, `ONLINE` ou `DOMICILIAR`; padrão `PRESENCIAL`) e
`observacao` (até 200 caracteres, opcional).

Desde a #286, toda aula traz também `statusPagamento` (`PENDENTE`, `PAGO` ou `VENCIDO`), a situação da cobrança da aula,
só para quem acessa cobranças (`ADMIN`, `RECEPCAO`, `FINANCEIRO`); para o `PROFISSIONAL` sem outro papel vem `null`. É
o status gravado: a cobrança que venceu continua `PENDENTE` até o scheduler marcá-la `VENCIDO`.

### Modalidade e observação

`PATCH /aulas/{id}/detalhes` com `{"modalidade": "ONLINE", "observacao": "09/12 apenas"}` devolve a aula atualizada. O
corpo substitui os dois campos: `observacao` ausente ou em branco apaga a atual. Vale em qualquer estado da aula
(inclusive realizada, de feriado ou reservada) e não mexe em vaga, repasse nem confirmação. Remarcar, trocar o
profissional e converter a reserva preservam os dois campos.

- `400`: `modalidade` ausente ou inválida, ou `observacao` acima de 200 caracteres.
- `404`: aula inexistente ou de paciente inativo.
- `409`: aula alterada por outra operação simultânea (`concurrent-modification`).
- Papéis da agenda: `ADMIN`, `RECEPCAO` e `PROFISSIONAL`.

### Confirmação e ausência

`PATCH /aulas/{id}/confirmacao` com `{"status": "NAO_VEM", "desfecho": "REPOSICAO", "observacao": "Filho doente"}`
devolve a aula atualizada. As regras dos desfechos estão em
[regras de negócio](regras-de-negocio.md#confirmação-e-ausência-da-aula).

- `400`: `status` ausente, `NAO_VEM` sem `desfecho`, `desfecho` com outro status, ou `observacao` acima de 200
  caracteres.
- `404`: aula inexistente ou de paciente inativo.
- `409`: aula de feriado ou reservada; `NAO_VEM` em aula com atendimento vinculado ou já realizada por outro motivo;
  ou aula alterada por outra operação simultânea (`concurrent-modification`).
- Só `ADMIN` e `RECEPCAO`. O `PROFISSIONAL` vê a confirmação na aula, mas não marca.

`GET /aulas/reposicoes-pendentes` (`pacienteId` opcional) lista as aulas `NAO_VEM` + `REPOSICAO` de pacientes ativos,
da mais antiga para a mais nova. Remarcar a aula a tira da lista.

### Atendimento

`POST /aulas/{id}/atendimento` registra o atendimento a partir da aula. O corpo é opcional e todos os campos também:

```json
{
  "profissionalId": 7,
  "tipo": "PILATES",
  "evolucao": {
    "dataHoraRegistro": "2026-11-18T08:50:00",
    "exerciciosRealizados": "...", "equipamentosUtilizados": "...", "cargasMolas": "...",
    "dorAntes": 3, "dorDepois": 1,
    "relatosQueixasPaciente": "...", "respostaPaciente": "...", "intercorrencias": "...", "orientacoes": "...",
    "observacoesFisioterapeuta": "..."
  }
}
```

`evolucao` tem os campos de `POST /evolucoes-sessao` menos `sessaoId`; `dataHoraRegistro` ausente vale o horário
atual do estúdio. A resposta é `200` com `{ "aula": AulaResponse, "sessao": SessaoPilatesResponse, "evolucao":
EvolucaoSessaoResponse | null }`, a mesma de `GET /aulas/{id}/atendimento`. As regras (sessão criada ou reaproveitada,
realização da aula, profissional) estão em
[regras de negócio](regras-de-negocio.md#aula--sessão--atendimento).

- `400`: `dorAntes`/`dorDepois` fora de 0–10, `tipo` inválido ou corpo malformado.
- `404`: aula inexistente ou de paciente inativo, profissional inexistente; no `GET`, também a aula sem atendimento.
- `409`: a sessão da aula já tem evolução e o corpo traz outra (edite por `PUT /evolucoes-sessao/{id}`), a sessão
  vinculada está cancelada, ou outro atendimento da mesma aula foi registrado ao mesmo tempo.
- `409` também se o paciente avisou que não vem (#275): desfaça a ausência antes.
- `422`: aula de feriado ou profissional inativo.
- Só `ADMIN` e `PROFISSIONAL` (ver [Autorização por papel](#autorização-por-papel)).

### Remarcação

`{"data": "2025-02-20", "horario": "08:00"}` move a aula, preservando paciente e `pagamentoId`. `horario` é opcional:
ausente ou `null`, a aula mantém o horário que já tinha. A nova data **não** é confrontada com
`periodoInicio`/`periodoFim` do pagamento e pode estar no passado — a recepção precisa poder remarcar a falta da
última semana do mês e registrar reposições já ocorridas.

- `409` se a aula já foi realizada, se o paciente já tem aula na data de destino (mensagem cita a data), ou se o
  profissional atribuído não tem vaga no novo dia e horário (ver [Capacidade por horário](#capacidade-por-horário)).
- A confirmação volta a `PENDENTE` (#275). A aula pendente de reposição passa a ser a reposição (`reposicao: true`)
  e não pode cair num dia de aula do plano depois do `periodoFim` do pagamento (`409`): esse dia é do pacote seguinte.
- `400` se `data` for omitida ou vier `null`: o corpo traz `data` na lista `campos`, apontando o campo culpado.
- `400` também se `data` vier em formato não-ISO (`"20/02/2025"`), mas **sem** `campos` — aí o corpo é o genérico
  `detail` `"Corpo da requisição inválido ou malformado"` (`type` `bad-request`). A desserialização falha antes da Bean Validation, e esse
  é o contrato do handler global para corpo malformado em toda a API, não uma particularidade desta rota.
- Remarcar para a data e o horário atuais da aula é no-op e retorna `200`. Trocar só o horário no mesmo dia é
  permitido e não colide com a própria aula.

As três rotas de escrita de aula (`realizar`, `profissional` e `remarcar`) usam locking otimista. Se duas
requisições alterarem a mesma aula ao mesmo tempo, a perdedora recebe `409` com `type`
`concurrent-modification` (e não o `conflict` das demais regras) — o cliente deve
recarregar a aula e refazer a ação sobre o estado novo, em vez de repetir a requisição às cegas.

### Profissional da aula

As duas rotas acima mexem no mesmo vínculo e **passam `profissionalId` por caminhos diferentes**: `realizar` aceita
query param, `profissional` exige corpo. A divergência é deliberada — `realizar` é contrato publicado e em uso pelo
frontend, e o corpo só é obrigatório na rota nova porque lá `null` tem significado próprio:

- `{"profissionalId": 7}` vincula; `{"profissionalId": null}` desvincula.
- Omitir o campo (`{}`) ou mandar a requisição sem corpo retorna `400`. `{}` e `null` explícito chegam idênticos ao
  Java, então exigir o campo é o que impede um corpo montado pela metade de apagar o vínculo sem avisar.
- Em `realizar`, ausência de `profissionalId` **preserva** o profissional já atribuído; presença sobrescreve.

### Capacidade por horário

Um profissional atende até `APP_AGENDA_CAPACIDADE_POR_HORARIO` aulas (padrão `3`) ao mesmo tempo. Toda aula dura
`APP_AGENDA_DURACAO_AULA_MINUTOS` (padrão `60`), então duas aulas disputam o horário quando seus inícios distam
menos que isso. Atribuir o profissional (`PATCH /aulas/{id}/profissional`) ou remarcar uma aula que já tem
profissional para um horário lotado retorna `409` com `type` `conflict` e a ocupação na mensagem.

- Aula sem horário ou sem profissional não entra na conta e não é conferida.
- Aula de quem avisou que não vem (#275) não ocupa vaga, com qualquer desfecho.
- Reatribuir o profissional que a aula já tem retorna `200` sem conferir a capacidade.
- `PATCH /aulas/{id}/realizar` com `profissionalId` **não** confere a capacidade: a rota registra uma aula que já
  aconteceu, e recusá-la obrigaria a lançar o profissional errado, corrompendo o repasse.

## Bloqueios de agenda

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/bloqueios` | Cadastrar bloqueio do estúdio (feriado, manutenção, evento) ou da agenda de um profissional (#274) |
| `GET` | `/bloqueios` | Listar bloqueios que intersectam o período (`inicio`, `fim`, `profissionalId` opcional) |
| `GET` | `/bloqueios/ocorrencias` | Um item por dia bloqueado no período, com a recorrência já expandida (#274) |
| `GET` | `/bloqueios/{id}` | Buscar bloqueio por ID |
| `PUT` | `/bloqueios/{id}` | Atualizar bloqueio (substituição completa; encerrar recorrência = informar `dataFim`) |
| `DELETE` | `/bloqueios/{id}` | Excluir bloqueio permanentemente |

O bloqueio **avisa, não impede**: não recusa a geração automática de aulas nem o agendamento de sessões. A exceção é
o feriado (#244): `tipo` (`FERIADO` ou `OUTRO`, ausente = `OUTRO`) vai no corpo e na resposta, e um `FERIADO` sem
faixa de horário marca as aulas do período com `realizada: true` e `feriado: true`. Editar ou excluir o bloqueio
desfaz a marcação das aulas que ele marcou. `GET /bloqueios` é a consulta que permite ao frontend marcar as datas na agenda e sugerir que não se marque
nada ali — a decisão continua com quem opera, porque exceções (a turma que treina no feriado) são legítimas.

- `horaInicio`/`horaFim` ausentes bloqueiam o dia inteiro e a resposta traz `diaInteiro: true`; presentes, bloqueiam
  a faixa em cada dia do período. Mandar só uma das duas retorna `400`, assim como `horaFim` não posterior a
  `horaInicio` — nesses casos o corpo é um `bad-request`, sem `campos`, por serem regras entre campos.
- `profissionalId` (#274) restringe o bloqueio à agenda desse profissional (`404` se não existir); ausente, o bloqueio é
  do estúdio. `diasSemana` (nomes de `DayOfWeek`, ex.: `["TUESDAY","THURSDAY"]`) torna o bloqueio semanal; só então
  `dataFim` pode faltar (sem fim). A resposta traz `profissionalId`, `profissionalNome`, `diasSemana` (de segunda a
  domingo) e `recorrente`.
- `motivo` acima de 200 caracteres e `dataInicio` ausente retornam `400` com `campos`. Regras entre campos retornam
  `400` sem `campos`: `motivo` ausente ou em branco no bloqueio do estúdio (no de profissional é opcional), `dataFim`
  ausente no bloqueio avulso, e `FERIADO` com `profissionalId` ou `diasSemana`.
- `dataFim` anterior a `dataInicio` retorna `400`; iguais é válido (feriado de um dia).
- `GET /bloqueios` exige período obrigatório e fechado, como `GET /aulas`, mas com teto de **366 dias** em vez dos 92
  da agenda: feriados são conferidos para o ano inteiro de uma vez, e o volume que justifica o teto curto da agenda
  não existe aqui. Retorna também os bloqueios que começam antes de `inicio` ou terminam depois de `fim` — férias
  coletivas de 20/12 a 05/01 aparecem na consulta de janeiro. Período sem bloqueios retorna `200` com lista vazia.
- `PUT` substitui o registro inteiro: omitir a faixa de horário devolve o bloqueio para dia inteiro.
- `GET /bloqueios/ocorrencias?inicio=&fim=[&profissionalId=]` (#274): um item por dia bloqueado (`bloqueioId`,
  `data`, `horaInicio`, `horaFim`, `diaInteiro`, `profissionalId`, `profissionalNome`, `motivo`, `tipo`,
  `recorrente`), ordenado por data e hora. Com `profissionalId`, inclui os bloqueios do estúdio. Mesmo limite de
  período de `GET /bloqueios`.
- A leitura é liberada a toda a equipe, para que as telas de agenda e de sessão exibam o aviso. Escrita (#274): bloqueio
  do estúdio só `ADMIN`; bloqueio de profissional, `ADMIN`, `RECEPCAO` ou o próprio `PROFISSIONAL` (só a agenda
  dele). No `PUT`, a regra vale para o bloqueio antes e depois da edição. `403` caso contrário.

## Recados

Recados da equipe (#277): o bloco de recados da planilha da recepção. As regras estão em
[regras de negócio](regras-de-negocio.md#recados-da-equipe).

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/recados` | Listar; filtros `situacao` (`ABERTO`, o padrão, `RESOLVIDO` ou `TODOS`), `profissionalId`, `pacienteId` e `data` |
| `GET` | `/recados/{id}` | Buscar recado |
| `POST` | `/recados` | Criar (corpo: `texto`, `profissionalId`, `pacienteId`, `dataLembrete`) |
| `PUT` | `/recados/{id}` | Editar: substitui os quatro campos, o ausente é apagado |
| `PATCH` | `/recados/{id}/resolver` | Resolver: grava `resolvidoPor` e `resolvidoEm` |
| `PATCH` | `/recados/{id}/reabrir` | Reabrir: limpa `resolvidoPor` e `resolvidoEm` |
| `DELETE` | `/recados/{id}` | Excluir (só o autor ou o `ADMIN`) |

- `profissionalId` filtra os recados desse destinatário, sem os gerais. `data` traz os recados sem lembrete e os com
  lembrete até a data, inclusive.
- Ordem: abertos primeiro; dentro de cada situação, o lembrete mais próximo e depois os mais novos. Sem paginação.
- `400`: `texto` vazio ou acima de 500 caracteres; `situacao` ou `data` inválida.
- `403`: `DELETE` de quem não é o autor (`criadoPor`) nem `ADMIN`.
- `404`: recado, profissional ou paciente inexistente.
- `409`: resolver o resolvido, reabrir o aberto, ou alteração simultânea (`concurrent-modification`).
- Toda a equipe: `ADMIN`, `RECEPCAO`, `PROFISSIONAL` e `FINANCEIRO`.

## Sessões de Pilates/Fisioterapia

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/sessoes` | Registrar sessão de Pilates ou Fisioterapia para um paciente |
| `GET` | `/sessoes` | Listar sessões por período (agenda do estúdio); filtros `profissionalId`, `pacienteId`, `tipo` e `status` |
| `GET` | `/sessoes/{id}` | Buscar sessão por ID |
| `GET` | `/sessoes/paciente/{pacienteId}` | Listar sessões do paciente (paginado) |
| `PUT` | `/sessoes/{id}` | Atualizar sessão (parcial, exceto `status`). Na sessão vinculada a uma aula, mudar a data ou o horário → `422` (remarque pela aula) |
| `PATCH` | `/sessoes/{id}/realizar` | Marcar sessão como `REALIZADA` (apenas a partir de `AGENDADA`) |
| `PATCH` | `/sessoes/{id}/cancelar` | Cancelar sessão (apenas a partir de `AGENDADA`; sessão vinculada a uma aula → `422`) |
| `DELETE` | `/sessoes/{id}` | Excluir sessão permanentemente |

A sessão traz `aulaId` (#246): a aula da agenda que ela registra, ou `null` na sessão avulsa. `POST /sessoes` cria
sempre sessão avulsa; a vinculada nasce de `POST /aulas/{id}/atendimento`. Excluir a sessão vinculada libera o vínculo
e mantém a aula realizada.

### Listagem por período — agenda do estúdio

`GET /aulas` e `GET /sessoes` são as consultas que montam o calendário do estúdio e a agenda de um profissional.
Ambas exigem `inicio` e `fim` (`YYYY-MM-DD`, período fechado — inclusive nas duas pontas) e aceitam os filtros
opcionais acima, combináveis entre si:

```
GET /aulas?inicio=2025-02-01&fim=2025-02-28&profissionalId=7&realizada=false
```

- Período ausente, invertido (`inicio` posterior a `fim`) ou com amplitude acima de **92 dias** retorna `400`. O teto
  existe porque estas rotas não são paginadas: o recorte é o próprio período.
- Resultado acima de **5000 registros** também retorna `400` — o teto de dias limita a janela, não o volume, e um
  período curto de um estúdio movimentado ainda pode encher a resposta. Mesmo limite do relatório de pagamento do
  profissional. Reduza o intervalo ou aplique filtros.
- Período sem registros retorna `200` com lista vazia — nunca `404`.
- `GET /aulas` traz apenas aulas de **pacientes ativos**, mesma regra das demais consultas de aulas. `GET /sessoes`
  traz também as de pacientes inativos: sessão é registro clínico e o histórico do ex-aluno continua legível, o mesmo
  critério de `GET /sessoes/paciente/{id}`.
- Ordenação: aulas e sessões por `data`, `horario` e `id`, com os registros sem `horario` no fim do respectivo dia.
- `AulaResponseDTO` expõe `profissionalId` e `profissionalNome` (ambos `null` enquanto a aula não tem profissional
  vinculado) — o calendário usa esses campos para colorir e filtrar por profissional.

## Lista de espera

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/lista-espera` | Inscrever paciente num dia da semana e faixa de horário |
| `GET` | `/lista-espera` | Listar a fila ativa em ordem de chegada; filtros `diaSemana`, `horaInicio`, `horaFim` e `pacienteId` |
| `GET` | `/lista-espera/{id}` | Buscar entrada por ID (é o alvo do `Location` devolvido na criação) |
| `DELETE` | `/lista-espera/{id}` | Remover a entrada da fila |

A fila responde a uma pergunta só: quem chamar quando `PATCH /sessoes/{id}/cancelar` abrir uma vaga. Ela não é
consultada por nenhuma outra rota — não bloqueia o cancelamento nem vira sessão sozinha; o frontend usa
`GET /lista-espera` para exibir o aviso e depois chama o `POST /sessoes` de sempre.

- `diaSemana` usa o nome em inglês maiúsculo do `DayOfWeek` (`MONDAY`…`SUNDAY`), na query e no corpo. Valor fora
  desse conjunto retorna `400`.
- `dataEntrada` é sempre do servidor: mandá-la no corpo não muda nada, e é ela que define a posição na fila. A
  listagem sai ordenada por `dataEntrada` crescente, com `id` desempatando.
- Todos os filtros do `GET` são opcionais, mas `horaInicio` e `horaFim` só valem juntas — meia faixa retorna `400`,
  assim como faixa invertida. A faixa casa por **interseção**: uma busca por 08:00–09:00 encontra quem se inscreveu
  para 07:30–09:30. As pontas são abertas, então 07:00–08:00 não entra na busca por 08:00–09:00.
- `pacienteId` ausente ou inexistente retorna `404`; paciente inativo retorna `422`, como nas demais criações de
  registro. Entradas de paciente inativado somem da listagem, mas continuam removíveis pelo `DELETE`.
- Inscrever o mesmo paciente no mesmo dia e na **mesma faixa exata** ainda ativa retorna `409`. Faixas apenas
  sobrepostas (08:00–09:00 e 08:30–09:30) são interesses distintos e convivem. O `409` vale inclusive sob
  concorrência: requisições simultâneas passam juntas pela checagem prévia, e quem perde esbarra no índice único
  parcial da `V37` — que o service converte no mesmo `409`, nunca num `500`.
- A listagem recusa com `400` acima de **5000 registros**, mesmo teto das agendas de aulas e sessões: a rota não é
  paginada e a resposta é única. Na prática a fila ativa é pequena, então o teto é rede de segurança.
- `DELETE` é remoção lógica: a entrada some da listagem e o `DELETE` repetido retorna `404`, mas a linha permanece
  para o histórico de quem foi chamado a partir da fila.
- Escrita e leitura exigem `ADMIN`, `PROFISSIONAL` ou `RECEPCAO`: quem preenche vaga aberta é a recepção.

## Avaliações Fisioterapêuticas

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/avaliacoes-fisioterapeuticas` | Criar avaliação fisioterapêutica para um paciente |
| `GET` | `/avaliacoes-fisioterapeuticas/{id}` | Buscar avaliação fisioterapêutica por ID |
| `GET` | `/avaliacoes-fisioterapeuticas/paciente/{pacienteId}` | Listar avaliações fisioterapêuticas do paciente (paginado) |
| `PUT` | `/avaliacoes-fisioterapeuticas/{id}` | Atualizar dados da avaliação fisioterapêutica |

Campos obrigatórios: `pacienteId`, `dataAvaliacao`, `queixaFuncional`, `escalaDor` (0 a 10) e `diagnosticoFisioterapeutico`.

### Pontos de dor (mapa corporal)

Pontos marcados sobre o desenho do corpo, ligados à avaliação ou à reavaliação (#249). Acesso igual ao das
avaliações, inclusive no histórico, que fica sob `/pacientes`.

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/avaliacoes-fisioterapeuticas/{id}/pontos-dor` | Pontos da avaliação |
| `PUT` | `/avaliacoes-fisioterapeuticas/{id}/pontos-dor` | Substitui o conjunto de pontos da avaliação |
| `GET` | `/reavaliacoes/{id}/pontos-dor` | Pontos da reavaliação |
| `PUT` | `/reavaliacoes/{id}/pontos-dor` | Substitui o conjunto de pontos da reavaliação |
| `GET` | `/pacientes/{pacienteId}/pontos-dor` | Histórico do paciente agrupado por registro |

- O `PUT` recebe `{ "pontos": [...] }` (pontos sem `id`), **substitui** o conjunto inteiro — lista vazia apaga
  todos — e responde a lista gravada, já com os `id`s.
- Cada ponto: `vista` (`FRENTE`, `COSTAS`, `LATERAL_DIREITA`, `LATERAL_ESQUERDA`), `x` e `y` de 0 a 1 relativos ao
  `viewBox` do desenho, `desenhoVersao` (inteiro ≥ 1), `intensidade` opcional (0 a 10) e `observacao` opcional
  (até 200 caracteres). Coordenada fora de 0–1, vista inválida, `desenhoVersao` < 1 ou mais de 50 pontos → `400`.
- O histórico devolve `[{ "origem": "AVALIACAO" | "REAVALIACAO", "registroId", "data", "pontos": [...] }]`, do
  registro mais antigo para o mais recente; `data` é a `dataAvaliacao` ou a `dataReavaliacao`. Só aparecem os
  registros com pontos.

### Opções pré-definidas (#248)

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/avaliacoes/opcoes` | Catálogo dos campos estruturados de anamnese, avaliação e reavaliação, com as opções de cada um, e dos achados da análise postural por vista |

O catálogo traz `campos: [{campo, rotulo, selecao, comResultado, opcoes: [{valor, rotulo, ativa}], campoComplemento}]`.
`campo` é o nome da propriedade nos DTOs, `selecao` é `UNICA` ou `MULTIPLA`, `comResultado` só é `true` em
`testesFuncionais` e `ativa: false` marca opção aposentada (exibir, não oferecer). `campoComplemento` é o nome da
propriedade de texto livre que acompanha o campo.

Desde a #256, o catálogo traz também `achadosPorVista: [{vista, opcoes: [{valor, rotulo, ativa}]}]`, um grupo por vista
na ordem `FRENTE`, `COSTAS`, `LADO_DIREITO`, `LADO_ESQUERDO`: são os valores aceitos em `achados` da
[análise postural](#análises-posturais-simetrógrafo-virtual).

Os DTOs de criação, edição e resposta de `/anamneses`, `/avaliacoes-fisioterapeuticas` e `/reavaliacoes` ganharam os
campos estruturados, todos opcionais e sem alterar os campos de texto existentes:

- Anamnese: `regioesDor`, `condicoesSaude`, `objetivosOpcoes` (listas), `nivelAtividadeFisicaOpcao` (texto) e os
  complementos `regioesDorComplemento`, `condicoesSaudeComplemento`, `nivelAtividadeFisicaComplemento`,
  `objetivosComplemento`.
- Avaliação e reavaliação (mesmos nomes): `achadosPosturais` (lista), `padraoRespiratorioOpcao`, `equilibrioOpcao`,
  `coordenacaoMotoraOpcao` (texto), `testesFuncionais` (lista de `{teste, resultado}`) e os complementos
  `achadosPosturaisComplemento`, `padraoRespiratorioComplemento`, `equilibrioComplemento`,
  `coordenacaoMotoraComplemento`, `testesFuncionaisComplemento`. A reavaliação tem também `regioesDor` e
  `regioesDorComplemento`.

As listas sempre saem na resposta (vazias quando não há nada); valor fora do catálogo → `400`. Semântica do PUT e
listas: [regras de negócio](regras-de-negocio.md#opções-pré-definidas-anamnese-avaliação-e-reavaliação).

## Análises Posturais (simetrógrafo virtual)

Especificação funcional completa em [`simetrografo-virtual.md`](simetrografo-virtual.md).

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/avaliacoes-posturais` | Criar análise postural (status `RASCUNHO`) para um paciente e vista — solta, de uma avaliação ou de uma reavaliação |
| `GET` | `/avaliacoes-posturais/{id}` | Buscar análise por ID (com métricas calculadas) |
| `GET` | `/avaliacoes-posturais/paciente/{pacienteId}` | Listar todas as análises ativas do paciente (soltas, de avaliações e de reavaliações), da mais recente à mais antiga |
| `GET` | `/avaliacoes-posturais/avaliacao-fisioterapeutica/{avaliacaoId}` | Listar análises ativas da avaliação |
| `PATCH` | `/avaliacoes-posturais/{id}/vinculo` | Vincular, trocar ou remover o vínculo da análise com uma avaliação ou reavaliação |
| `PUT` | `/avaliacoes-posturais/{id}` | Atualizar landmarks, linha de prumo, calibração, observações e achados (apenas `RASCUNHO`) |
| `PUT` | `/avaliacoes-posturais/{id}/foto` | Enviar/substituir a foto da análise (multipart, JPEG/PNG até 2 MB, apenas `RASCUNHO`) |
| `GET` | `/avaliacoes-posturais/{id}/foto` | Recuperar o binário da foto da análise |
| `PATCH` | `/avaliacoes-posturais/{id}/concluir` | Concluir análise (exige pontos obrigatórios completos e foto) |
| `PATCH` | `/avaliacoes-posturais/{id}/cancelar` | Cancelar análise (exclusão lógica) |

`vista` aceita `FRENTE`, `COSTAS`, `LADO_DIREITO` ou `LADO_ESQUERDO`. A análise nasce em `RASCUNHO` e cada
avaliação e cada reavaliação admite no máximo **uma análise ativa por vista** (duplicata retorna `409`); a análise
solta não tem esse limite.

### Achados por vista (#256)

`POST` e `PUT` aceitam `achados`, uma lista opcional com os valores de `achadosPorVista` de `GET /avaliacoes/opcoes`
para a vista da análise (ex.: `["ROTACAO_CERVICAL", "GENO_VALGO"]` numa análise `FRENTE`). A resposta sempre traz
`achados` (vazia quando não há nada). Repetidos são descartados; no `PUT`, a lista ausente mantém a atual e a lista
vazia limpa. Achado fora do catálogo ou de outra vista → `400`; na análise `CONCLUIDA` o `PUT` continua `422`.

### Paciente e vínculo

A criação exige `pacienteId`; `avaliacaoFisioterapeuticaId` e `reavaliacaoId` são opcionais e exclusivos — sem
nenhum dos dois a análise nasce **solta**. A resposta traz `pacienteId`, `avaliacaoFisioterapeuticaId` e
`reavaliacaoId` (os dois últimos nulos quando não há o vínculo).

`PATCH /avaliacoes-posturais/{id}/vinculo` recebe `{ "avaliacaoFisioterapeuticaId": n|null, "reavaliacaoId": n|null }`
e substitui o vínculo atual; os dois nulos deixam a análise solta. Responde a análise atualizada e vale também para
análise `CONCLUIDA`.

| Situação (criação ou vínculo) | Status |
|---|---|
| Avaliação e reavaliação informadas juntas | `400` |
| Paciente, avaliação ou reavaliação inexistente | `404` |
| Avaliação ou reavaliação de outro paciente | `422` |
| Paciente inativo (só na criação) | `422` |
| Destino já tem análise ativa da mesma vista | `409` |

### Landmarks

Coordenadas são **normalizadas (0 a 1)** relativas à imagem; valores fora do intervalo retornam `400`. Os códigos
válidos dependem da vista — código de outra vista retorna `422`:

| Vista | Códigos aceitos |
|---|---|
| `FRENTE` / `COSTAS` | `OLHO_ESQ`, `OLHO_DIR`, `OMBRO_ESQ`, `OMBRO_DIR`, `QUADRIL_ESQ`, `QUADRIL_DIR`, `JOELHO_ESQ`, `JOELHO_DIR`, `TORNOZELO_ESQ`, `TORNOZELO_DIR` |
| `LADO_DIREITO` / `LADO_ESQUERDO` | `ORELHA`, `OMBRO`, `QUADRIL`, `JOELHO`, `TORNOZELO` |

### Upload da foto

`PUT /avaliacoes-posturais/{id}/foto` recebe `multipart/form-data` com o campo `foto` (JPEG ou PNG, máx. **2 MB**;
o formato é validado pelos *magic bytes* do conteúdo, não pela extensão).

- Apenas análises em `RASCUNHO` aceitam foto; um novo envio **substitui** a anterior. Em análise `CONCLUIDA` retorna `422` (cancele a análise e crie outra).
- Arquivo que não é JPEG/PNG (mesmo renomeado) ou corrompido retorna `400`; acima de 2 MB retorna `413`; acima de **10000 px** por lado retorna `400` (proteção contra decompression bomb).
- Largura e altura em pixels são extraídas apenas do header da imagem (sem decodificar os pixels) e persistidas junto do binário.

O `GET /avaliacoes-posturais/{id}/foto` devolve o binário com `Content-Type` do upload e
`Content-Disposition: inline; filename="avaliacao-postural-{id}.jpg"` (`.png` quando PNG); análise sem foto retorna
`404`. O binário fica em tabela própria (`avaliacoes_posturais_fotos`), fora das listagens e buscas da análise.

### Métricas

O bloco `metricas` da resposta:

- É **somente leitura**: as métricas nunca são aceitas em requisições e são recalculadas a cada `PUT`.
- Métricas cujos pontos ainda não foram marcados vêm `null` (vistas laterais não têm pares, então saem sem desníveis).
- Os ângulos vêm da reta entre os dois pontos (`atan2` sobre as coordenadas normalizadas), no intervalo `(-90, 90]`; positivo indica o ponto da direita da imagem mais baixo, `0` indica pontos nivelados.
- `proporcaoImagem` (largura/altura) corrige a distorção dos eixos em fotos não quadradas; sem ela o cálculo assume imagem quadrada.
- `desvioPrumoNormalizado` é a distância horizontal entre a linha de prumo e a referência do tronco (ponto médio dos acrômios nas vistas frontais, acrômio nas laterais).
- `desvioPrumoCm` **só aparece quando há `calibracaoCmPorUnidade`**; sem calibração, a API responde apenas ângulos e o desvio normalizado.

Ciclo de vida: `RASCUNHO` aceita marcação parcial; `concluir` exige todos os pontos da vista e a foto enviada (senão
`422`); análise `CONCLUIDA` é imutável (novo `PUT`/`concluir` retorna `422`) e `cancelar` faz exclusão lógica,
liberando a vista para uma nova análise.

## Planos de Tratamento

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/planos-tratamento` | Criar plano de tratamento para um paciente |
| `GET` | `/planos-tratamento/{id}` | Buscar plano de tratamento por ID |
| `GET` | `/planos-tratamento/paciente/{pacienteId}` | Listar planos de tratamento do paciente (paginado) |
| `PUT` | `/planos-tratamento/{id}` | Atualizar dados do plano de tratamento |
| `DELETE` | `/planos-tratamento/{id}` | Inativar plano de tratamento |

## Evoluções de Sessão

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/evolucoes-sessao` | Registrar evolução clínica de uma sessão |
| `GET` | `/evolucoes-sessao/{id}` | Buscar evolução por ID |
| `GET` | `/evolucoes-sessao/sessao/{sessaoId}` | Buscar evolução pela sessão vinculada |
| `GET` | `/evolucoes-sessao/paciente/{pacienteId}` | Listar evoluções do paciente, da sessão mais recente para a mais antiga |
| `PUT` | `/evolucoes-sessao/{id}` | Atualizar dados da evolução (parcial): campo ausente mantém; campo opcional com `null` ou texto em branco apaga (#290) |
| `GET` | `/evolucoes-sessao/{id}/pdf` | Exportar a evolução em PDF, com a identificação do paciente e do fisioterapeuta (#250) |

A resposta traz `profissionalId`, `profissionalNome` e `profissionalNumeroRegistro`: um **snapshot** do profissional
da sessão, congelado no momento do registro. Editar depois o cadastro do profissional não reescreve as evoluções já
gravadas, e o `PUT` acima preserva os três campos. Sessões sem profissional vinculado geram evolução com os três
campos `null`. Evoluções anteriores à migration `V32` têm `profissionalNumeroRegistro` `null`, já que o dado não
existia à época do registro.

`relatosQueixasPaciente` (#289) é texto livre e opcional; nas evoluções anteriores à `V64` vem `null`.

## Prontuário em PDF

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/pacientes/{id}/prontuario/pdf?inicio=&fim=` | Prontuário do paciente em PDF (COFFITO 414/2012, #250) |
| `GET` | `/evolucoes-sessao/{id}/pdf` | Uma evolução em PDF |

- Só `ADMIN` e `PROFISSIONAL`; os demais papéis recebem `403` — inclusive sob `/pacientes`, que no resto é da equipe toda
- `inicio` e `fim` (`yyyy-MM-dd`) são opcionais e inclusivos; `inicio > fim` → `400`; paciente ou evolução inexistente → `404`
- Resposta `application/pdf` com `Content-Disposition: attachment; filename="..."`:
  - `prontuario-<slug-do-paciente>-<inicio>-a-<fim>.pdf`; sem período, `prontuario-<slug>-completo.pdf`; com um lado só, o ausente vira `inicio` ou `hoje` (`prontuario-ana-silva-2026-01-01-a-hoje.pdf`, `prontuario-ana-silva-inicio-a-2026-06-30.pdf`);
  - `evolucao-<slug-do-paciente>-<data-da-sessão>.pdf`;
  - o slug é o nome em minúsculas, sem acento, com hífen no lugar de espaços e símbolos
- O que entra no PDF e como o período recorta cada parte: [Prontuário e COFFITO 414/2012](regras-de-negocio.md#prontuário-e-coffito-4142012)

## Relatórios

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/api/relatorios/nfse` | Gerar relatório de emissão de NFSEs por competência (JSON, CSV ou XLSX) |
| `GET` | `/api/relatorios/financeiro?inicio=&fim=` | Relatório financeiro consolidado do estúdio: receita × repasses (JSON) |
| `GET` | `/api/relatorios/financeiro/pdf?inicio=&fim=` | Exportar o relatório financeiro em PDF |
| `GET` | `/api/relatorios/financeiro/xlsx?inicio=&fim=` | Exportar o relatório financeiro em Excel (XLSX) |
| `GET` | `/api/relatorios/pacientes` | Relatório de pacientes: situação, contato, plano, profissional e pendências (JSON) |
| `GET` | `/api/relatorios/pacientes/pdf` | Exportar o relatório de pacientes em PDF |
| `GET` | `/api/relatorios/pacientes/xlsx` | Exportar o relatório de pacientes em Excel (XLSX) |
| `GET` | `/api/relatorios/recebimentos?inicio=&fim=` | Recebimentos do período (pagamentos confirmados por data de pagamento), com totais por forma (JSON) |
| `GET` | `/api/relatorios/recebimentos/pdf?inicio=&fim=` | Exportar os recebimentos em PDF |
| `GET` | `/api/relatorios/recebimentos/xlsx?inicio=&fim=` | Exportar os recebimentos em Excel (XLSX) |
| `GET` | `/api/relatorios/frequencia?inicio=&fim=` | Frequência e faltas por paciente: previstas, realizadas, faltas e taxa de presença (JSON) |
| `GET` | `/api/relatorios/frequencia/xlsx?inicio=&fim=` | Exportar a frequência por paciente em Excel (XLSX) |
| `GET` | `/api/relatorios/aulas-sem-evolucao?inicio=&fim=` | Aulas que já aconteceram e estão sem evolução, com quanto está em dia por profissional (JSON) |
| `GET` | `/api/relatorios/aulas-sem-evolucao/xlsx?inicio=&fim=` | Exportar as aulas sem evolução em Excel (XLSX) |
| `GET` | `/api/relatorios/planos-sem-cobranca?dias=` | Planos ativos sem cobrança vigente ou com ela perto do fim (JSON) |
| `GET` | `/api/relatorios/planos-sem-cobranca/xlsx?dias=` | Exportar os planos sem cobrança em Excel (XLSX) |
| `GET` | `/api/relatorios/ocupacao?semana=&profissionalId=` | Ocupação da grade semanal: alunos, vagas e lista de espera por dia, horário e profissional (JSON) |

## NFSE emitidas

| Método | Endpoint | Descrição |
|---|---|---|
| `POST` | `/api/nfse-emitidas` | Registrar ou atualizar a NFSE emitida de um paciente em uma competência |
| `GET` | `/api/nfse-emitidas/paciente/{pacienteId}` | Listar as NFSEs emitidas registradas para um paciente (paginado) |

`GET` traz `pagamentoId`: preenchido, a nota é de um pagamento e se edita pelas rotas abaixo; nulo, é do registro manual.

## Nota de cada pagamento

Conferência da nota de cada pagamento confirmado, antes e depois da emissão no portal nacional (#303). `ADMIN` e
`FINANCEIRO`. Regras em [`regras-de-negocio.md`](regras-de-negocio.md#nota-de-cada-pagamento).

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/api/nfse/pagamentos?mesPagamento=04/2026&situacao=` | Pagamentos `PAGO` do mês, com a situação da nota (`PENDENTE`, `RASCUNHO`, `EMITIDA`), pendências e avisos. Lista sem paginação, por nome do paciente |
| `GET` | `/api/nfse/pagamentos/{pagamentoId}` | Nota salva ou, se `PENDENTE`, a proposta. Não grava nada |
| `PUT` | `/api/nfse/pagamentos/{pagamentoId}/rascunho` | Salvar o rascunho: `{dados, version}` |
| `DELETE` | `/api/nfse/pagamentos/{pagamentoId}/rascunho?version=` | Descartar o rascunho e voltar à proposta. `204`, mesmo sem rascunho |
| `POST` | `/api/nfse/pagamentos/{pagamentoId}/emitir` | Marcar como emitida: `{dados, numeroNota, dataEmissao, linkArquivo, observacoes, version}` |
| `PUT` | `/api/nfse/pagamentos/{pagamentoId}/emissao` | Corrigir `numeroNota`, `dataEmissao`, `linkArquivo` e `observacoes` de uma nota emitida |

- `dados` é sempre a nota inteira: campo ausente ou em branco fica nulo. O `emitir` grava os `dados` enviados, e não os do
  rascunho, para o registro ser igual ao que estava na tela.
- `pendencias` impedem a emissão; `avisos` só pedem conferência. Cada item traz `campo`, com o caminho no JSON
  (`dados.tomadorCpfCnpj`), e `mensagem`. É o mesmo caminho de `campos` nos erros `400` e `422`.
- `version` vem nula enquanto a nota não foi salva, e só nesse caso pode faltar nas gravações.

| Status | Quando |
|---|---|
| `400` | Campo maior que o permitido, link que não é `http(s)`, mês fora de `MM/AAAA` |
| `404` | Pagamento inexistente |
| `409` `conflict` | Nota já emitida |
| `409` `concurrent-modification` | `version` ausente ou desatualizada |
| `422` | Pagamento que não está `PAGO`; na emissão, campos em branco ou inválidos, todos de uma vez em `campos`; correção de nota ainda não emitida |

## Configuração fiscal

Dados fiscais do estúdio que servem de sugestão inicial para cada NFS-e (#302).

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/api/configuracao-fiscal` | Consultar. **`204` sem corpo** enquanto não houver configuração. `ADMIN` e `FINANCEIRO` |
| `PUT` | `/api/configuracao-fiscal` | Criar ou substituir. Só `ADMIN` |

- O `PUT` substitui a configuração inteira: opcional ausente ou em branco fica nulo. O primeiro save vai sem `version`; os
  seguintes devolvem a recebida. Versão ausente ou desatualizada responde `409` `concurrent-modification`.
- O `cnpj` é aceito com ou sem máscara, numérico ou alfanumérico, e gravado sem máscara, com os dígitos verificadores
  conferidos.
- Os códigos são texto, com os zeros à esquerda. O campo da DPS de cada um e os valores aceitos estão no OpenAPI. Fora do
  tamanho ou do domínio do leiaute, a resposta é `400` com o campo em `campos`.
- `aliquotaSimplesNacional` vai de `0` a `99.99`, com até duas casas: é o que o `pTotTribSN` comporta no leiaute 1.02.
- `modeloDescricaoServico` precisa conter o marcador `{competencia}`, trocado por `MM/AAAA`.
- Com `informarIbsCbs` `true`, `cstIbsCbs` e `classificacaoTributariaIbsCbs` são obrigatórios (`400`, com o nome do campo em
  `detail`).

## Dashboard

| Método | Endpoint | Descrição |
|---|---|---|
| `GET` | `/dashboard/resumo` | Resumo consolidado para o painel inicial (pacientes, profissionais, pagamentos e aulas do mês) |
| `GET` | `/dashboard/indicadores?meses=12` | Séries mensais de receita, aulas e pacientes (novos/inativados). Só `ADMIN` |
| `GET` | `/dashboard/aulas-por-profissional?inicio=&fim=` | Ranking de aulas realizadas por profissional no período. Só `ADMIN` |

## Preferências do usuário

`PUT /users/me/preferencias` exige todos os campos: `idioma` (`PT_BR`, `EN_US`, `ES_ES`), `tema` (`CLARO`,
`ESCURO`), `notificacoesEmail` e `notificacoesPush`. Quando o usuário ainda não tem preferências salvas,
`GET /users/me/preferencias` retorna os valores padrão (`idioma=PT_BR`, `tema=CLARO`, `notificacoesEmail=true`,
`notificacoesPush=false`).

## Paginação

Os endpoints de listagem suportam os query params padrão do Spring:

```
GET /pacientes?page=0&size=10&sort=nome,asc
GET /profissionais?page=0&size=10&sort=nome,asc
```

`sort` com um campo que o recurso não tem (ex.: `GET /users?sort=role`, campo que deixou de existir com a #131)
responde `400` `bad-request`, com o nome do campo no `detail`.

O endpoint `GET /pacientes` também suporta filtros opcionais por `nome`, `email`, `cpf`, `telefone` e `ativo`. Quando `ativo` é omitido, retorna apenas pacientes ativos.

```
GET /pacientes?nome=maria&email=email.com&cpf=123&telefone=119&ativo=true&page=0&size=10&sort=nome,asc
GET /pacientes?ativo=false
```

O endpoint `GET /profissionais` também suporta filtros opcionais por `nome`, `email`, `tipoContrato`, `percentualPagamentoAula` e `ativo`. Quando `ativo` é omitido, retorna apenas profissionais ativos.

```
GET /profissionais?nome=paula&email=email.com&tipoContrato=PJ&percentualPagamentoAula=45.00&ativo=true&page=0&size=10&sort=nome,asc
GET /profissionais?ativo=false
GET /profissionais/1/relatorio-pagamento?inicio=2025-02-01&fim=2025-02-28
GET /profissionais/1/relatorio-pagamento/pdf?inicio=2025-02-01&fim=2025-02-28
GET /profissionais/1/relatorio-pagamento/xlsx?inicio=2025-02-01&fim=2025-02-28
GET /api/relatorios/nfse?competencia=04/2026
GET /api/relatorios/nfse?competencia=04/2026&notaAnteriorEmitida=false&formato=XLSX
```

O endpoint `GET /pagamentos` (restrito a `ADMIN`) suporta filtros por `status` (repetível), `vencimentoDe`,
`vencimentoAte`, `pacienteId` e `formaPagamento` — ver [Listagem global e inadimplência](#listagem-global-e-inadimplência).

O tamanho padrão de página é controlado por `APP_PAGINACAO_TAMANHO_PADRAO` (default `10`) — ver
[`deploy.md`](deploy.md#variáveis-de-ambiente). O teto de `size` é `2000` (`spring.data.web.pageable.max-page-size`), fixado porque o frontend pede o
histórico de um paciente numa página desse tamanho.

### Listagens por paciente

As listagens de sub-recursos por paciente são paginadas (#100) e devolvem o mesmo formato de `/pacientes`
(`{content, page:{size, number, totalElements, totalPages}}`). Sem `sort`, saem do registro mais recente para o mais
antigo; `id` é sempre acrescentado como último critério, então a ordem é estável entre páginas. Registros sem
valor no campo ordenado (`horario`, `dataFimPrevista`, `valor` da NFS-e) ficam no fim, em qualquer direção. Um campo de `sort` fora
da lista abaixo é recusado com `400`.

| Rota | Ordenação padrão | Campos aceitos em `sort` |
|---|---|---|
| `GET /pagamentos/paciente/{id}` | `dataVencimento,desc` | `dataVencimento`, `valor`, `status` |
| `GET /aulas/paciente/{id}` | `data,desc` | `data`, `horario`, `realizada` |
| `GET /sessoes/paciente/{id}` | `data,desc` | `data`, `horario`, `status`, `tipo` |
| `GET /avaliacoes-fisioterapeuticas/paciente/{id}` | `dataAvaliacao,desc` | `dataAvaliacao` |
| `GET /reavaliacoes/paciente/{id}` | `dataReavaliacao,desc` | `dataReavaliacao` |
| `GET /planos-tratamento/paciente/{id}` | `dataInicio,desc` | `dataInicio`, `dataFimPrevista` |
| `GET /api/nfse-emitidas/paciente/{id}` | `competencia,desc` | `competencia`, `dataEmissao`, `valor` |

```
GET /aulas/paciente/1?page=0&size=20
GET /sessoes/paciente/1?page=1&size=10&sort=horario,asc
```

`GET /evolucoes-sessao/paciente/{id}` continua devolvendo o histórico completo em array, pela decisão registrada em
[`regras-de-negocio.md`](regras-de-negocio.md#por-que-a-listagem-não-é-paginada-decisão-da-158). Quem precisa do
período inteiro de aulas ou sessões para montar uma agenda usa `GET /aulas` e `GET /sessoes` com `pacienteId`.

## Relatório de pagamento — contrato JSON (Angular-friendly)

A resposta do endpoint `GET /profissionais/{id}/relatorio-pagamento` é estruturada em sub-objetos para facilitar o consumo direto no Angular sem mapeamentos adicionais:

```json
{
  "profissional": {
    "id": 1,
    "nome": "Paula Mendes",
    "cpf": "12345678900",
    "tipoContrato": "PJ",
    "percentualPagamentoAula": 45.00,
    "numeroRegistro": "350544-F"
  },
  "periodo": {
    "inicio": "2025-02-01",
    "fim": "2025-02-28"
  },
  "resumo": {
    "totalAulas": 8,
    "quantidadePagamentos": 2,
    "totalPagamentosBruto": 400.00,
    "totalProfissional": 90.00
  },
  "pagamentos": [
    {
      "pagamentoId": 5,
      "valorPagamento": 200.00,
      "quantidadeAulasPagamento": 8,
      "quantidadeAulasNoPeriodo": 4,
      "valorBaseAula": 25.00,
      "totalProfissional": 45.00
    }
  ],
  "aulas": [
    {
      "aulaId": 10,
      "data": "2025-02-03",
      "pacienteId": 2,
      "pacienteNome": "Ana",
      "pagamentoId": 5,
      "valorPagamento": 200.00,
      "quantidadeAulasPagamento": 8,
      "valorBaseAula": 25.00,
      "percentualPagamentoAula": 45.00,
      "valorProfissional": 11.25
    }
  ],
  "geradoEm": "2025-03-01T10:00:00"
}
```

### Exportação PDF/XLSX

Os endpoints `GET /profissionais/{id}/relatorio-pagamento/pdf` e `GET /profissionais/{id}/relatorio-pagamento/xlsx` retornam o relatório como anexo:

| Endpoint | `Content-Type` | `Content-Disposition` |
|---|---|---|
| `/relatorio-pagamento/pdf` | `application/pdf` | `attachment; filename="relatorio-pagamento-profissional-{id}-{inicio}-{fim}.pdf"` |
| `/relatorio-pagamento/xlsx` | `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` | `attachment; filename="relatorio-pagamento-profissional-{id}-{inicio}-{fim}.xlsx"` |

Os dois formatos trazem o mesmo cabeçalho de identificação do JSON — incluindo `Número de registro`, exibido como `-` quando o profissional não tem o campo preenchido.

O XLSX possui três abas: `Resumo`, `Pagamentos` e `Aulas`. O PDF apresenta as mesmas informações em layout único, com tabelas para pagamentos e aulas.

## Resumo do dashboard — contrato JSON

A resposta de `GET /dashboard/resumo` consolida contadores do banco em um único objeto para consumo direto pelo painel inicial:

```json
{
  "pacientes": {
    "totalAtivos": 10,
    "totalInativos": 2
  },
  "profissionais": {
    "totalAtivos": 3,
    "totalInativos": 1
  },
  "pagamentos": {
    "totalPendentes": 5,
    "totalPagos": 8,
    "totalVencidos": 2,
    "receitaMesAtual": 1600.00
  },
  "aulas": {
    "totalRealizadasMesAtual": 40,
    "totalAgendadasMesAtual": 20
  },
  "geradoEm": "2026-04-29T10:00:00"
}
```

- `receitaMesAtual` — soma dos pagamentos com status `PAGO` e `dataPagamento` dentro do mês corrente. Só vem preenchida para `ADMIN` e `FINANCEIRO`; para `PROFISSIONAL` e `RECEPCAO` é `null` (os contadores continuam iguais para toda a equipe).
- `totalAgendadasMesAtual` — aulas com `realizada = false` e `data` dentro do mês corrente vinculadas a pacientes ativos.
- `totalRealizadasMesAtual` — aulas com `realizada = true` e `data` dentro do mês corrente vinculadas a pacientes ativos.

## Indicadores do dashboard — contrato JSON

`GET /dashboard/indicadores?meses=12` (padrão 12, de 1 a 24) devolve três séries com um item por mês, do mais antigo ao atual, incluindo os meses zerados. `mes` é `AAAA-MM`:

```json
{
  "meses": 12,
  "receita": [{ "mes": "2025-11", "receita": 1600.00 }],
  "aulas": [{ "mes": "2025-11", "realizadas": 40, "agendadas": 5 }],
  "pacientes": [{ "mes": "2025-11", "novos": 3, "inativados": 1 }],
  "geradoEm": "2026-10-17T10:00:00"
}
```

`GET /dashboard/aulas-por-profissional?inicio=2026-01-01&fim=2026-06-30` (datas inclusivas, até 366 dias; sem os dois, o mês atual) devolve o ranking ordenado por `totalRealizadas` decrescente:

```json
[
  { "profissionalId": 2, "nome": "Paula Mendes", "totalRealizadas": 30 },
  { "profissionalId": 1, "nome": "Ana Lima", "totalRealizadas": 12 }
]
```

Os critérios de cada série e as limitações da série de pacientes estão em [`regras-de-negocio.md`](regras-de-negocio.md#indicadores-do-dashboard).

## Relatório de emissão de NFSEs

O endpoint `GET /api/relatorios/nfse` exige `competencia` no formato `MM/AAAA` e aceita os filtros opcionais `notaAnteriorEmitida`, `cpfNaNota`, `tomadorId` e `formato` (`JSON`, `CSV` ou `XLSX`). Ele retorna os pagamentos confirmados (`PAGO`) com `dataPagamento` dentro da competência informada, de pacientes ativos ou inativos.

`cpfCnpj` só vem preenchido para quem deseja CPF na nota: o do [tomador](#tomadores) vinculado, se houver, senão o do
paciente. Com tomador, `nome` é o dele e `pacienteNome` diz de qual aluno é a aula. Quem deseja CPF na nota e não tem
CPF nem tomador sai com `pendencia` preenchida — a falta de CPF não derruba mais o relatório. Regras completas em
[`regras-de-negocio.md`](regras-de-negocio.md#nfse).

Contrato JSON:

```json
[
  {
    "nome": "Ana Souza",
    "cpfCnpj": "11122233344",
    "valorPago": 250.00,
    "competencia": "04/2026",
    "descricaoServico": "Aulas de Pilates - Competência 04/2026",
    "notaAnteriorEmitida": false,
    "dataPagamento": "2026-04-10",
    "observacoes": "",
    "pacienteId": 1,
    "cpfNaNota": true,
    "pendencia": null,
    "pacienteNome": "Ana Souza",
    "tomadorId": null
  }
]
```

O campo `notaAnteriorEmitida` é preenchido com base nas NFSEs efetivamente registradas: é `true` quando existe uma NFSE emitida para o paciente em uma competência anterior à consultada (ver seção abaixo). CSV e XLSX são retornados como anexo com nome `relatorio-nfse-{MM-AAAA}.{ext}`, com as colunas `CPFNaNota` (Sim/Não), `Pendencia` e `Paciente` ao final.

## Relatório financeiro — contrato JSON

`GET /api/relatorios/financeiro?inicio=2026-02-01&fim=2026-02-28` (datas inclusivas, até 366 dias) consolida o
fechamento do estúdio no período. Só `ADMIN` e `FINANCEIRO`. Período ausente, invertido ou acima do teto retorna `400`;
período sem movimento retorna tudo zerado.

```json
{
  "periodo": { "inicio": "2026-02-01", "fim": "2026-02-28" },
  "receita": { "quantidadePagamentos": 4, "total": 1000.00 },
  "repasses": {
    "totalAulas": 8,
    "total": 90.00,
    "profissionais": [
      {
        "profissionalId": 1,
        "nome": "Paula Mendes",
        "percentualPagamentoAula": 45.00,
        "totalAulas": 8,
        "quantidadePagamentos": 2,
        "totalPagamentosBruto": 400.00,
        "totalProfissional": 90.00
      }
    ]
  },
  "inadimplencia": { "quantidadePagamentos": 1, "total": 250.00 },
  "resultadoLiquido": 910.00,
  "geradoEm": "2026-03-01T10:00:00"
}
```

Cada item de `repasses.profissionais` é o `resumo` do [relatório de pagamento](#relatório-de-pagamento--contrato-json-angular-friendly)
do profissional no mesmo período. Os critérios de cada bloco estão em
[`regras-de-negocio.md`](regras-de-negocio.md#relatório-financeiro-consolidado).

As exportações `/pdf` e `/xlsx` usam o mesmo cálculo e voltam como anexo
(`Content-Disposition: attachment; filename="relatorio-financeiro-{inicio}-{fim}.{ext}"`). O XLSX tem as abas
`Resumo` e `Repasses`; o PDF traz as mesmas informações numa página.

## Relatório de pacientes — contrato JSON

`GET /api/relatorios/pacientes` (#230) lista os pacientes por nome, sem paginação. Só `ADMIN` e `RECEPCAO`. Filtros,
todos opcionais:

| Parâmetro | Valores | Efeito |
|---|---|---|
| `situacao` | `ATIVOS` (padrão), `INATIVOS`, `TODOS` | Situação do cadastro |
| `semPlanoAtivo` | `true` | Só pacientes **ativos** sem plano ativo, mesmo com `situacao=TODOS` |
| `cadastroIncompleto` | `true` | Só pacientes com ao menos uma pendência |
| `mesNascimento` | `1`–`12` | Aniversariantes do mês; fora do intervalo, `400` |
| `profissionalId` | id | Pacientes cuja próxima aula não realizada é desse profissional |

`false` nos filtros booleanos é o mesmo que ausente. `situacao` inválida ou resultado acima de 5.000 linhas retorna
`400`.

```json
{
  "filtros": {
    "situacao": "TODOS",
    "semPlanoAtivo": false,
    "cadastroIncompleto": false,
    "mesNascimento": null,
    "profissionalId": null,
    "profissionalNome": null
  },
  "totais": { "total": 123, "ativos": 47, "inativos": 76, "comPendencia": 30 },
  "pacientes": [
    {
      "id": 7,
      "nome": "Bruna Souza",
      "cpf": "12345678901",
      "telefone": "45999990001",
      "email": "bruna@email.com",
      "dataNascimento": "1989-12-03",
      "idade": 36,
      "ativo": true,
      "dataCadastro": "2026-01-10",
      "dataInativacao": null,
      "planoAtivo": {
        "id": 10,
        "tipo": "MENSAL",
        "frequenciaSemanal": "DUAS_VEZES",
        "diasSemana": ["MONDAY", "WEDNESDAY"],
        "horario": "08:00:00",
        "valor": 300.00
      },
      "profissional": { "id": 5, "nome": "Paula Mendes" },
      "pendencias": []
    }
  ],
  "geradoEm": "2026-11-25T10:00:00"
}
```

- `pendencias`: lista de `SEM_CPF`, `SEM_EMAIL`, `SEM_TELEFONE`, `SEM_DATA_NASCIMENTO` e `SEM_PLANO_ATIVO`, nessa
  ordem.
- `planoAtivo`, `profissional`, `idade`, `dataNascimento`, `dataCadastro` e `dataInativacao` podem vir `null`.
- `totais` conta as linhas retornadas, depois dos filtros.

As exportações `/pdf` e `/xlsx` aceitam os mesmos filtros, trazem as mesmas linhas e totais e voltam como anexo
(`Content-Disposition: attachment; filename="relatorio-pacientes-{situacao}-{data}.{ext}"`, com a situação em
minúsculas e a data do dia). O XLSX tem as abas `Resumo` e `Pacientes`; o PDF é em paisagem. As regras estão em
[`regras-de-negocio.md`](regras-de-negocio.md#relatório-de-pacientes).
## Relatório de recebimentos — contrato JSON

`GET /api/relatorios/recebimentos?inicio=2026-11-01&fim=2026-11-30` lista os pagamentos confirmados no período pela
**data de pagamento** (datas inclusivas, até 366 dias). Só `ADMIN` e `FINANCEIRO`. Filtros opcionais:
`formaPagamento` (`PIX`, `DINHEIRO`, `CARTAO_CREDITO`, `CARTAO_DEBITO`, `TRANSFERENCIA` ou `NAO_INFORMADA`, para os
confirmados sem forma registrada) e `pacienteId`. Período ausente, invertido, acima do teto ou com mais de 5.000
linhas retorna `400`, assim como uma `formaPagamento` fora da lista. Período sem movimento retorna zeros.

```json
{
  "periodo": { "inicio": "2026-11-01", "fim": "2026-11-30" },
  "filtros": { "formaPagamento": null, "pacienteId": null },
  "resumo": {
    "quantidadePagamentos": 2,
    "total": 550.00,
    "porFormaPagamento": [
      { "formaPagamento": "PIX", "descricao": "PIX", "quantidade": 1, "total": 300.00 },
      { "formaPagamento": "DINHEIRO", "descricao": "Dinheiro", "quantidade": 0, "total": 0.00 },
      { "formaPagamento": "CARTAO_CREDITO", "descricao": "Cartão de crédito", "quantidade": 0, "total": 0.00 },
      { "formaPagamento": "CARTAO_DEBITO", "descricao": "Cartão de débito", "quantidade": 0, "total": 0.00 },
      { "formaPagamento": "TRANSFERENCIA", "descricao": "Transferência", "quantidade": 0, "total": 0.00 },
      { "formaPagamento": "NAO_INFORMADA", "descricao": "Não informada", "quantidade": 1, "total": 250.00 }
    ]
  },
  "recebimentos": [
    {
      "pagamentoId": 10,
      "pacienteId": 1,
      "pacienteNome": "Ana Souza",
      "valor": 300.00,
      "dataPagamento": "2026-11-05",
      "formaPagamento": "PIX",
      "dataVencimento": "2026-11-05",
      "periodoInicio": "2026-11-01",
      "periodoFim": "2026-11-30",
      "planoId": 3,
      "frequenciaSemanal": "DUAS_VEZES"
    }
  ],
  "geradoEm": "2026-12-01T09:00:00"
}
```

`porFormaPagamento` traz sempre as seis formas, nessa ordem, mesmo zeradas; a soma delas é o `total`. As linhas vêm
por `dataPagamento`, nome do paciente e `pagamentoId`. Os critérios estão em
[`regras-de-negocio.md`](regras-de-negocio.md#relatório-de-recebimentos).

As exportações `/pdf` e `/xlsx` aceitam os mesmos filtros, trazem as mesmas linhas e totais e voltam como anexo
(`Content-Disposition: attachment; filename="relatorio-recebimentos-{inicio}-{fim}.{ext}"`). O XLSX tem as abas
`Resumo` e `Recebimentos` (com linha de total); o PDF é em paisagem.

## Relatório de frequência — contrato JSON

`GET /api/relatorios/frequencia` (#233), para `ADMIN` e `RECEPCAO`. Parâmetros:

| Parâmetro | Valores | Efeito |
|---|---|---|
| `inicio`, `fim` | `YYYY-MM-DD`, obrigatórios | Período das aulas, inclusivo, até 366 dias |
| `profissionalId` | id | Conta só as aulas desse profissional |
| `pacienteId` | id | Só esse paciente |
| `taxaMaxima` | `0`–`100` (aceita decimal) | Só pacientes com presença **abaixo** do valor; fora da faixa, `400` |

Só contam aulas com data anterior a hoje (fuso do estúdio): `consideradoAte` é o menor entre `fim` e ontem. Período
inteiro no futuro devolve lista vazia e totais zerados, não erro. As linhas vêm pela menor presença, depois mais
faltas, nome e id.

```json
{
  "periodo": { "inicio": "2026-11-01", "fim": "2026-11-30" },
  "consideradoAte": "2026-11-24",
  "filtros": { "profissionalId": null, "profissionalNome": null, "pacienteId": null, "taxaMaxima": 75 },
  "totais": { "pacientes": 1, "aulasPrevistas": 3, "aulasRealizadas": 1, "faltas": 2, "taxaPresenca": 33.3 },
  "pacientes": [
    {
      "pacienteId": 7,
      "pacienteNome": "Bruno Lima",
      "ativo": true,
      "aulasPrevistas": 3,
      "aulasRealizadas": 1,
      "faltas": 2,
      "taxaPresenca": 33.3,
      "ultimaAulaRealizada": "2026-11-03"
    }
  ],
  "geradoEm": "2026-11-25T10:00:00"
}
```

- `taxaPresenca` é percentual de 0 a 100 com 1 casa decimal (arredondamento `HALF_UP`), igual no JSON e no XLSX; nos
  `totais` é `null` quando não há aula considerada. `ultimaAulaRealizada` é `null` quando nenhuma foi realizada.
- `profissionalNome` vem preenchido quando o `profissionalId` existe.
- `400` (`application/problem+json`, mensagem em `detail`): período ausente, invertido ou acima de 366 dias,
  `taxaMaxima` fora de 0–100 ou não numérica, resultado acima de 5.000 linhas.
- `GET /api/relatorios/frequencia/xlsx` aceita os mesmos parâmetros e devolve
  `attachment; filename="relatorio-frequencia-{inicio}-{fim}.xlsx"`, com as abas `Resumo` e `Frequência`.

## Relatório de aulas sem evolução — contrato JSON

`GET /api/relatorios/aulas-sem-evolucao?inicio=2026-12-01&fim=2026-12-31` lista as aulas do período (datas inclusivas,
até 366 dias) que já aconteceram e não têm evolução (#234, #293). Só `ADMIN`. Filtros opcionais:

- `profissionalId`: restringe as linhas e o resumo às aulas desse profissional
- `situacao` (`NAO_MARCADA` ou `REALIZADA_SEM_EVOLUCAO`): restringe **só as linhas**; o resumo não muda

Período ausente, invertido, acima do teto ou com mais de 5.000 pendências, ou `situacao` desconhecida, retorna `400`.

| Campo | Significado |
|---|---|
| `resumo.totalAulas`, `porProfissional[].quantidade` | Pendentes: `naoMarcadas + realizadasSemEvolucao` |
| `totalConsideradas` | `comEvolucao` + pendentes |
| `percentualEmDia` | `comEvolucao ÷ totalConsideradas`, inteiro e arredondado para baixo; `null` sem aulas |
| `aulas[].diasAtraso` | Dias corridos da aula até hoje (`0` se foi hoje) |

Os totais se repetem no resumo e em cada profissional. As linhas vêm por data, horário (sem horário por último) e nome
do paciente. `porProfissional` vem por nome, inclui quem está 100% em dia e traz o grupo `Sem profissional`
(`profissionalId` nulo) por último. O critério está em
[`regras-de-negocio.md`](regras-de-negocio.md#relatório-de-aulas-sem-evolução).

A exportação `/xlsx` aceita os mesmos filtros e volta como anexo
(`relatorio-aulas-sem-evolucao-{inicio}-{fim}.xlsx`), com as abas `Resumo` e `Aulas`.

## Relatório de planos sem cobrança — contrato JSON

`GET /api/relatorios/planos-sem-cobranca?dias=15` (#292) lista as renovações que faltam lançar. Para `ADMIN`,
`RECEPCAO` e `FINANCEIRO`. `dias` é a antecedência, de 0 a 60 (padrão 15); fora disso, `400`.

| Campo | Significado |
|---|---|
| `planos[].situacao` | `SEM_COBRANCA`, `ENCERRADO` ou `A_ENCERRAR` |
| `planos[].periodoFim`, `diasRestantes`, `aulasRealizadas`, `aulasPacote` | Da última cobrança de pacote do paciente; `null` em `SEM_COBRANCA`. `diasRestantes` é negativo em `ENCERRADO` |
| `planos[].periodoInicioSugerido` | Para preencher o `POST /pagamentos` |
| `totais.valorNaoLancado` | Soma do valor dos planos `SEM_COBRANCA` e `ENCERRADO` |

As regras e a ordem estão em [`regras-de-negocio.md`](regras-de-negocio.md#relatório-de-planos-sem-cobrança). A
exportação `/xlsx` aceita o mesmo parâmetro e traz as mesmas linhas (`relatorio-planos-sem-cobranca-{data}.xlsx`).

## Relatório de ocupação da grade — contrato JSON

`GET /api/relatorios/ocupacao` (#235), para `ADMIN` e `RECEPCAO`, mostra a grade da semana: por data, horário e
profissional, quantos alunos estão marcados, quantas vagas restam e quantos inscritos da lista de espera cobrem aquele
horário. Parâmetros opcionais: `semana` (qualquer data da semana, `yyyy-MM-dd`; padrão: a semana de hoje no fuso do
estúdio) e `profissionalId`. Data ou id malformados retornam `400`. Não há exportação.

```json
{
  "semana": { "inicio": "2026-11-23", "fim": "2026-11-29" },
  "capacidadePorHorario": 3,
  "filtros": { "profissionalId": null, "profissionalNome": null },
  "totais": { "aulas": 9, "ocupacao": 8, "semProfissional": 1, "capacidade": 9, "vagas": 3 },
  "celulas": [
    {
      "data": "2026-11-23",
      "diaSemana": "MONDAY",
      "horario": "08:00:00",
      "profissional": { "id": 5, "nome": "Paula" },
      "ocupacao": 2,
      "capacidade": 3,
      "vagas": 1,
      "lotado": false,
      "dentroDaDisponibilidade": true,
      "listaEspera": 0,
      "alunos": [{ "id": 7, "nome": "Bruna" }, { "id": 8, "nome": "Carlos" }]
    }
  ],
  "geradoEm": "2026-11-25T10:00:00"
}
```

- As células vêm ordenadas por data, horário (sem horário por último) e nome do profissional (sem profissional por
  último). Os `alunos` de cada célula vêm por nome.
- `capacidade`, `vagas` e `dentroDaDisponibilidade` são `null` nas células que não contam vaga (sem profissional ou
  sem horário). Fora da disponibilidade do profissional, `vagas` é `0` e `dentroDaDisponibilidade`, `false`.
- `totais.ocupacao` soma as células com profissional; `totais.semProfissional`, as aulas sem profissional;
  `capacidade` e `vagas` somam só as células que contam vaga e estão na disponibilidade.

As regras de agrupamento, disponibilidade e lista de espera estão em
[`regras-de-negocio.md`](regras-de-negocio.md#relatório-de-ocupação-da-grade).

## NFSE emitidas — registro fiscal

Para que o relatório use dados reais em `notaAnteriorEmitida`, a última NFSE emitida de cada paciente é persistida por competência através de `POST /api/nfse-emitidas`. O registro é idempotente por `(paciente, competência)`: se já existir uma nota para o paciente na competência informada, ela é atualizada; caso contrário, é criada.

- `pacienteId` e `dataEmissao` são obrigatórios; o paciente precisa existir (404 caso contrário) e pode estar inativo: quem pagou e foi inativado depois continua devendo a nota (#239). `dataEmissao` não pode ser futura (422 caso contrário).
- `competencia` é obrigatória no formato `MM/AAAA` (400 quando fora do formato).
- `numeroNota` é opcional e limitado a 60 caracteres (400 quando excedido); `valor` e `observacoes` são opcionais; quando informado, `valor` deve ser maior que zero (422 caso contrário).
- `linkArquivo` é opcional: o endereço do arquivo da nota no serviço de armazenamento da clínica (Drive, Dropbox etc.), devolvido na resposta e na listagem por paciente (#295). Aceita só `http://` ou `https://`, sem espaços e com até 2048 caracteres (400 com o campo `linkArquivo` em `campos` caso contrário). Texto em branco é gravado como nulo. Como o registro substitui todos os campos, omitir `linkArquivo` numa atualização apaga o link, como ocorre com `observacoes`.
- A unicidade vale só entre as notas do registro manual: as [notas ligadas a pagamentos](#nota-de-cada-pagamento) não são alteradas por esta rota.
- O registro é idempotente por `(paciente, competência)` inclusive sob concorrência: requisições simultâneas para o mesmo par resolvem para uma única nota (a colisão da constraint única é repetida automaticamente como atualização).

`GET /api/nfse-emitidas/paciente/{pacienteId}` retorna uma página das notas registradas do paciente, da competência mais
recente para a mais antiga — ver [Listagens por paciente](#listagens-por-paciente).

## Ver também

- [`regras-de-negocio.md`](regras-de-negocio.md) — regras por domínio
- [`arquitetura.md`](arquitetura.md#tratamento-de-erros) — contrato de erro e mapeamento de exceções
- [`operacao.md`](operacao.md#compressão-de-respostas-gzip) — compressão das respostas
