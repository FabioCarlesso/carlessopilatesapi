# Regras de Negócio

Fonte única das regras de negócio da API. O `docs/context.md` guarda o modelo de dados e as decisões de
design; o comportamento por endpoint está em [`api.md`](api.md).

## Segurança

- Autenticação stateless com Spring Security e JWT
- Senhas são armazenadas com `BCryptPasswordEncoder`
- O segredo JWT vem de `JWT_SECRET`; não há segredo fixo no código
- JWT inclui claims `roles` (lista), `userId` e `tokenVersion`; a cada requisição o filtro valida se o usuário ainda existe, está ativo e se a versão do token corresponde à versão atual do usuário antes de reconstruir o contexto de segurança
- O access token é curto (`jwt.expiration-ms`, default 15 min); a sessão é mantida pelo **refresh token** (`jwt.refresh-expiration-ms`, default 7 dias), emitido junto no login. Um token vazado deixa de valer em minutos, sem obrigar o usuário a logar várias vezes ao dia
- O refresh token é opaco (32 bytes aleatórios, Base64 URL-safe) e persistido em `refresh_tokens` **apenas como hash SHA-256**, como em `password_reset_tokens`
- `POST /auth/refresh` **rotaciona**: o token apresentado é marcado como usado (`used_at`) e um novo par access + refresh é emitido. Cada login abre uma **família** (`family_id`) que agrupa a cadeia de rotações; o novo refresh token herda a família e ganha prazo cheio a partir da rotação, **limitado ao teto absoluto da sessão** (`jwt.refresh-session-max-ms`, default 30 dias desde o login, gravado em `family_expires_at`). Rotacionar não estende a sessão além do teto, então um token roubado não a mantém viva para sempre
- Reapresentar um refresh token já rotacionado **dentro da tolerância** (`jwt.refresh-reuse-grace-ms`, default 10 s após a rotação) é tratado como retentativa de boa-fé — resposta perdida, duas abas renovando juntas: retorna `401`, mas a sessão continua com o sucessor já emitido e nada é contado como reuso. A contrapartida é que, se quem rotacionou primeiro foi um atacante, o reuso do dono legítimo nessa janela não derruba a sessão roubada; por isso a janela é de segundos. `0` desliga a tolerância
- Fora da tolerância, reapresentar um refresh token já rotacionado é tratado como vazamento: a família inteira é revogada (`revoked_at`), a resposta é `401` e o contador `pilates.refresh.tokens.reusados` é incrementado. Tanto quem roubou quanto o dono legítimo precisam logar de novo; outras sessões do mesmo usuário (outros logins) não são afetadas. A revogação sobrevive à exceção (`noRollbackFor`) — sem isso o rollback desfaria a revogação. Sessão já encerrada (logout, troca de senha, inativação ou reuso anterior) é checada **antes** do reuso: um token antigo dela recebe `401` sem ser contado como vazamento, para a métrica não gerar falso positivo
- A busca do refresh token usa lock pessimista, então duas rotações simultâneas do mesmo token são serializadas e a segunda recebe `401` (dentro da tolerância, sem derrubar a sessão). O frontend deve, ainda assim, serializar o refresh (uma única chamada em voo por vez) e reler o token mais recente antes de tentar de novo
- O refresh token guarda o `token_version` do usuário na emissão: troca ou redefinição de senha invalida access **e** refresh tokens antigos. Usuário inativado também não renova a sessão. Nos dois casos a família é revogada
- `POST /auth/logout` revoga a **sessão inteira** (a família do refresh token informado), não só o token: se o cliente apresentar uma cópia já rotacionada, o sucessor dela também cai. É idempotente (`204` mesmo para token desconhecido ou já revogado, para não servir de oráculo). O access token em uso continua válido até expirar — por isso ele é curto
- Limpeza diária (`RefreshTokenCleanupScheduler`, `app.refresh-token.cron-limpeza`, default 03:30) remove de `refresh_tokens` as famílias que passaram do teto absoluto e as revogadas há mais de 1 dia — cada rotação grava uma linha nova, e sem a limpeza a tabela cresceria para sempre
- Rate limiting de `/auth/login`: 5 tentativas falhas por e-mail em janela de 15 minutos retorna `429 Too Many Requests`
- Rate limiting por origem (IP), somado ao por e-mail, em `/auth/login` e `/auth/forgot-password` (`LoginAttemptService`, baldes separados por endpoint): 20 tentativas em 15 minutos da mesma origem retornam `429`, qualquer que seja o e-mail — barra quem varia o e-mail a cada tentativa (credential stuffing). Limite e janela são configuráveis (`app.rate-limit.ip.max-tentativas`, `app.rate-limit.ip.janela-minutos`, ambos `> 0`; valor inválido impede a subida) e mais folgados que o por e-mail para não punir vários usuários atrás do mesmo NAT. A tentativa é **reservada** nos dois baldes antes do trabalho caro (bcrypt no login, consulta e envio de e-mail no `forgot-password`), checando e contando numa só operação atômica: uma rajada concorrente não passa inteira pela checagem enquanto o bcrypt roda. No login a reserva é devolvida no sucesso — contam só as falhas —, mas o sucesso **não** zera as falhas anteriores da origem (senão o atacante intercalaria logins na própria conta); no `forgot-password` toda solicitação conta. Uma requisição barrada por um dos baldes não consome a cota do outro
- A origem vem da conexão (`ClientIpResolver`). O `X-Forwarded-For` só é considerado quando a conexão chega de um proxy listado em `app.security.trusted-proxies` (IPs ou CIDRs); nesse caso vale o primeiro endereço não confiável lido da direita para a esquerda, e o que estiver à esquerda dele — que o cliente pode forjar — é descartado. Porta e colchetes que alguns balanceadores acrescentam (`203.0.113.10:51234`, `[2001:db8::1]:443`) são removidos; entrada que não é IP (ex.: `unknown`) cai no endereço da conexão. Endereços IPv6 são agrupados pelo prefixo `/64`, que um assinante costuma receber inteiro — contar por endereço completo deixaria rotacionar endereços para nunca atingir o limite. Sem proxies configurados (padrão), o cabeçalho é ignorado. Atrás de proxy sem essa configuração, todos os clientes compartilham o IP do proxy e o limite por IP vira um bloqueio global; para não passar despercebido, a primeira requisição com `X-Forwarded-For` vinda de rede interna sem proxy configurado gera um `WARN` no log. Nos logs, o IP aparece mascarado (`LogMasker.ip`: `203.0.113.***`), como o e-mail
- Os dois baldes vivem em memória: zeram a cada restart e valem **por instância**. Com mais de uma réplica, cada uma conta separadamente e o limite efetivo se multiplica pelo número de réplicas — escalar horizontalmente exige mover o estado para um armazenamento compartilhado (ex.: Redis)
- Autorização por papel (#131), com menor privilégio: `PROFISSIONAL` acessa prontuário e agenda, `RECEPCAO` agenda, planos e pagamentos, `FINANCEIRO` planos, pagamentos e NFSe; os três leem pacientes, profissionais, bloqueios e o resumo do dashboard. `ADMIN` acessa tudo. A matriz completa está em [`api.md`](api.md#autorização-por-papel). Rota não citada no `SecurityConfig` é negada a todos (`denyAll`), então controller novo precisa de regra explícita
- O papel `PACIENTE` existe só como reserva para o portal do paciente (#173): fica fora de `GET /users/roles` e nenhuma rota de negócio o aceita
- Um usuário pode acumular papéis e acessa a soma das áreas deles. O conjunto não pode ficar vazio, e `POST`/`PUT /users` recusam papel reservado (`PACIENTE`) com `422`. A proteção do último ADMIN ativo olha a presença de `ADMIN` no conjunto: tirar o `ADMIN` dele é rebaixamento mesmo que outro papel continue
- A autoridade vem do banco a cada requisição, não do claim `roles` do JWT: mudar o papel de um usuário vale na requisição seguinte, sem esperar o token expirar
- Não há cadastro público de usuários: `POST /auth/register` foi removido na #132 (criação só por ADMIN em `POST /users`), então não há rota de registro a limitar
- Admin não pode inativar a própria conta nem alterar o próprio perfil de acesso (`422 Unprocessable Entity`)
- O sistema deve manter ao menos um usuário `ADMIN` ativo: não é permitido inativar nem rebaixar para `USER` o último administrador ativo (`422 Unprocessable Entity`)
- Usuários com `ativo=false` não conseguem fazer login e tokens emitidos antes da inativação deixam de autorizar rotas protegidas
- A inativação é feita por `PATCH /users/{id}/inativar` (o `DELETE /users/{id}` está deprecated e aplica as mesmas regras). Inativar quem já está inativo responde `204`
- `PATCH /users/{id}/ativar` volta `ativo=true` e o usuário passa a fazer login de novo. A rota é idempotente: reativar quem já está ativo responde `204` sem alterar nada. Não há restrição de quem pode ser reativado, inclusive um ADMIN
- Inativar e reativar não revogam tokens (`token_version` não muda; decisão da #211). Durante a inativação eles são recusados pelo filtro JWT e pelo refresh, mas os que ainda não expiraram (access de 15 min, refresh de 7 dias) e não foram apresentados durante a inativação voltam a valer após a reativação
- Usuário autenticado pode trocar a própria senha via `PUT /users/me/senha`: precisa informar `senhaAtual`, `novaSenha` (mínimo 8 caracteres) e `confirmacaoNovaSenha`; senha atual incorreta, confirmação divergente ou reuso da senha atual retornam `422 Unprocessable Entity`; a nova senha é armazenada com `BCryptPasswordEncoder` e access e refresh tokens emitidos antes da troca passam a retornar `401 Unauthorized`
- CORS permite o frontend Angular configurado em `CORS_ALLOWED_ORIGINS` (padrão `http://localhost:4200`), sem `Access-Control-Allow-Credentials`: os tokens viajam no corpo e no header `Authorization`, nunca em cookie
- Token ausente, inválido ou expirado em rota protegida retorna `401`; usuário sem `ADMIN` em `/admin/**` retorna `403`
- A listagem global `GET /pagamentos` (e o `HEAD` equivalente), a exportação dela em `GET /pagamentos/xlsx` e as rotas `/pagamentos/{id}/cobrancas/**`, `/pagamentos/{id}/correcao` e `/pagamentos/{id}/correcoes` são restritas a `ADMIN` (`403` para os demais): são da gestão de inadimplência. O `POST /pagamentos` e as demais rotas de `/pagamentos/**` seguem a área de cobrança (`ADMIN`, `RECEPCAO`, `FINANCEIRO`)
- `GET /dashboard/indicadores` e `GET /dashboard/aulas-por-profissional` são restritos a `ADMIN` (`403` para os demais): são gestão do negócio. `GET /dashboard/resumo` é da equipe toda, mas a `receitaMesAtual` só vem preenchida para `ADMIN` e `FINANCEIRO` (`null` para os demais): valor faturado é informação financeira

### Vínculo com o profissional

O usuário com o papel `PROFISSIONAL` pode ser vinculado ao cadastro de profissional dele (#255). É assim que o sistema sabe "qual profissional sou eu": o frontend abre a agenda já filtrada no `profissionalId` do `GET /users/me`.

- Um profissional tem no máximo um usuário (índice único parcial da V54). Vincular um profissional que já tem usuário devolve `409`, inclusive na corrida entre dois vínculos simultâneos.
- Só usuário com o papel `PROFISSIONAL` é vinculado; sem ele, `422`. Tirar o papel `PROFISSIONAL` num `PUT` remove o vínculo junto.
- Só profissional ativo recebe vínculo novo (`422` para inativo). Inativar o profissional depois não desfaz o vínculo, e reenviar o mesmo profissional não revalida.
- O `PUT /users/{id}` é parcial: `profissionalId` ausente mantém o vínculo. A remoção explícita é por `PATCH /users/{id}/profissional` com `profissionalId: null`, como no profissional padrão do paciente.
- O vínculo não restringe o que o profissional vê: a agenda continua aberta a todos os profissionais pelo filtro.

## Recuperação de senha (esqueci minha senha)

- `POST /auth/forgot-password` recebe `email` e sempre retorna `200` com resposta genérica, independentemente de o e-mail existir ou pertencer a um usuário ativo, para evitar enumeração de usuários
- Rate limiting reaproveitando `LoginAttemptService` (mesmo limite de login: 5 solicitações por e-mail em 15 minutos); acima do limite retorna `429 Too Many Requests`. Chaves cujas tentativas já saíram da janela são removidas do mapa em memória tanto ao consultar o limite quanto periodicamente por `LoginAttemptCleanupScheduler` (a cada 15 min, para os baldes por e-mail e por IP), evitando crescimento ilimitado de memória via solicitações não autenticadas
- Quando o e-mail pertence a um usuário ativo, qualquer token de redefinição anterior ainda válido é invalidado e um novo token aleatório (32 bytes, Base64 URL-safe) é gerado e salvo em `password_reset_tokens` **apenas como hash SHA-256**, com expiração configurável (`app.email.reset-password-token-ttl-minutos`, default 30 min — a mesma propriedade usada no texto do e-mail, evitando divergência entre o prazo real e o exibido ao usuário); o token em texto puro nunca é persistido, apenas enviado por e-mail. Apenas o token da solicitação mais recente é válido
- O e-mail é montado a partir do template Thymeleaf `password-reset.html` e enviado de forma assíncrona (`@Async`) via `EmailSender`, sem bloquear a resposta do `forgot-password`
- `POST /auth/reset-password` recebe `token`, `novaSenha` (mínimo 8 caracteres) e `confirmacaoNovaSenha`; token inexistente, expirado ou já utilizado retorna `422 Unprocessable Entity` com mensagem genérica ("Token inválido ou expirado"), assim como confirmação de senha divergente. A busca do token usa lock pessimista (`@Lock(PESSIMISTIC_WRITE)`, mesmo padrão de `UserRepository.findByEmailForUpdate`) para impedir que duas requisições concorrentes redimam o mesmo token de uso único
- Ao redefinir com sucesso, a senha é armazenada com `BCryptPasswordEncoder` e o `token_version` do usuário é incrementado (invalidando JWTs e refresh tokens emitidos antes da redefinição) através do mesmo `UserService.aplicarNovaSenha` reaproveitado por `PUT /users/me/senha` e pelo CRUD administrativo de usuários; o token de redefinição é marcado como usado (`used_at`), não podendo ser reutilizado
- A troca de provedor de e-mail (SMTP → SES, por exemplo) é feita apenas registrando uma nova implementação de `EmailSender` e ajustando `EmailConfig`/`app.email.provider`, sem alterar `PasswordResetService`

## Pacientes

- Um paciente pode ter **apenas um plano ativo** por vez
- Pacientes **inativos** não recebem novas cobranças nem têm aulas geradas
- Consultas de aulas não retornam registros associados a pacientes inativos — exceto os indicadores históricos do dashboard (ver [Indicadores do dashboard](#indicadores-do-dashboard))
- O cadastro grava `dataCadastro` com a data do dia. Inativar grava `dataInativacao` com a data do dia, e inativar quem já está inativo não muda essa data; reativar a limpa
- **Fisioterapeuta padrão** (#245): opcional. As aulas geradas pelo pagamento nascem com ele; trocar o profissional
  de uma aula é exceção (folga, ausência) e não muda o padrão, e trocar o padrão não muda as aulas já geradas
  - Vínculo novo exige profissional ativo (`422`). O padrão que já existe continua mesmo se o profissional for
    inativado depois, mas a geração não usa profissional inativo: as aulas nascem sem profissional
  - Os pacientes anteriores à V49 ficam sem padrão; a recepção escolhe

## Tomadores da NFSE

- Tomador é quem recebe a nota quando não é o próprio paciente: o responsável por alunos menores ou a empresa que paga as aulas (#229). **Um tomador atende vários pacientes** — irmãos com o mesmo responsável, funcionários da mesma empresa — e cada pagamento deles continua sendo uma nota
- `nome` e `cpfCnpj` são obrigatórios. O CPF/CNPJ é gravado só com dígitos e precisa ter 11 ou 14 (`400`); é único entre tomadores (`409`), com `UNIQUE` e `CHECK` de formato no banco. Os dígitos verificadores são conferidos na tela, não na API, como no CPF do paciente
- O endereço é opcional, com o código IBGE do município (#303); a NFS-e o exige quando o tomador tem CNPJ
- O vínculo com o paciente muda só por `PATCH /pacientes/{id}/tomador`, nunca pelo `PUT` do paciente: assim, desmarcar "CPF na nota" não apaga o tomador
- Tomador inativo não recebe vínculo novo (`422`); os pacientes já vinculados continuam com ele, e as notas deles seguem saindo no tomador. Inativar é soft delete, como em pacientes e profissionais

## Profissionais

- Tipos de contrato: `CLT`, `PJ`, `AUTONOMO`
- O `percentualPagamentoAula` representa o percentual recebido por aula ministrada
- Profissionais inativos são mantidos no banco (soft delete)
- **CREFITO obrigatório para profissional ativo** ([#250](https://github.com/FabioCarlesso/carlessopilatesapi/issues/250)): todos os profissionais do estúdio são fisioterapeutas, e a evolução copia o `numeroRegistro` do cadastro no momento do registro — sem ele, o prontuário sai sem a identificação que a [COFFITO 414/2012](#prontuário-e-coffito-4142012) exige. `POST /profissionais` sem número (ou em branco) e `PUT /profissionais/{id}` que deixaria o ativo sem número retornam `400` com `detail` "Número de registro no CREFITO é obrigatório". O `PUT` é parcial, então vale o estado resultante: omitir o campo mantém o número atual, e só é recusado quando o cadastro ainda não tem número. `PATCH /profissionais/{id}/ativar` de quem não tem número retorna `422` com o mesmo `detail` — complete o cadastro antes. O profissional inativo pode ficar sem número (inclusive limpá-lo com string vazia)
- Profissionais ativos cadastrados antes da regra continuam ativos sem número até a próxima edição; a tela lista quem está sem (`numeroRegistro: null`) para ajuste
- O relatório de pagamento considera apenas aulas `realizada = true` vinculadas ao profissional, dentro do período informado e associadas a pacientes ativos
- A consulta do relatório de pagamento consolida dados da aula, paciente, pagamento e contagem de aulas por pagamento em um único `JOIN` com `GROUP BY`, sem round-trips adicionais
- Valor por aula no relatório: `valor do pagamento / quantidade de aulas do pagamento`
- Valor devido ao profissional por aula: `valor por aula * percentualPagamentoAula / 100`
- O relatório retorna um contrato Angular-friendly com sub-objetos `profissional`, `periodo`, `resumo`, `pagamentos`, `aulas` e `geradoEm`. O bloco `pagamentos` agrega aulas pelo `pagamentoId` para facilitar a exibição financeira em UIs
- O relatório de pagamento é limitado a períodos de até 366 dias e até 5.000 aulas para evitar exportações excessivas em memória
- A exportação em PDF e XLSX reusa o mesmo cálculo do endpoint JSON. PDF usa OpenPDF; XLSX usa Apache POI (abas `Resumo`, `Pagamentos`, `Aulas`). Os endpoints retornam `Content-Disposition: attachment` com nome `relatorio-pagamento-profissional-{id}-{inicio}-{fim}.{ext}`

## Disponibilidade dos Profissionais

- Cada profissional tem faixas semanais de atendimento: um dia da semana (`DayOfWeek`) e um intervalo de horário
  `[horaInicio, horaFim)`, no horário local do estúdio (`app.fuso-horario`), sem conversão (#216)
- **A disponibilidade é informativa, como o bloqueio de agenda.** Não impede gerar, atribuir ou remarcar aula nem
  agendar sessão: `GET /profissionais/{id}/disponibilidades/verificar` alimenta o aviso do frontend e a decisão
  continua humana. Exceções por data (férias, folga pontual) são papel do bloqueio de agenda, não desta grade
- `horaInicio` precisa ser anterior a `horaFim` (`422`); a faixa não atravessa a meia-noite
- Faixas do mesmo profissional no mesmo dia não se sobrepõem (`409`); encostar é permitido (12:00–14:00 e
  14:00–19:00). A sobreposição é a interseção estrita `horaInicio < fimNovo AND horaFim > inicioNovo`, e o `PUT`
  exclui a própria faixa da checagem
- A checagem de sobreposição é serializada pelo mesmo `SELECT ... FOR UPDATE` no profissional usado pela capacidade
  por horário (#106): duas gravações simultâneas de faixas que se cruzam leriam a tabela sem a outra e passariam
  juntas. Foi preferido a uma exclusion constraint porque o PostgreSQL não tem tipo de intervalo para `TIME` — seria
  preciso montar um `tsrange` sobre uma data fictícia, mais a extensão `btree_gist` para a igualdade de profissional
  e dia —, e porque o lock mantém um padrão só e a mensagem de erro controlada pela aplicação. O banco ainda garante
  `hora_inicio < hora_fim` e o domínio de `dia_semana` por `CHECK`
- Profissional inativo não recebe nem altera faixas (`422`); a leitura e a exclusão continuam liberadas, para limpar a
  grade de quem saiu
- `verificar` responde `true` quando o profissional não tem nenhuma faixa: sem configuração, não há aviso. Com faixas
  cadastradas, um dia sem faixa responde `false`
- A listagem sai ordenada por dia da semana, de segunda a domingo (ordem do `DayOfWeek`), e por `horaInicio`. A
  ordenação é feita na aplicação, porque `dia_semana` guarda o nome do dia e a ordem alfabética não é a da semana
- A exclusão é física: a faixa é configuração, não histórico, e nenhum outro registro a referencia
- Locking otimista (`version`) e auditoria (`EntidadeAuditavel`) seguem o padrão das demais entidades editáveis
- Autorização: leitura para toda a equipe, escrita só para `ADMIN` — o mesmo recorte de `/profissionais`

## Planos de Pagamento

- Tipos e duração: `MENSAL` (1 mês), `TRIMESTRAL` (3 meses), `ANUAL` (12 meses)
- A quantidade de dias da semana selecionados deve corresponder exatamente à frequência contratada (1x, 2x ou 3x)
- Ao criar um novo plano, o plano ativo anterior é automaticamente inativado
- **Trocar de plano não mexe nos pagamentos já lançados.** O período já cobrado no plano antigo continua dele, e a
  primeira cobrança do plano novo só começa depois desse período (#266, ver [Scheduler](#scheduler-processos-automáticos)).
  Para corrigir o valor de um pagamento, a troca de plano não serve

## Frequência de Aulas

| Frequência | Vezes/semana | Aulas por mês (pacote) |
|---|---|---|
| `UMA_VEZ` | 1 | 4 |
| `DUAS_VEZES` | 2 | 8 |
| `TRES_VEZES` | 3 | 12 |

O plano é mensal, mas com **limite de aulas** (#243): cada pagamento cobre um pacote de `aulasPorMes × meses do tipo`
aulas (MENSAL ×1, TRIMESTRAL ×3, ANUAL ×12). Consumido o pacote, começa o pagamento seguinte (a renovação). Um mês
com cinco segundas não gera a quinta aula num plano 1x/semana: ela é a primeira do pacote seguinte.

### Cobrança proporcional

Há meses em que o paciente faz menos sessões que o pacote — faz 8 e vai viajar, fazendo 5 (#262). A quantidade fica
**na cobrança**, não no plano: o plano continua com o pacote e o valor de sempre, e a renovação seguinte volta ao
pacote cheio sozinha. Trocar de plano por um mês inativaria o anterior e faria as renovações repetirem o pacote
reduzido.

- Cada pagamento guarda o próprio pacote (`aulasPacote`), de 1 até o pacote do plano. Ausente na criação, vale o do
  plano; a renovação do scheduler (desligada desde a #271) sempre grava o do plano
- As aulas são as **primeiras** `aulasPacote` datas a partir de `periodoInicio`, e o `periodoFim` é a última delas:
  com 5 sessões, o período termina na quinta aula e a renovação começa no dia seguinte. Se a viagem cai no meio do
  período, a recepção remarca as aulas
- Valor sugerido = `valor do plano × aulasPacote ÷ pacote do plano`, em 2 casas, meio para cima (multiplicar antes de
  dividir, para não somar o arredondamento do valor por aula). É só sugestão: a recepção pode informar outro valor, e
  com pacote reduzido o mínimo igual ao valor do plano não vale
- A cobrança que o scheduler já gerou é ajustada por `PATCH /pagamentos/{id}/pacote`, enquanto não estiver paga
  (depois, pela [correção](#correção-de-pagamento-pago)) e só se for a cobrança mais recente do plano. O ajuste trava o pagamento
  (`findByIdForUpdate`), e a confirmação passa a usar o mesmo lock: sem ele, o UPDATE da confirmação sobrescreveria um ajuste feito ao mesmo tempo
- O ajuste leva junto as aulas já geradas (#284), mudando só o necessário, para preservar remarcações e trocas de
  profissional: no pacote menor saem as últimas aulas, no maior entram as datas que faltam, a reserva é aplicada ou
  desfeita, e o `valor_base` é repartido de novo. Se isso mexeria em aula realizada, confirmada, com sessão, ou de
  feriado ou reservada com data passada, ou se a cobrança tem aula convertida com complemento: `409`
- O repasse não muda: ele já divide o valor do pagamento pelas aulas dele, então R$ 250 ÷ 5 rende o mesmo por aula
  que R$ 400 ÷ 8

### Reserva de horário

O paciente que vai ficar ausente (viagem) paga um percentual do valor da sessão pelas aulas do período de ausência, e
os horários dele ficam guardados (#263). A reserva combina com a cobrança proporcional na mesma cobrança: X aulas
normais e Y reservadas.

- **Na cobrança:** `reservaInicio`/`reservaFim` (inclusivos, os dois juntos) no `POST /pagamentos` ou no
  `PATCH /pagamentos/{id}/pacote`. As datas do pacote dentro do período viram **aulas reservadas**; o período precisa
  conter ao menos uma (`422`). Uma ponta só ou o fim antes do início é `400`. O `PATCH` substitui tudo: sem as datas, a
  cobrança fica sem reserva
- **Percentual:** `app.cobranca.percentual-reserva` (env `APP_COBRANCA_PERCENTUAL_RESERVA`, padrão `70`). A cobrança
  guarda o percentual com que foi criada (`percentualReserva`), para que mudar a configuração não altere cobranças e
  conversões antigas
- **Valor sugerido:** `valor do plano × (normais × 100 + reservadas × percentual) ÷ (pacote do plano × 100)`, em 2
  casas, meio para cima — R$ 400 com 8 aulas, 5 normais e 3 reservadas: 5 × R$ 50 + 3 × R$ 35 = **R$ 355,00**; ausência
  no pacote inteiro: R$ 280,00. É sugestão: com reserva, o mínimo igual ao valor do plano não vale
- **Aula reservada:** nasce com a cobrança, com o horário e o fisioterapeuta padrão do plano, `realizada = true` e
  `reservada = true` — o modelo da aula de feriado (#244), com uma diferença: **ela ocupa a vaga**. Conta na capacidade
  do horário (`countConcorrentesDoProfissional` conta toda aula com profissional e horário, realizada ou não) e aparece
  na grade de ocupação. Por isso, na geração e na troca de profissional ela passa pela checagem de vaga, como a aula
  normal; com o padrão lotado, nasce sem profissional
- **Efeitos:** consome o pacote (entra em `aulasRealizadas`); gera repasse pelo profissional da aula, sobre o valor
  base dela; fica fora do relatório de frequência — não é presença nem falta — e do relatório de aulas sem evolução;
  entra em `aulasSemProfissional` quando não tem profissional. Uma data reservada que cai num feriado continua
  reservada (já é paga pelo percentual)
- **Não se realiza, remarca nem atende** aula reservada (`409` no `realizar` e no `remarcar`, `422` no atendimento):
  para isso, converta-a antes. A troca de profissional é aceita, conferindo a vaga
- **Valor base e repasse:** na geração, o valor do pagamento é repartido entre as aulas criadas por peso — normal = 1,
  reservada = percentual ÷ 100 —, com os centavos do arredondamento na última aula, e cada aula guarda a sua parte
  (`aulas.valor_base`). O repasse usa esse valor (R$ 50 e R$ 35 no exemplo), e não mais o valor do pagamento dividido
  igualmente pelas aulas, que daria a média (R$ 44,375) para as duas. Aulas anteriores à V57 não têm valor base e
  continuam no cálculo antigo: o repasse de meses já fechados não muda
- **Conversão** (`PATCH /aulas/{id}/converter-reserva`, área de cobrança): o paciente voltou antes e quer usar o
  horário. A aula vira normal e pendente — a capacidade do horário é conferida de novo, com o mesmo lock da atribuição
  — e nasce uma cobrança `COMPLEMENTO`, `PENDENTE`, com a diferença: `valor base × (100 − percentual) ÷ percentual`
  (R$ 35 → R$ 15) ou o `valorComplemento` informado; vencimento em `app.cobranca.vencimento-dias` a partir de hoje.
  O valor base da aula passa a ser base + complemento (R$ 50). Aula não reservada: `409`

### Cobrança complementar

- `tipo = COMPLEMENTO`, ligada à aula convertida (`aulaComplementoId`), com o período no dia da aula e pacote de 1
- Não gera aulas, não serve de base para a renovação do scheduler e não tem pacote para ajustar (`422`
  no `PATCH /pagamentos/{id}/pacote`)
- O `UNIQUE (plano_id, periodo_inicio)` virou índice único parcial só dos pacotes (V57): dois complementos do mesmo
  plano podem cair na mesma data
- Entra como qualquer pagamento na listagem e no XLSX de cobranças, nos recebimentos, no financeiro e na NFS-e

## Pagamentos

- Status: `PENDENTE` → `PAGO` ou `VENCIDO`
- Valor não pode ser menor que o valor do plano, exceto na [cobrança proporcional](#cobrança-proporcional) (#262) e
  na [reserva de horário](#reserva-de-horário) (#263)
- Não pode haver dois pagamentos para o mesmo plano no mesmo período (`UNIQUE plano_id + periodo_inicio`)
- As aulas do pacote são geradas na **criação** da cobrança, na mesma transação (#284), e `VENCIDO` não as remove.
  Confirmar só registra o pagamento; a cobrança anterior à #284, ainda sem aulas, as gera na confirmação
- A aula realizada gera repasse mesmo com a cobrança em aberto: a clínica assume o risco (#284). Receita, recebimentos,
  inadimplência e NFS-e continuam dependendo do status do pagamento
- `periodoFim` é a **data da última aula do pacote** (#243), calculada na criação e na renovação pelo mesmo método que
  gera as aulas, para os dois nunca divergirem. Antes da #243 era o fim do mês de calendário; os pagamentos já
  existentes não foram recalculados (decisão de 2026-11-26) e mantêm o `periodoFim` antigo
- Toda resposta de pagamento traz `aulasPacote` (tamanho do pacote da cobrança, #262), `valorPorAula` e `aulasRealizadas` (aulas do pagamento
  já realizadas, inclusive as de feriado), para a tela mostrar "X de N"
- A confirmação de pagamento recebe `dataPagamento` no corpo da requisição; se omitida, usa a data atual
- A forma de pagamento (`PIX`, `CARTAO_CREDITO`, `CARTAO_DEBITO`, `DINHEIRO`, `TRANSFERENCIA`) é registrada na **confirmação**, que é quando ela vira fato, e não na criação: a cobrança nasce no scheduler sem saber como o paciente vai pagar (#215). Serve para conferir o caixa e conciliar com o extrato
- Por enquanto a forma é **opcional** na confirmação: sem ela o pagamento é confirmado com a forma nula, como antes. Pagamentos confirmados antes da #215 também ficam sem forma — não há como reconstruí-la. Ela passa a ser obrigatória quando o frontend que a envia (carlessopilatesfe#132) estiver publicado
- O filtro `formaPagamento` da listagem global combina com os demais e só encontra pagamentos com a forma registrada
- A listagem global (`GET /pagamentos`, #196) ordena por `dataVencimento` crescente por padrão — os mais atrasados primeiro — e sempre acrescenta `id` como último critério: as cobranças nascem em lote com o mesmo vencimento, e sem o desempate uma linha poderia trocar de página entre duas requisições. Os campos ordenáveis são uma lista fechada (`dataVencimento`, `valor`, `status`, `paciente.nome`); campo fora dela retorna `400` em vez de chegar ao Spring Data e virar `500`
- A faixa `vencimentoDe`/`vencimentoAte` é inclusiva nas duas pontas e pode ser aberta de um dos lados; invertida retorna `400`
- Dias em atraso não vêm na listagem: derivam de `dataVencimento`, e ordenar por atraso é ordenar por vencimento
- A exportação das cobranças em XLSX (`GET /pagamentos/xlsx`, #232) é a mesma consulta da listagem, com os mesmos filtros, validação e ordenação, mas sem paginação: a planilha traz as mesmas linhas das páginas somadas. Tem teto de **5000** pagamentos; um filtro que passe disso retorna `400` pedindo para restringi-lo, em vez de exportar uma planilha cortada
- Na planilha, **dias em atraso** = dias corridos de `dataVencimento` até hoje (no fuso do estúdio, `app.fuso-horario`), nunca negativo: `0` para o que vence hoje ou depois e para pagamentos `PAGO`. Um `PENDENTE` que já venceu conta atraso mesmo antes de o scheduler das 06:00 marcá-lo como `VENCIDO`
- A planilha traz, por pagamento, a quantidade de contatos de cobrança e a data (`dataContato`) do mais recente, e termina com uma linha de total (quantidade e soma dos valores)

### Correção de pagamento pago

Pagamento `PAGO` era imutável, e erro de lançamento só se corrigia por SQL — o caso de dezembro da paciente 41,
importado do seufisio com R$ 1000 e 5 aulas num plano de 4 aulas por R$ 800 (#267). Agora o `ADMIN` corrige pelo
`PATCH /pagamentos/{id}/correcao`:

- Só pagamento `PAGO`; o em aberto continua sendo ajustado pelo `PATCH /pacote` (#262). O complemento de aula
  convertida não é corrigido aqui: o valor dele compõe o `valor_base` da aula convertida, que pertence a outro
  pagamento — decisão conservadora; corrigir um complemento exige ajustar os dois registros juntos
- `motivo` obrigatório. Cada correção fica em `pagamento_correcoes`, log de inclusão (sem edição nem exclusão), com
  valor, aulas e `periodoFim` antes e depois, aulas removidas, autor (e-mail, snapshot) e hora do estúdio
- **Só valor** (sem `aulasPacote`): nenhuma aula sai e o período não muda
- **Redução** (com `aulasPacote`, de 1 até o pacote atual): ficam as primeiras `aulasPacote` aulas do pagamento por data,
  e as demais são apagadas. O critério é a lista de aulas, e não as datas do pacote, para acertar também o pagamento
  com mais aulas que o pacote (gerado antes do pacote fixo da #243). Não sai aula realizada, de feriado, com sessão
  vinculada ou convertida com complemento, nem reservada cuja data já passou (ela gera repasse depois da data):
  `409`, sem alterar nada. A reservada futura sai. O `periodoFim` passa a ser a última aula do novo pacote, e por isso
  só a cobrança mais recente do plano aceita redução (`422`), como no ajuste da #262
- O valor corrigido é repartido de novo entre as aulas que ficam (`valor_base`, base do repasse), com o rateio da
  geração (#263): a aula reservada pesa o percentual da reserva, a convertida também, e soma o valor do complemento.
  O repasse e os relatórios passam a refletir o valor corrigido — inclusive de meses já fechados, porque a correção é
  justamente do registro daquele mês. NFS-e já emitida para a competência precisa ser tratada à parte
- O pagamento é lido com lock de escrita, como na confirmação e no ajuste de pacote
- Toda resposta de pagamento traz `corrigido` (há correção registrada), calculado numa consulta só por página

### Exclusão de pagamento em aberto

Cobrança lançada por engano — duplicada, no plano ou período errado, de quem não vai continuar — ficava para sempre na
inadimplência, no XLSX e no financeiro do paciente (#272). Agora a área de cobrança a apaga por
`DELETE /pagamentos/{id}`:

- Só `PENDENTE` ou `VENCIDO`. Pagamento `PAGO` não é apagado (`409`): valor e pacote dele se mudam pela
  [correção](#correção-de-pagamento-pago)
- Os contatos de cobrança do pagamento são apagados junto: são sobre uma dívida que deixa de existir
- As aulas da cobrança são apagadas junto (#284). Se alguma foi realizada, é de feriado (mesmo futuro), é reservada com
  data passada, tem confirmação, ausência ou sessão, ou foi convertida com complemento: `409`, sem apagar nada
- Cobrança `COMPLEMENTO` de aula convertida (#263): `422`. A conversão já somou o valor dela ao `valor_base` da aula, e
  apagá-la deixaria o repasse inflado
- Apagada a cobrança, o período fica livre: outra pode ser lançada no mesmo `periodoInicio`
- O pagamento é lido com lock de escrita, como na confirmação e no ajuste de pacote. A exclusão é física, sem
  histórico em tabela: fica uma linha de log com paciente, plano, valor, período, status, aulas e contatos apagados e usuário
- Com a geração automática ligada, apagar a cobrança mais recente de um plano ativo faria o scheduler recriá-la no dia
  seguinte. Por isso a geração está [desligada](#scheduler-processos-automáticos) desde a #271

### Contatos de cobrança

- Registram cada contato do estúdio com o paciente sobre um pagamento em aberto — ligação, mensagem, conversa presencial (#197). Antes disso o histórico ficava fora do sistema, e não dava para saber se um vencido já tinha sido cobrado
- É um **log de inclusão**: não há edição nem exclusão; uma correção entra como novo contato
- `dataContato` vem do cliente (o contato pode ter acontecido antes de ser registrado), mas não pode ser futura **no fuso do estúdio** (`app.fuso-horario`). `registradoPor` e `registradoEm` são do servidor — `registradoPor` é o e-mail do usuário autenticado, gravado como snapshot para que o histórico não mude se o usuário for renomeado ou desativado, e `registradoEm` é a hora do estúdio, não a da JVM: o frontend a exibe sem conversão, e um container em UTC mostraria a hora 3h adiantada
- Pagamento `PAGO` não aceita novos contatos (`422`): não há o que cobrar. Os contatos registrados enquanto ele estava em aberto continuam no histórico. O pagamento é lido com lock de escrita (`findByIdForUpdate`): sem ele, registrar um contato e confirmar o pagamento ao mesmo tempo leriam os dois `PENDENTE`, e o contato entraria num pagamento já pago
- O histórico sai do contato mais recente para o mais antigo (`dataContato`), com `registradoEm` e `id` desempatando contatos do mesmo dia

## NFSE

- O relatório de emissão de NFSEs considera os pagamentos `PAGO` com `dataPagamento` dentro da competência informada, de pacientes **ativos ou inativos**: quem pagou e foi inativado depois continua devendo a nota daquela competência (#229)
- `competencia` é obrigatória no formato `MM/AAAA`; mês deve estar entre `01` e `12`
- O relatório retorna `Nome`, `CPF/CNPJ`, `ValorPago`, `Competencia`, `DescricaoServico`, `NotaAnteriorEmitida`, `DataPagamento`, `Observacoes`, `CPFNaNota`, `Pendencia` e `Paciente` (e, no JSON, `pacienteId` e `tomadorId`)
- **CPF na nota é escolha do paciente** (`cpfNaNota`, padrão `false`, #229). Sem ela, o item sai com `cpfCnpj` nulo — a nota é emitida sem identificar o tomador. Com ela:
  - havendo **tomador** vinculado (ver [Tomadores](#tomadores-da-nfse)), saem o nome e o CPF/CNPJ dele — o caso do aluno menor, com a nota no responsável, ou da empresa que paga as aulas — e `Paciente` diz de qual aluno é a aula;
  - senão, sai o CPF do paciente;
  - se o paciente não tem CPF nem tomador, o item sai com `pendencia` preenchida, **sem derrubar o relatório**. Antes, um único paciente sem CPF fazia a competência inteira responder `422`
- O tomador é ignorado enquanto `cpfNaNota` for `false`, mas o vínculo fica guardado: desmarcar e marcar de novo não obriga a escolher o tomador outra vez
- O filtro opcional `cpfNaNota` retorna só quem deseja (`true`) ou não (`false`) CPF na nota; `tomadorId` retorna as notas de um tomador, de todos os pacientes vinculados
- `DescricaoServico` sai do modelo da [configuração fiscal](#configuração-fiscal); sem configuração, é `Aulas de Pilates - Competência MM/AAAA`
- `NotaAnteriorEmitida` é baseada nas NFSEs emitidas persistidas (`notas_fiscais_emitidas`): `true` quando existe nota registrada para o paciente em competência anterior à consultada
- O filtro opcional `notaAnteriorEmitida` permite retornar apenas registros com ou sem nota anterior emitida
- `formato` aceita `JSON`, `CSV` e `XLSX`; CSV e XLSX retornam `Content-Disposition: attachment` com nome `relatorio-nfse-{MM-AAAA}.{ext}`
- Registros sem nome do paciente, valor positivo ou data de pagamento continuam retornando `422 Unprocessable Entity`; a falta de CPF/CNPJ não é mais erro, e sim `pendencia`
- As NFSEs emitidas são registradas via `POST /api/nfse-emitidas` (upsert por `(paciente, competência)`): paciente inexistente retorna `404`; paciente **inativo é aceito** (#239), porque quem pagou e foi inativado depois continua devendo a nota da competência e aparece no relatório, `competencia` no formato `MM/AAAA` (`400`), `numeroNota` no máximo 60 caracteres (`400`), `dataEmissao` não futura (`422`) e `valor`, quando informado, maior que zero (`422`). O upsert é idempotente mesmo sob concorrência: a colisão da constraint única `(paciente, competência)` é repetida automaticamente como atualização
- O **link do arquivo** da NFSE emitida (`linkArquivo`, #295) é opcional e aceita só endereços `http://` ou `https://` com até 2048 caracteres (`400`); recusar outros esquemas impede que um `javascript:` chegue ao link da tela. Texto em branco vira nulo, e omitir o campo numa atualização apaga o link (o upsert substitui todos os campos). O sistema só guarda o endereço: não faz upload nem acessa o arquivo, e o link não vai para o log, porque pode dar acesso a um documento com CPF
- Timestamps e autoria das NFSEs emitidas seguem a [auditoria de criação/alteração](#auditoria-de-criação-e-alteração)

### Nota de cada pagamento

Cada pagamento `PAGO` tem no máximo uma nota (#303), em três situações: `PENDENTE` (nada salvo), `RASCUNHO` e `EMITIDA`. A
emissão continua manual, no portal nacional: o sistema prepara os dados e registra o resultado.

- **Proposta:** montada a cada consulta, sem gravar, com o que existir no pagamento, no cadastro e na
  [configuração fiscal](#configuração-fiscal). O que falta vem em branco e nas pendências
  - O tomador segue `cpfNaNota`, como no relatório: sem ela, a nota sai sem tomador; com ela, é o tomador vinculado ou o
    próprio paciente, com o endereço do cadastro
  - A competência é o `periodoInicio` do pagamento, e a lista filtra pela `dataPagamento`. Pagamento adiantado, com período
    que ainda não começou, fica com pendência na data de competência até alguém ajustá-la ou o período começar
- **Rascunho:** guarda uma cópia de todos os dados. Aceita campo em branco ou inválido e não altera paciente, tomador nem
  configuração; mudanças feitas neles depois também não chegam à nota. Descartá-lo refaz a proposta
- **Emissão:** exige número, data não futura e nenhuma pendência; os problemas saem todos juntos (`422`). Depois dela, só
  número, data, link e observações mudam (`409` para o resto). Não há como desfazer uma emissão registrada por engano
- Só pagamento `PAGO` aceita nota (`422`), de paciente ativo ou não
- **Pendências** (impedem a emissão), pelo leiaute 1.02 da DPS: obrigatórios, formato e domínio dos códigos, dígitos do CPF
  e do CNPJ, e as regras que cruzam campos:
  - competência não posterior à emissão;
  - regime de apuração obrigatório para ME/EPP e proibido para os demais; com apuração toda pelo Simples, regime especial `0`;
  - alíquota do Simples só para ME/EPP; código de tributação municipal proibido para MEI;
  - com CPF/CNPJ, nome obrigatório; sem ele, todos os dados do tomador em branco;
  - tomador com CNPJ ou ISSQN retido pelo tomador exige endereço completo, com o código IBGE
- **Avisos** (não impedem): endereço incompleto de tomador com CPF; ME/EPP sem alíquota; valor da nota diferente do valor
  atual do pagamento; e nota do registro manual do mesmo paciente, no mês do pagamento ou no da competência, que pode ser
  deste pagamento. As notas antigas não são ligadas automaticamente
- Não é conferido o que depende de tabela oficial, como o CEP pertencer ao município ou o código do serviço existir
- Rascunhos não aparecem em `GET /api/nfse-emitidas/paciente/{id}` nem contam em `notaAnteriorEmitida`; as emitidas, sim
- CPF, endereço e link do arquivo não vão para o log

### Configuração fiscal

- Registro único com os dados que se repetem em todas as notas (#302): prestador, regime tributário, códigos do serviço,
  tributação e modelo da descrição. São a **sugestão inicial** de cada nota: mudar a configuração não altera notas já salvas
- O `ADMIN` altera; o `FINANCEIRO` só consulta. A tabela nasce vazia, e os valores entram só pela aplicação: o repositório
  é público, então eles não vão para código, migration, seed nem documentação
- São validados o formato e o domínio de cada campo pelo leiaute 1.02 da DPS. As regras que cruzam campos (por exemplo, o
  regime de apuração só valer para ME/EPP) são conferidas em [cada nota](#nota-de-cada-pagamento); a existência do código
  nas tabelas oficiais não é conferida
- Com `informarIbsCbs` `true`, o CST e a classificação tributária do IBS/CBS são obrigatórios. Com `false`, códigos
  informados ficam guardados
- A versão é obrigatória quando já há configuração: quem abriu a tela ainda vazia não sobrescreve o cadastro feito por
  outra pessoa. Dois primeiros cadastros simultâneos também terminam em um `200` e um `409`

## Geração de Aulas

- Aulas geradas nos dias da semana do plano, a partir de `periodoInicio`, até completar o pacote **da cobrança**
  (#243, #262) — a última data é o `periodoFim`. As datas do período de ausência nascem reservadas
  ([reserva de horário](#reserva-de-horário), #263), e cada aula gerada recebe o seu `valor_base`
- Sem duplicatas: ignora datas onde o paciente já tem aula registrada, mas a data **conta para o pacote** (a aula já
  existente ocupa a vaga)
- Cada aula gerada nasce com o **fisioterapeuta padrão** do paciente (#245), desde que ele esteja ativo, o horário
  caiba na disponibilidade dele (sem disponibilidade cadastrada, não há restrição) e ele tenha vaga pela capacidade por
  horário. Senão a aula nasce sem profissional, e o pagamento informa quantas ficaram assim em
  `aulasSemProfissional`. A checagem trava o profissional (`SELECT ... FOR UPDATE`), como a atribuição manual. Aula sem
  horário ou de feriado recebe o padrão sem checagem: não disputa agenda
- Cada aula gerada recebe o `horario` do plano — um único horário para todos os `diasSemana` (#106). Plano sem horário gera aulas sem horário, que continuam válidas e consultáveis; o horário entra depois, aula a aula, por `PATCH /aulas/{id}/remarcar`. Planos não têm edição, então mudar o horário de um aluno exige novo plano, e as aulas já geradas mantêm o horário antigo
- O paciente continua com no máximo **uma aula por dia**: a constraint `(paciente_id, data)` foi mantida com a chegada do horário, e com ela a regra de colisão da remarcação (#170)
- Acontece na criação da cobrança, sem esperar o pagamento (#284), e requer paciente ativo. Uma cobrança em aberto
  ocupa as datas: outra do mesmo paciente no mesmo período sai sem aulas nelas (risco aceito pela clínica)
- Consultas por ID, paciente, pagamento, período e relatório filtram `paciente.ativo = true`
- Ao marcar uma aula como realizada, `profissionalId` pode ser informado para alimentar o relatório de pagamento do profissional
- `AulaResponseDTO` expõe `profissionalId` e `profissionalNome`, `null` enquanto a aula não tem profissional vinculado
- `PATCH /aulas/{id}/profissional` atribui o profissional **antes** da realização, viabilizando a agenda futura: aulas geradas pelo pagamento nascem sem profissional e, sem essa rota, o vínculo só existiria retroativamente. Profissional inexistente retorna `404`, inativo retorna `422` — mesmas regras de `realizar`
- `profissionalId` é obrigatório mas anulável nesse corpo: `null` explícito desvincula, e **omitir o campo retorna `400`**. A distinção existe porque `{}` e `{"profissionalId": null}` chegam iguais ao Java — sem exigir o campo, um corpo montado sem ele apagaria o vínculo em silêncio. Quem desvincula precisa dizer isso explicitamente
- Aula já realizada retorna `409` nessa rota: depois de realizada, o vínculo alimenta o repasse e só muda por `PATCH /aulas/{id}/realizar`
- Precedência entre as duas rotas: `realizar` **sem** `profissionalId` preserva o profissional previamente atribuído; **com** `profissionalId` sobrescreve o vínculo
- Atribuir profissional não altera o relatório de pagamento: ele continua contando só aulas `realizada = true`. Aula apenas atribuída é projeção de agenda, não valor a pagar
- `PATCH /aulas/{id}/remarcar` troca a data de uma aula **não realizada**, mantendo paciente e `pagamento_id`. Sem essa rota, falta ou pedido de troca de dia só tinha duas saídas ruins: perder a aula ou marcá-la como realizada em data errada, corrompendo o relatório de pagamento do profissional
- A nova data **não** precisa ficar dentro de `periodoInicio`/`periodoFim` do pagamento de origem, e pode estar no passado. A decisão de negócio (#170) foi priorizar a operação da recepção: restringir ao período impediria remarcar a falta da última semana do mês, e proibir data passada impediria registrar reposição já ocorrida. A contrapartida aceita é que o repasse do profissional pode contar a aula num mês diferente do que a pagou — o relatório agrupa por `a.data`, não pelo período do pagamento
- Aula já realizada retorna `409` ao ser remarcada: a partir daí ela alimenta o repasse e mudar a data reescreveria histórico financeiro
- Colisão com a constraint `(paciente_id, data)` retorna `409` com a data na mensagem. A checagem prévia por `existsByPacienteAndData` não fecha a janela até o `INSERT`, então a violação de constraint também é capturada no `saveAndFlush` e convertida — nunca escapa como erro de banco
- Remarcar para a data que a aula já tem é no-op: retorna `200` sem consultar colisão nem gravar, porque a própria aula ocuparia a data na checagem
- `horario` é opcional na remarcação: ausente, a aula mantém o horário atual. Remarcar só o horário no mesmo dia não consulta a colisão `(paciente_id, data)` — só a troca de dia pode colidir. Mesma data e mesmo horário é no-op
- **Capacidade por horário**: cada profissional atende até `app.agenda.capacidade-por-horario` aulas (padrão `3`) cujos inícios distem menos que `app.agenda.duracao-aula-minutos` (padrão `60`) do início da aula conferida. A regra roda ao atribuir profissional e ao remarcar aula que já tem profissional, e excedê-la retorna `409`. A decisão de negócio (#106) foi limitar por profissional, não exigir exclusividade: no pilates um profissional atende vários alunos na mesma turma
- A contagem é conservadora: duas aulas às 08:00 e 08:50 sobrepõem uma nova às 08:30 e contam ambas, mesmo sem sobrepor uma à outra. Só pesa em grades com horários quebrados; com turmas alinhadas à duração (08:00, 09:00…), a conta é exata
- Ficam fora da capacidade: aula sem horário ou sem profissional (não ocupa a agenda de ninguém), aula de paciente inativo (não vai acontecer) e `realizar` com `profissionalId` — a rota registra um fato, e recusá-lo obrigaria a lançar o profissional errado, corrompendo o repasse
- Atribuir o profissional que a aula **já tem** é no-op e não confere capacidade: não ocupa vaga nova. Sem isso, um horário que passou do limite por um `realizar` recusaria com `409` uma operação que não muda nada
- Nenhuma constraint do banco garante a capacidade, então a checagem trava o profissional (`SELECT ... FOR UPDATE`) antes de contar: duas atribuições simultâneas ao mesmo horário são serializadas em vez de passarem juntas do limite (`AulaCapacidadeConcurrencyIntegrationTest`)
- `Aula` tem locking otimista (`@Version`, coluna `version` da `V34`). As três rotas de escrita — `realizar`, `profissional` e `remarcar` — gravam campos diferentes da mesma linha, e sem versão duas recepcionistas simultâneas se sobrescrevem em silêncio. O caso caro é realizar e remarcar ao mesmo tempo: a aula fica realizada numa data em que não foi ministrada e o erro segue direto para o repasse, que agrupa por `data`. Quem perde a corrida recebe `409` e refaz sobre o estado novo
- `GET /aulas?inicio=&fim=` é a agenda do estúdio: período fechado e obrigatório (`400` se ausente, invertido, acima de 92 dias ou com mais de 5000 registros no resultado), sem paginação, ordenado por `data`, `horario` e `id` — aulas sem `horario` no fim do dia; filtros opcionais `profissionalId`, `pacienteId` e `realizada` são combináveis. A consulta projeta direto no DTO para não arrastar a cadeia EAGER `pagamento → plano → diasSemana`
- A geração não deixa de criar aula por causa de bloqueio: manutenção e evento são avisos. A única consulta é ao `FERIADO` de dia inteiro, que faz a aula nascer marcada como feriado (ver *Bloqueios de Agenda*)

## Bloqueios de Agenda

- Registram períodos em que o estúdio não funciona: feriados, manutenção de equipamentos, eventos, férias coletivas
- **Bloqueio da agenda do profissional** (#274): com `profissionalId`, o bloqueio vale só para a agenda desse
  profissional — atendimento em outro local, família, treino, compromisso pessoal. O **motivo é opcional** (o fisio não
  precisa dizer por que não atende); no bloqueio do estúdio, sem `profissionalId`, continua obrigatório
- **Avulso ou toda semana** (#274): sem `diasSemana`, o bloqueio vale para cada dia de `dataInicio` a `dataFim`. Com
  `diasSemana` (ex.: `["TUESDAY"]`), vale só nesses dias da semana dentro da vigência, e `dataFim` pode faltar —
  recorrente sem fim, até ser encerrado. **Encerrar** é preencher `dataFim` pelo `PUT`: as semanas anteriores continuam
  registradas. Exceção pontual dentro da recorrência ("só nesta terça não") não existe: encerre e crie outra
- `FERIADO` é sempre do estúdio e avulso: com `profissionalId` ou `diasSemana`, retorna `400`. Só ele marca aulas
- **Tipo** (#244): `FERIADO` ou `OUTRO` (ausente no corpo = `OUTRO`; os bloqueios anteriores à V48 viraram `OUTRO`)
- **Feriado de dia inteiro marca as aulas.** A aula que cai num bloqueio `FERIADO` sem faixa de horário fica
  `realizada = true` e `feriado = true`: o aluno pagou por ela, então **gera repasse** pelo profissional da aula,
  **consome o pacote** do pagamento e **não é falta** na frequência. Fica fora do relatório de aulas sem evolução,
  porque não houve atendimento. Feriado parcial (com horário) e bloqueio `OUTRO` não marcam nada
  - Ao criar o bloqueio, as aulas ainda não realizadas do período são marcadas, exceto as de paciente inativo:
    marcadas, elas contariam como realizadas nas séries sem filtro de ativo e voltariam realizadas numa reativação.
    Ao **reativar** o paciente (`PATCH /pacientes/{id}/ativar`), as aulas pendentes dele que caem num feriado são
    marcadas nesse momento. Aulas geradas depois para essas datas
    já nascem marcadas, e uma aula **remarcada** para uma data de feriado também é marcada na hora. Assim, toda aula
    pendente num feriado é de feriado, e o resultado não depende de o bloqueio ser editado depois. A turma que treina
    no feriado é registrada com o bloqueio como `OUTRO`
  - A aula marcada sem profissional recebe o fisioterapeuta padrão ativo do paciente, porque o repasse precisa de dono
  - A aula guarda o bloqueio que a marcou (`bloqueio_feriado_id`). Ao excluir o bloqueio, ou editá-lo mudando
    período ou tipo, só as aulas que **ele** marcou voltam a não realizadas — uma aula realizada de verdade nunca é
    tocada. Se outro feriado ainda cobre a data, a aula continua marcada, agora por ele. Senão, a aula volta a
    disputar o horário: se o profissional dela não tem mais vaga ou disponibilidade (ele pode ter sido atribuído no
    feriado, sem checagem), a aula fica sem profissional e entra em `aulasSemProfissional`
  - Como toda aula realizada, a de feriado não pode ser remarcada; para isso, desfaça o feriado. O profissional, ao
    contrário, **pode** ser atribuído ou trocado: ele só define quem recebe o repasse, então a troca não confere vaga
    no horário. A aula de feriado sem profissional entra em `aulasSemProfissional` do pagamento
- **Fora o feriado, o bloqueio é informativo, nunca bloqueante.** Não impede a geração automática de aulas, o agendamento de sessões nem a remarcação para uma data bloqueada (a remarcação para um feriado marca a aula, como descrito acima). A decisão de negócio (#171) foi que existem exceções legítimas — a turma que treina no feriado — e uma recusa automática obrigaria a recepção a apagar o bloqueio para registrar a exceção. O contrato é avisar, via `GET /bloqueios`, e deixar a decisão humana
- Consequência assumida: um feriado no meio do mês continua gerando aula, e cabe à recepção decidir entre manter e remarcar (`PATCH /aulas/{id}/remarcar`). O ganho da funcionalidade é enxergar o conflito na agenda em vez de descobri-lo no dia
- `dataInicio` é obrigatória; `dataFim` também, exceto no bloqueio recorrente (#274). As duas pontas são inclusivas; um feriado de um dia só repete a mesma data nas duas pontas. `dataFim` anterior a `dataInicio` retorna `400`
- `horaInicio`/`horaFim` são opcionais e **só valem juntas**: as duas ausentes bloqueiam o dia inteiro (`diaInteiro = true` na resposta), as duas presentes bloqueiam a faixa em cada dia do período. Informar apenas uma retorna `400`, assim como `horaFim` não posterior a `horaInicio`
- Com o horário da aula (#106), a faixa do bloqueio passa a poder ser cruzada com a agenda: o calendário compara `horaInicio`/`horaFim` com o `horario` das aulas do dia. O cruzamento continua sendo do cliente — o backend não recusa nem marca a aula, coerente com o bloqueio ser informativo
- `motivo` é obrigatório no bloqueio do estúdio (não pode ser vazio ou só espaços) e opcional no de profissional (em branco vira nulo); no máximo 200 caracteres, com espaços nas pontas aparados antes de persistir
- Sobreposição é permitida: "feriado" e "manutenção" no mesmo dia são dois registros legítimos, não um erro
- `GET /bloqueios?inicio=&fim=` retorna os bloqueios que **intersectam** o período (`dataInicio <= fim AND (dataFim IS NULL OR dataFim >= inicio)`), inclusive os que começam antes ou terminam depois dele — férias de 20/12 a 05/01 precisam aparecer na consulta de janeiro. Ordenado por `dataInicio` e `id`, reusando o `PeriodoGuard` de aulas e sessões (período obrigatório e fechado), porém com teto de **366 dias** em vez dos 92 da agenda: o cadastro de feriados é conferido para o ano inteiro de uma vez e rende poucos registros por ano, não milhares por trimestre
- `PUT /bloqueios/{id}` é substituição completa: omitir `horaInicio`/`horaFim` remove a faixa e devolve o bloqueio para dia inteiro
- `DELETE /bloqueios/{id}` é exclusão física. Antes de apagar, desfaz a marcação das aulas de feriado que o bloqueio marcou (#244)
- `GET /bloqueios/ocorrencias?inicio=&fim=[&profissionalId=]` (#274) devolve **um item por dia efetivamente bloqueado**: o avulso de vários dias vira um item por dia e o recorrente, um item por dia da semana listado dentro da vigência, ordenados por data e hora. Com `profissionalId`, vêm os bloqueios do estúdio e os desse profissional — tudo o que tira um horário da agenda dele. É a consulta da agenda, para que o frontend não reimplemente a recorrência; o `GET /bloqueios` continua devolvendo o cadastro (o recorrente uma vez só)
- O bloqueio de profissional também é **informativo**: não recusa gerar, atribuir nem remarcar aula no horário. Quem avisa é a agenda, e a decisão continua humana, pelo mesmo motivo do bloqueio do estúdio. Na grade de ocupação, porém, o horário bloqueado do profissional **não oferece vaga** (ver *Ocupação da grade*)
- Autorização: a leitura é liberada a toda a equipe (`PROFISSIONAL`, `RECEPCAO`, `FINANCEIRO`) porque é ela que alimenta o aviso nas telas de agenda e sessão. A escrita (`POST`, `PUT`, `DELETE`) é dos papéis da agenda (#274): o `ADMIN` altera qualquer bloqueio; a `RECEPCAO`, os de qualquer profissional, nunca o do estúdio; o `PROFISSIONAL`, só os da própria agenda (o profissional vinculado ao usuário, #255). No `PUT` a regra vale para o bloqueio antes e depois da edição — mover um bloqueio do estúdio ou de outro fisio também é alterá-lo. Violação retorna `403`

## Lista de Espera

- Registra quem quer entrar num dia da semana e faixa de horário já lotados, para que a recepção tenha a quem chamar quando um cancelamento (`PATCH /sessoes/{id}/cancelar`) abrir vaga. Antes disso o interesse ficava na memória de quem atendeu (#172)
- **A fila é só cronológica.** `dataEntrada` é gravada pelo servidor na criação e nunca aceita do corpo — é ela que define a posição, e um cliente capaz de escolhê-la conseguiria furar a fila. Não existe prioridade manual
- A lista é **consultiva, nunca bloqueante**, pelo mesmo critério dos bloqueios de agenda: não impede o cancelamento de uma sessão com interessados e não vira sessão sozinha. O frontend exibe o aviso e chama o `POST /sessoes` existente
- Inscrição para paciente inexistente retorna `404`; para paciente inativo retorna `422`, como as demais criações de registro
- Duplicidade é o mesmo paciente, no mesmo dia da semana e na **mesma faixa exata**, ainda ativa: retorna `409`. Faixas apenas sobrepostas (08:00–09:00 e 08:30–09:30) descrevem interesses diferentes e coexistem
- A garantia da unicidade é o índice parcial `lista_espera_ativa_uidx` (`V37`), não a checagem do service: entre o `SELECT` e o `INSERT` há uma janela que requisições simultâneas atravessam juntas — oito `POST` concorrentes criaram três entradas idênticas antes do índice existir. O service mantém a checagem prévia (mensagem melhor no caso comum) e converte a violação de constraint no mesmo `409`, como `AulaService.remarcar` faz com `(paciente_id, data)`. O índice é **parcial** (`WHERE ativo`) porque a saída da fila é lógica: sem o predicado, quem saísse não conseguiria reentrar na mesma faixa
- `GET /lista-espera` recusa com `400` acima de **5000 registros**, mesmo teto das agendas de aulas e sessões e pela mesma razão: resposta única, sem paginação. A fila ativa é pequena por natureza, então o limite é rede de segurança, não recorte esperado
- `GET /lista-espera/{id}` existe para que o `Location` do `201` aponte para algo recuperável; entrada já removida responde `404`, como na listagem
- `horaFim` precisa ser posterior a `horaInicio` — faixa invertida ou de duração zero retorna `400`
- A consulta por faixa casa por **interseção**, não por igualdade: quem se inscreveu para 07:30–09:30 aparece na busca por 08:00–09:00, senão a recepção só encontraria quem digitou exatamente a mesma faixa. As pontas são abertas (`horaFim > :horaInicio AND horaInicio < :horaFim`) porque uma inscrição que termina 08:00 não disputa a vaga que começa 08:00
- Os filtros do `GET` são todos opcionais, mas `horaInicio` e `horaFim` só valem juntas (`400` caso contrário): meia faixa não descreve um interesse consultável
- A listagem ignora entradas de **paciente inativo**, mesmo recorte das consultas de aula — ex-aluno não deve ser chamado para uma vaga. A busca por id do `DELETE` não aplica esse filtro, senão inativar o paciente deixaria a linha viva sem nenhuma rota capaz de encerrá-la
- `DELETE /lista-espera/{id}` é remoção **lógica** (`ativo = false`): o contrato HTTP é o que o frontend pediu, mas apagar a linha perderia o registro de quem foi chamado a partir da fila — a única memória de que a espera funcionou. Repetir o `DELETE` retorna `404`
- Notificar o paciente automaticamente quando abre vaga é fase 2 e depende dos lembretes da [#107](https://github.com/FabioCarlesso/carlessopilatesapi/issues/107); quando existirem, esta entidade é a fonte da notificação

## Anamnese

- Cada paciente possui no máximo uma anamnese principal (regra de unicidade por `paciente_id`)
- Criar anamnese para paciente inexistente retorna `404`; para paciente inativo retorna `422`
- Tentar criar segunda anamnese para o mesmo paciente retorna `409`
- Campos obrigatórios: `queixaPrincipal` e `objetivos`
- Consultas e atualizações de anamnese não filtram por `paciente.ativo`: o histórico de paciente inativo continua legível e editável (ver *Histórico clínico de paciente inativo*)
- Atualização parcial: apenas campos não-nulos do DTO de update são aplicados; `queixaPrincipal` e `objetivos` não aceitam strings em branco quando enviados
- `dataAtualizacao` é registrada automaticamente em cada atualização
- Campos estruturados (#248): `regioesDor`, `condicoesSaude`, `nivelAtividadeFisicaOpcao` e `objetivosOpcoes`, cada um com o seu complemento livre — ver [Opções pré-definidas](#opções-pré-definidas-anamnese-avaliação-e-reavaliação). Os textos `nivelAtividadeFisica` e `objetivos` continuam como antes (e `objetivos` segue obrigatório)

## Avaliações Fisioterapêuticas

- Um paciente pode possuir múltiplas avaliações fisioterapêuticas para manter histórico clínico
- Criar avaliação para paciente inexistente retorna `404`; para paciente inativo retorna `422`
- Campos obrigatórios: `dataAvaliacao`, `queixaFuncional`, `escalaDor` e `diagnosticoFisioterapeutico`
- `escalaDor` aceita apenas valores inteiros de 0 a 10
- Consultas e atualizações não filtram por `paciente.ativo`: o histórico de ex-aluno continua acessível
- Atualização parcial: apenas campos não-nulos do DTO de update são aplicados; campos textuais obrigatórios não aceitam strings em branco quando enviados
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))
- Campos estruturados do exame físico (#248): `achadosPosturais`, `padraoRespiratorioOpcao`, `equilibrioOpcao`, `coordenacaoMotoraOpcao` e `testesFuncionais`, cada um com o seu complemento livre — ver [Opções pré-definidas](#opções-pré-definidas-anamnese-avaliação-e-reavaliação). Os textos `equilibrio`, `coordenacaoMotora`, `padraoRespiratorio` e `testesFuncionaisRealizados` continuam como antes

## Planos de Tratamento

- Um paciente pode possuir múltiplos planos de tratamento para manter histórico clínico
- Criar plano de tratamento para paciente inexistente retorna `404`; para paciente inativo retorna `422`
- Campos obrigatórios: `pacienteId`, `dataInicio` e `objetivosTratamento`
- `dataFimPrevista`, quando informada, não pode ser anterior a `dataInicio`
- `numeroSessoesPrevistas` aceita apenas valores positivos quando informado
- Consultas por ID e por paciente filtram `plano.ativo = true` (soft delete do próprio plano), mas não por `paciente.ativo`
- Atualização parcial: apenas campos não-nulos do DTO de update são aplicados; `objetivosTratamento` não aceita strings em branco quando enviado
- Exclusão é lógica: `DELETE /planos-tratamento/{id}` marca `ativo = false` e preserva o histórico clínico
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))

## Confirmação e ausência da aula

A recepção confirma as aulas do dia e do próximo dia útil por WhatsApp (#275, épico FE #328). A aula guarda o
`statusConfirmacao`: `PENDENTE` (toda aula nova, e todas as anteriores à V60), `CONFIRMADA` ou `NAO_VEM`, com quem
marcou e quando. Quem avisou que não vem tem um **desfecho**:

| Desfecho | Quando | Efeito |
|---|---|---|
| `REALIZADA` | Ausência sem justificativa (viagem, outro assunto) | A aula é realizada pela regra do `PATCH /realizar`: entra no repasse do profissional sobre o valor base e consome o pacote |
| `REPOSICAO` | Ausência justificada (saúde, filho, emergência), sem antecedência mínima | A aula segue não realizada, fora do repasse, e entra em `GET /aulas/reposicoes-pendentes` até ser remarcada, sem prazo |

- Nos dois casos **a vaga do horário fica livre**: a aula `NAO_VEM` não conta na capacidade do profissional nem no
  relatório de ocupação, e fica fora das *aulas sem evolução*.
- Desfazer (voltar a `PENDENTE` ou `CONFIRMADA`) um `NAO_VEM` + `REALIZADA` volta a aula a não realizada, e ela sai do
  repasse. Desfazer não confere a vaga, como o `realizar`: alguém pode ter sido encaixado no lugar.
- A aula `NAO_VEM` não aceita `PATCH /realizar` nem atendimento (`409`). A `NAO_VEM` + `REALIZADA` aceita a troca de
  profissional, sem conferir vaga, como a de feriado: o profissional define quem recebe o repasse.
- Aula de feriado ou reservada não tem confirmação (`409`). Aula com atendimento vinculado, ou já realizada por outro
  motivo, não pode virar `NAO_VEM` (`409`). As aulas com sessão vinculada ainda agendada (V50) podem ser confirmadas.
- Um feriado cadastrado depois sobre uma aula pendente de reposição a marca como feriado, e a confirmação volta a
  `PENDENTE`: com o estúdio fechado, a reposição deixa de ser devida.
- **Remarcar** volta a confirmação a `PENDENTE`: ela era do dia e do horário antigos. A aula pendente de reposição
  remarcada passa a ser a **reposição** (`reposicao = true`) e sai das pendentes. Ela continua no pagamento de origem,
  como toda remarcação (#170), então pode cair depois do fim do pacote — mas não num dia de aula do plano depois do
  `periodoFim`: esse dia é do pacote seguinte, e a geração dele contaria a data como já usada, tirando uma aula do
  paciente. A renovação e a cobrança proporcional (#262) contam datas do plano, não aulas, e não são afetadas.
- `ADMIN` e `RECEPCAO` marcam; o `PROFISSIONAL` só vê (decisão do roteiro #279).
- O relatório de frequência (#233) não mudou: a `NAO_VEM` + `REALIZADA` conta como presença, e a pendente de
  reposição, como falta enquanto não for remarcada.

## Modalidade e observação da aula

Cada aula guarda a **modalidade** (`PRESENCIAL`, `ONLINE` ou `DOMICILIAR`) e uma **observação curta** (#276), as
anotações que a recepção fazia na planilha ("ONLINE", "09/12 apenas"). Toda aula nasce presencial e sem observação,
inclusive as geradas na renovação do pacote: a modalidade não passa de um pacote para o outro.

- São anotações da agenda: não mudam preço, repasse, capacidade do horário nem confirmação, e valem em qualquer estado
  da aula.
- Remarcar, trocar o profissional e converter a reserva preservam os dois campos.
- Os papéis da agenda (`ADMIN`, `RECEPCAO` e `PROFISSIONAL`) editam.

## Recados da equipe

Os recados (#277) substituem o bloco de recados da planilha da recepção ("GABI RETORNA 09/12"). Cada recado tem um
texto e, opcionalmente, um **destinatário** (o profissional; sem ele, o recado é geral), um paciente e uma **data de
lembrete**.

- Toda a equipe (`ADMIN`, `RECEPCAO`, `PROFISSIONAL` e `FINANCEIRO`) lê, cria, edita, resolve e reabre, como a
  clínica pediu. Só o autor (`criadoPor`) ou o `ADMIN` exclui.
- O lembrete adia o recado: no filtro por dia (`data`), ele só aparece a partir da data do lembrete. O recado sem
  lembrete aparece em qualquer dia enquanto estiver aberto.
- Resolver grava quem resolveu e quando, no fuso do estúdio. Reabrir apaga os dois. Resolver um recado já resolvido é
  `409`, para não sobrescrever quem resolveu primeiro.
- Não há notificação: o recado aparece no quadro da agenda.

## Aula × Sessão × Atendimento

A **aula** (`Aula`) é o compromisso da agenda e a base do financeiro: nasce do pagamento e alimenta o repasse, a
frequência e a ocupação. A **sessão** (`SessaoPilates`), com a sua **evolução** (`EvolucaoSessao`), é o registro
clínico do prontuário. Os dois cadastros continuam separados (#246) e se unem no **atendimento**: a sessão aponta para
a aula que ela registra (`sessoes_pilates.aula_id`).

- Uma aula tem no máximo uma sessão (`UNIQUE`). A sessão sem aula — avaliação, reposição fora da agenda — continua
  permitida e é criada por `POST /sessoes`, como antes; ela não ganha vínculo por essa rota.
- `POST /aulas/{id}/atendimento` registra o atendimento numa transação só:
  - aula inexistente ou de paciente inativo → `404`, como nas demais rotas de aula;
  - aula de feriado (#244) → `422` "Aula de feriado não aceita atendimento": ela conta como realizada, mas ninguém
    compareceu;
  - sem sessão vinculada, cria a sessão com o paciente, a data e o horário da aula, o profissional informado (ou, sem
    ele, o da aula), o tipo informado (padrão `PILATES`) e status `REALIZADA`. Com sessão vinculada, reaproveita a
    existente — chamar de novo nunca cria a segunda — e, se ela estava `AGENDADA` (vínculo da V50), passa a
    `REALIZADA`. Sessão vinculada `CANCELADA` → `409`;
  - a aula ainda não realizada é marcada com a regra de `PATCH /aulas/{id}/realizar`: o profissional informado
    sobrescreve o da aula sem conferir a capacidade do horário; sem ele, o da aula é preservado. A aula **já
    realizada não muda de profissional** — é ele quem recebe o repasse, e só o `realizar` mexe nisso —, então o
    `profissionalId` vale só para a sessão nova;
  - com `evolucao`, registra a evolução da sessão com as validações de `POST /evolucoes-sessao` (`dorAntes` e
    `dorDepois` de 0 a 10; snapshot do profissional da sessão). `dataHoraRegistro` ausente vale o horário atual do
    estúdio (`app.fuso-horario`). Se a sessão já tem evolução → `409`: a edição é pelo `PUT /evolucoes-sessao/{id}`,
    que confere a versão. Sem `evolucao`, ela pode ser registrada depois, pela mesma rota ou por
    `POST /evolucoes-sessao` com o `sessaoId` do atendimento.
- Dois atendimentos simultâneos da mesma aula: o segundo recebe `409` (a `UNIQUE` de `aula_id` ou o locking otimista
  da aula recusam).
- Toda resposta de aula traz `sessaoId` (nulo sem atendimento) e `temEvolucao` (a sessão vinculada tem evolução); a
  sessão traz `aulaId` (nulo na avulsa).
- A data e o horário da sessão vinculada seguem a aula. Remarcar a aula (`PATCH /aulas/{id}/remarcar`) move a
  sessão junto, e `PUT /sessoes/{id}` recusa com `422` mudar a data ou o horário de uma sessão vinculada. Reenviar
  os mesmos valores, como o formulário faz, é aceito
- A sessão vinculada não pode ser cancelada (`PATCH /sessoes/{id}/cancelar` → `422`): cancelada, ela travaria o
  atendimento da aula, que não reaproveita sessão cancelada. A aula não tem cancelamento; o que mudou de dia se
  remarca pela aula
- Excluir a sessão vinculada (`DELETE /sessoes/{id}`) apaga a evolução e libera o vínculo; a aula **continua
  realizada**, porque a realização é fato da agenda e do repasse, não do prontuário.
- A V50 vinculou as sessões existentes só quando a correspondência era inequívoca: uma única sessão não cancelada do
  paciente na data de uma aula que não é de feriado. As demais seguem avulsas.
- Só `ADMIN` e `PROFISSIONAL` registram e consultam o atendimento: ele escreve na agenda e no prontuário, e a
  `RECEPCAO`, que realiza a aula pelo `PATCH /aulas/{id}/realizar`, não acessa evolução.

## Sessões de Pilates/Fisioterapia

- Um paciente pode possuir múltiplas sessões para manter histórico clínico
- Criar sessão para paciente inexistente retorna `404`; para paciente inativo retorna `422`
- Campos obrigatórios: `pacienteId`, `tipo` e `data`
- `tipo` aceita `PILATES` ou `FISIOTERAPIA`
- `status` padrão é `AGENDADA`; mudanças de status devem usar `PATCH /sessoes/{id}/realizar` ou `PATCH /sessoes/{id}/cancelar`
- Transições de status permitidas: apenas `AGENDADA -> REALIZADA` e `AGENDADA -> CANCELADA`; sessões `REALIZADA` ou `CANCELADA` não podem mudar de status novamente
- A sessão criada por `POST /sessoes` é avulsa (`aulaId` nulo); a sessão vinculada a uma aula nasce do atendimento da
  aula (ver [Aula × Sessão × Atendimento](#aula--sessão--atendimento))
- `profissionalId` e `planoTratamentoId` são opcionais; quando informados, o recurso deve existir e estar ativo, e o plano de tratamento deve pertencer ao mesmo `pacienteId` da sessão
- `duracaoMinutos` aceita apenas valores positivos quando informado
- Atualização parcial: `PUT /sessoes/{id}` aplica apenas campos não-nulos do DTO de update; `status` não faz parte do payload
- A evolução clínica estruturada deve ser registrada em `/evolucoes-sessao`; o campo legado `sessoes_pilates.evolucao` não faz parte do contrato REST
- Exclusão é física (DELETE permanente — sem soft delete, pois sessões canceladas por engano devem poder ser removidas) e remove a evolução vinculada quando existir
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))
- `GET /sessoes?inicio=&fim=` é a agenda do estúdio: período fechado e obrigatório (`400` se ausente, invertido, acima de 92 dias ou com mais de 5000 registros no resultado), sem paginação, ordenado por `data`, `horario` e `id` — sessões sem `horario` no fim do dia; filtros opcionais `profissionalId`, `pacienteId`, `tipo` e `status` são combináveis. Diferente das aulas, não filtra `paciente.ativo`: sessão é registro clínico e o histórico do ex-aluno continua visível

## Evoluções de Sessão

- Cada sessão possui no máximo uma evolução clínica (regra de unicidade por `sessao_id`)
- Criar evolução para sessão inexistente retorna `404`; para sessão de paciente inativo retorna `422`
- Tentar criar segunda evolução para a mesma sessão retorna `409`
- Campos obrigatórios: `sessaoId` e `dataHoraRegistro`
- `dorAntes` e `dorDepois`, quando informados, aceitam apenas valores inteiros de 0 a 10
- Consultas e atualizações de evolução não filtram por `sessao.paciente.ativo`
- `GET /evolucoes-sessao/paciente/{pacienteId}` devolve o histórico completo do paciente em uma única chamada, ordenado por `sessao.data DESC`, `sessao.horario DESC NULLS LAST`, `sessao.id DESC`. É a única listagem por paciente que ficou fora da paginação da #100 (motivo abaixo)
- Paciente existente sem nenhuma evolução recebe `200` com lista vazia; apenas paciente inexistente retorna `404`
- Atualização parcial ([#290](https://github.com/FabioCarlesso/carlessopilatesapi/issues/290)): o campo ausente do corpo mantém o valor; o campo opcional enviado como `null`, ou texto em branco, é apagado. `dataHoraRegistro` é obrigatória, e `null` a mantém
- Ao excluir uma sessão, a evolução vinculada é removida junto
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))

### Por que a listagem não é paginada (decisão da #158)

- **A listagem não é paginada**, com base na medição da base real em 2026-08-05: 90 pacientes com evolução (de 112 cadastrados), 5.697 evoluções no total; apenas 2 pacientes acima de 300 e 76 abaixo de 100 (mediana 35, média 63, máximo 384). A maior resposta é de 332 KB crus, que caem para **50 KB sob gzip** (razão de 6,5× a 8×). Paginar quebraria o contrato e arrastaria junto endpoint de série e filtros server-side, para economizar dezenas de KB
- O custo dominante da tela é DOM, não rede: renderizar 384 evoluções custa ~1 s a mais que renderizar 4 (2,2 s contra 1,2 s até o DOM estabilizar, em `ng serve`; 4.658 elementos no `<main>`). A solução é virtual scroll no frontend, que não exige mudança de contrato
- **Gatilho para revisitar a paginação** — basta um destes: (1) algum paciente ultrapassar **1.000 evoluções** (no ritmo atual de ~90 evoluções/ano dos pacientes mais assíduos, são ~7 anos); (2) a maior resposta gzipada passar de **150 KB**; (3) a aplicação passar a atender **mais de uma clínica**. Enquanto nenhum ocorrer, a listagem completa em uma chamada é a opção de menor atrito
- A decisão pressupõe a [compressão gzip](operacao.md#compressão-de-respostas-gzip) ativa — habilitada na #157 (`server.compression.*`), com 329.192 → 41.316 bytes medidos; sem ela a maior resposta volta a trafegar 321 KB crus

## Reavaliações

- Um paciente pode possuir múltiplas reavaliações periódicas para comparação com avaliações anteriores e acompanhamento da evolução clínica
- Criar reavaliação para paciente inexistente retorna `404`; para paciente inativo retorna `422`
- Campos obrigatórios: `pacienteId` e `dataReavaliacao`
- `avaliacaoFisioterapeuticaId` e `planoTratamentoId` são opcionais; quando informados, o recurso deve existir, estar ativo quando aplicável e pertencer ao mesmo `pacienteId` da reavaliação
- Consultas por ID e por paciente não filtram por `paciente.ativo`
- Listagem por paciente é paginada e, por padrão, sai por `dataReavaliacao DESC, id DESC` — ver [Listagens por paciente](api.md#listagens-por-paciente)
- Atualização parcial: apenas campos não-nulos do DTO de update são aplicados
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))
- Campos estruturados (#248): os mesmos do exame físico da avaliação, com os mesmos nomes, mais `regioesDor`, para comparar a dor com a anamnese — ver [Opções pré-definidas](#opções-pré-definidas-anamnese-avaliação-e-reavaliação)

## Opções pré-definidas (anamnese, avaliação e reavaliação)

Os campos estruturados (#248) aceitam só valores de uma lista fixa, publicada em `GET /avaliacoes/opcoes` para que o
frontend monte os seletores sem duplicar as listas. Cada campo tem um complemento de texto livre
(`<campo>Complemento`; em `nivelAtividadeFisicaOpcao`/`objetivosOpcoes`/`padraoRespiratorioOpcao`/`equilibrioOpcao`/
`coordenacaoMotoraOpcao` o complemento é `<nome sem o sufixo>Complemento`, informado em `campoComplemento` no catálogo).

- Todos são opcionais. Na resposta, as listas vêm vazias (nunca `null`) e a seleção única vem `null` quando não há
- Valor fora da lista do campo, item nulo ou valor de outro campo → `400` (`bad-request`, com o campo e o valor no `detail`). Os valores diferenciam maiúsculas
- Seleção múltipla: valores repetidos são descartados, na ordem em que chegaram
- Testes funcionais: cada item é `{teste, resultado}`, com `resultado` obrigatório (`POSITIVO`/`NEGATIVO`). O mesmo teste repetido com o mesmo resultado é deduplicado; com resultados diferentes → `400`
- PUT parcial: campo ausente mantém o valor; lista vazia limpa a lista; texto vazio (`""`) limpa a seleção única
- Os campos de texto anteriores continuam existindo e sendo aceitos, e não são migrados para as opções. Registro antigo, só com texto, abre com listas vazias e edita normalmente
- **Evolução das listas**: uma opção nunca é apagada nem renomeada, porque o valor está gravado nos registros. Para retirá-la, ela fica com `ativa: false` no catálogo — o frontend continua exibindo-a nos registros que a usam e não a oferece em seleção nova — e a API continua aceitando-a, para que a edição de um registro antigo que a reenvia não falhe. Pedidos de inclusão, alteração ou remoção entram como issue própria
- O banco não restringe os valores (sem `CHECK`): a validação é da aplicação, e um valor gravado que deixe de existir no código continua sendo lido

| Campo (DTO) | Onde | Seleção | Opções (valor — rótulo) |
|---|---|---|---|
| `regioesDor` | anamnese, reavaliação | múltipla | `CERVICAL` Cervical, `TORACICA` Torácica, `LOMBAR` Lombar, `SACROILIACA` Sacroilíaca, `OMBRO_DIREITO`/`OMBRO_ESQUERDO` Ombro direito/esquerdo, `COTOVELO_DIREITO`/`_ESQUERDO`, `PUNHO_MAO_DIREITO`/`_ESQUERDO` Punho/mão, `QUADRIL_DIREITO`/`_ESQUERDO`, `JOELHO_DIREITO`/`_ESQUERDO`, `TORNOZELO_PE_DIREITO`/`_ESQUERDO` Tornozelo/pé, `CEFALEIA` Cefaleia |
| `condicoesSaude` | anamnese | múltipla | `HERNIA_DE_DISCO` Hérnia de disco, `PROTRUSAO_DISCAL` Protrusão discal, `ESCOLIOSE` Escoliose, `ARTROSE` Artrose, `OSTEOPENIA_OSTEOPOROSE` Osteopenia/osteoporose, `FIBROMIALGIA` Fibromialgia, `TENDINOPATIA` Tendinopatia, `BURSITE` Bursite, `FRATURA_PREVIA` Fratura prévia, `CIRURGIA_ORTOPEDICA` Cirurgia ortopédica, `HIPERTENSAO` Hipertensão, `DIABETES` Diabetes, `CARDIOPATIA` Cardiopatia, `LABIRINTITE_VERTIGEM` Labirintite/vertigem, `GESTACAO` Gestação, `POS_PARTO` Pós-parto |
| `nivelAtividadeFisicaOpcao` | anamnese | única | `SEDENTARIO` Sedentário, `IRREGULARMENTE_ATIVO` Irregularmente ativo, `ATIVO` Ativo, `MUITO_ATIVO` Muito ativo |
| `objetivosOpcoes` | anamnese | múltipla | `ALIVIO_DE_DOR` Alívio de dor, `REABILITACAO` Reabilitação, `FORTALECIMENTO` Fortalecimento, `FLEXIBILIDADE_MOBILIDADE` Flexibilidade/mobilidade, `POSTURA` Postura, `CONDICIONAMENTO` Condicionamento, `GESTACAO_POS_PARTO` Gestação/pós-parto, `PREVENCAO` Prevenção, `QUALIDADE_DE_VIDA` Qualidade de vida |
| `achadosPosturais` | avaliação, reavaliação | múltipla | `ANTERIORIZACAO_DE_CABECA`, `RETIFICACAO_CERVICAL`, `HIPERCIFOSE_TORACICA`, `HIPERLORDOSE_LOMBAR`, `RETIFICACAO_LOMBAR`, `ESCOLIOSE`, `OMBROS_PROTUSOS`, `DESNIVEL_DE_OMBROS`, `DESNIVEL_PELVICO`, `ANTEVERSAO_PELVICA`, `RETROVERSAO_PELVICA`, `JOELHO_VALGO`, `JOELHO_VARO`, `JOELHO_RECURVADO`, `PE_PLANO`, `PE_CAVO` (rótulos como na issue: Anteriorização de cabeça… Pé cavo) |
| `padraoRespiratorioOpcao` | avaliação, reavaliação | única | `DIAFRAGMATICO` Diafragmático, `TORACICO_APICAL` Torácico/apical, `MISTO` Misto, `PARADOXAL` Paradoxal |
| `equilibrioOpcao`, `coordenacaoMotoraOpcao` | avaliação, reavaliação | única (cada) | `PRESERVADO` Preservado, `ALTERACAO_LEVE` Alteração leve, `ALTERACAO_MODERADA` Alteração moderada, `ALTERACAO_GRAVE` Alteração grave |
| `testesFuncionais` | avaliação, reavaliação | múltipla, com resultado | `SCHOBER` Schober, `ADAMS` Adams, `THOMAS` Thomas, `LASEGUE` Lasègue, `SENTAR_E_ALCANCAR` Sentar e alcançar, `TRENDELENBURG` Trendelenburg, `APOIO_UNIPODAL` Apoio unipodal — resultado `POSITIVO`/`NEGATIVO` |

## Análise postural (simetrógrafo virtual)

- A análise pertence sempre a um paciente e pode estar **solta** (checagem rápida da postura, sem abrir uma avaliação completa) ou vinculada a **uma** avaliação fisioterapêutica **ou** a **uma** reavaliação do mesmo paciente — nunca às duas (#247)
- Criar exige `pacienteId`: paciente inexistente retorna `404`, inativo `422`. Avaliação e reavaliação juntas retornam `400`; avaliação ou reavaliação de outro paciente, `422`
- Compatibilidade: sem `pacienteId`, mas com avaliação ou reavaliação, a análise fica com o paciente dela. É o
  pedido do FE anterior à #247, que continua no ar entre o deploy da API e o do FE. A análise solta exige o campo (`400`)
- Cada avaliação e cada reavaliação admite no máximo uma análise ativa por vista (`409`); a análise solta não tem esse limite, e o paciente pode ter várias da mesma vista ao longo do tempo
- O vínculo pode ser definido, trocado ou removido depois (`PATCH /avaliacoes-posturais/{id}/vinculo`), com as mesmas validações. Vale também para a análise concluída e para paciente inativo: a foto, os pontos e as métricas não mudam, só o registro a que a análise pertence
- A listagem do paciente traz todas as análises ativas — soltas, de avaliações e de reavaliações —, da mais recente à mais antiga pela data de criação; canceladas ficam de fora
- As análises anteriores à #247 foram atribuídas ao paciente da avaliação em que nasceram (migration `V51`)
- **Achados por vista (#256)**: a análise guarda os achados posturais observados na vista dela, de uma lista própria (`AchadoPosturalVista`), separada dos achados da avaliação fisioterapêutica e da reavaliação (`achadosPosturais`, que não mudam). Um achado comum a mais de uma vista (ex.: rotação cervical, na frente e nas costas) é um valor só. Achado de outra vista ou fora da lista → `400`; repetidos são descartados; no `PUT`, a lista ausente mantém a atual e a vazia limpa. Só a análise em `RASCUNHO` muda os achados. A lista segue a regra de evolução das [opções pré-definidas](#opções-pré-definidas-anamnese-avaliação-e-reavaliação) (nunca apagar; aposentar com `ativa: false`). Lista da 1ª versão, a validar com a clínica:

| Vista | Achados (valor — rótulo) |
|---|---|
| `FRENTE` | `ROTACAO_CERVICAL` Rotação cervical, `INCLINACAO_CERVICAL` Inclinação cervical, `ROTACAO_DE_PUNHO` Rotação de punho, `DESALINHAMENTO_DE_QUADRIL` Desalinhamento de quadril, `DESALINHAMENTO_DOS_OMBROS` Desalinhamento dos ombros, `TRIANGULO_DE_TALES_ASSIMETRICO` Triângulo de Tales assimétrico, `PE_ABDUTO` Pé abduto, `PE_ADUTO` Pé aduto, `GENO_VALGO` Geno valgo, `GENO_VARO` Geno varo |
| `COSTAS` | `ROTACAO_CERVICAL`, `INCLINACAO_CERVICAL`, `ESCOLIOSE_CERVICAL` Escoliose cervical, `ESCOLIOSE_TORACICA` Escoliose torácica, `ESCOLIOSE_LOMBAR` Escoliose lombar, `PE_VALGO` Pé valgo, `PE_VARO` Pé varo, `ENCURTAMENTO_DE_TRAPEZIO` Encurtamento de trapézio, `PROTRACAO_ESCAPULAR` Protração escapular, `RETRACAO_ESCAPULAR` Retração escapular, `DEPRESSAO_ESCAPULAR` Depressão escapular |
| `LADO_DIREITO`, `LADO_ESQUERDO` | `RETIFICACAO_CERVICAL` Retificação cervical, `HIPERLORDOSE_CERVICAL` Hiperlordose cervical, `HIPERCIFOSE_TORACICA` Hipercifose torácica, `HIPERLORDOSE_LOMBAR` Hiperlordose lombar, `GENO_FLEXO` Geno flexo, `GENO_RECURVADO` Geno recurvado, `ANTEVERSAO_DE_QUADRIL` Anteversão de quadril, `RETROVERSAO_DE_QUADRIL` Retroversão de quadril, `PE_PLANO` Pé plano, `PE_CAVO` Pé cavo, `PE_CALCANEO` Pé calcâneo, `PE_EQUINO` Pé equino, `PROTRUSAO_ABDOMINAL` Protrusão abdominal, `ROTACAO_INTERNA_DE_OMBROS` Rotação interna de ombros (RIO) |

- Ciclo de vida, landmarks, foto e métricas: ver [`api.md`](api.md#análises-posturais-simetrógrafo-virtual) e [`simetrografo-virtual.md`](simetrografo-virtual.md)

## Pontos de dor (mapa corporal)

- O ponto de dor pertence a **exatamente um** registro: a avaliação fisioterapêutica ou a reavaliação em que foi marcado (`CHECK` no banco); o paciente vem do registro
- `x` e `y` são normalizados de 0 a 1 em relação ao `viewBox` do desenho (240 × 520), o que deixa o ponto independente do tamanho em que o FE o exibe; a API grava com 6 casas decimais
- `desenhoVersao` guarda a versão do desenho em que o ponto foi marcado: quando o desenho for trocado, os registros antigos continuam abrindo sobre o desenho original
- O conjunto do registro é sempre **substituído por inteiro** numa transação: os pontos antigos são apagados e os enviados gravados; lista vazia apaga todos. Dois `PUT` simultâneos no mesmo registro são serializados por trava pessimista na linha da avaliação/reavaliação, para os conjuntos não se somarem
- Máximo de **50 pontos** por registro; `observacao` em branco é gravada como nula
- Como a atualização da avaliação, substituir os pontos **não exige paciente ativo**
- O histórico do paciente agrupa os pontos por registro e ordena pela data do registro (`dataAvaliacao`/`dataReavaliacao`), do mais antigo para o mais recente; no mesmo dia a avaliação vem antes da reavaliação, e o `id` desempata. Registros sem pontos ficam de fora
- Excluir a avaliação ou a reavaliação apaga os pontos dela (`ON DELETE CASCADE`). Hoje a API não exclui nenhum dos dois; a cascata cobre a exclusão que vier a existir e a feita direto no banco
- Acesso: o mesmo das avaliações (`ADMIN` e `PROFISSIONAL`), inclusive no histórico sob `/pacientes/{id}/pontos-dor`

## Prontuário e COFFITO 414/2012

A fiscalização do CREFITO-8 pede o prontuário com as evoluções e a identificação de quem atendeu
([#250](https://github.com/FabioCarlesso/carlessopilatesapi/issues/250)). A norma federal é a
[Resolução COFFITO nº 414/2012](https://www.normasbrasil.com.br/norma/resolucao-414-2012_240928.html), que determina:

- o prontuário pode ser eletrônico;
- no prontuário eletrônico, o fisioterapeuta informa, **logo após cada registro, o nome completo e o número no CREFITO**;
- o prontuário contém, no mínimo, a identificação do paciente, a avaliação, o diagnóstico, o plano terapêutico e as evoluções;
- o prontuário pertence ao paciente, e o conteúdo é sigiloso.

Como o sistema atende:

- **Exportação em PDF** (`GET /pacientes/{id}/prontuario/pdf`, e `GET /evolucoes-sessao/{id}/pdf` para uma evolução avulsa), só para os papéis clínicos (`ADMIN`, `PROFISSIONAL`). O PDF traz cabeçalho com o estúdio e a data de geração (fuso do estúdio), identificação do paciente (nome, nascimento, CPF, telefone, e-mail e endereço), anamnese, avaliações (com o diagnóstico), planos de tratamento, reavaliações, análises posturais concluídas e evoluções em ordem cronológica, e "Página X de Y" no rodapé
- **Assinatura de cada evolução**: logo após o conteúdo, a linha "Fisioterapeuta: _nome completo_ — CREFITO nº _número_", tirada do snapshot gravado na evolução (vale quem atendeu e o número que tinha no dia, não o cadastro atual). Evolução anterior à exigência do CREFITO sai com "CREFITO não informado"; sessão sem profissional, com "Fisioterapeuta: não informado"
- **Decidido (2026-11-26)**: o PDF com nome completo e CREFITO em cada registro basta para a fiscalização — **sem assinatura digital certificada** (ICP-Brasil)
- **Período** (`inicio`/`fim`, ambos opcionais e inclusivos; `inicio > fim` → `400`; sem nenhum, o prontuário completo):
  - evoluções pela **data da sessão**, e não por `dataHoraRegistro`: é a sessão que posiciona o atendimento na linha do tempo (mesma ordem da tela), e a evolução pode ser registrada dias depois. Ordem: `sessao.data`, `sessao.horario` (sem horário primeiro), `sessao.id`;
  - reavaliações pela `dataReavaliacao`;
  - anamnese sempre entra: é uma por paciente e é a base do prontuário, sem data de vigência;
  - avaliação fisioterapêutica **vigente** = a última feita antes do `inicio` (ainda valia quando o período começou) mais as feitas dentro do período;
  - plano de tratamento **vigente** = plano não excluído cuja vigência (`dataInicio` até `dataFimPrevista`, aberta quando nula) cruza o período;
  - análise postural (#256): as **concluídas** e ativas, pela data de criação. Saem na seção "Análises posturais", com a vista, os achados pelo rótulo e as observações; o rascunho fica de fora, porque a marcação ainda pode mudar
- **Opções pré-definidas (#248)**: a anamnese, a avaliação e a reavaliação saem também com os campos estruturados, pelos rótulos do catálogo (ex.: "Hiperlordose lombar", "Schober (positivo)") e com o complemento livre; campo vazio não sai, e um valor que saiu do catálogo aparece como foi gravado
- **Rastreio da exportação**: não há tabela de auditoria de ações, então cada exportação gera um log `INFO` (`Prontuário exportado` / `Evolução exportada`) com paciente, período, número de evoluções e o e-mail mascarado de quem exportou — ver [logging](operacao.md#logging-estruturado-e-correlation-id)
- **Guarda — decidido (2026-11-26)**: o prontuário é mantido **pelo maior tempo possível**. Não há descarte nem exclusão automática de evoluções, avaliações, reavaliações, planos ou sessões por tempo — nenhum scheduler apaga dado clínico, e um processo desse tipo não deve ser criado. As exclusões que existem são ações manuais (ex.: excluir a sessão leva a evolução junto; o plano de tratamento é inativado, não apagado)

## Histórico clínico de paciente inativo

- `ativo = false` em paciente marca um **ex-aluno**, não um registro apagado: todo o prontuário dele continua consultável pela API
- As consultas por paciente (`/sessoes`, `/anamneses`, `/avaliacoes-fisioterapeuticas`, `/planos-tratamento`, `/reavaliacoes`, `/evolucoes-sessao`, `/api/nfse-emitidas`) validam apenas a **existência** do paciente (`existsById`); `404 Paciente não encontrado` significa que o id realmente não existe
- Registro ausente para paciente existente usa mensagem própria (ex.: `Anamnese não encontrada para o paciente: {id}`), nunca `Paciente não encontrado`
- **Criar** novo registro clínico continua exigindo paciente ativo, e os sete pontos de criação respondem igual: `404` quando o paciente não existe, `422` quando existe mas está inativo. A regra fica em `util/PacienteGuard.exigirAtivo`, chamada por sessão, anamnese, avaliação, plano de tratamento, reavaliação, evolução e análise postural. A NFSE emitida saiu da lista (#239): é registro fiscal de um pagamento já feito e aceita paciente inativo
- **Atualizar** registro já existente de paciente inativo é permitido — consequência direta de o registro voltar a ser visível
- Os filtros por `paciente.ativo` permanecem nas consultas **financeiras/operacionais** (aulas, dashboard, relatórios de pagamento e de NFSE), onde excluir ex-alunos é intencional

## Preferências do usuário

- Cada usuário possui no máximo um registro de preferências (constraint `UNIQUE user_id`)
- Defaults centralizados no `PreferenciasUsuarioService`: `idioma=PT_BR`, `tema=CLARO`, `notificacoesEmail=true`, `notificacoesPush=false`
- `GET /users/me/preferencias` retorna os defaults quando o usuário ainda não tem registro salvo, sem persistir nada (1 query única via `findByUserEmail`)
- `PUT /users/me/preferencias` cria o registro na primeira chamada e atualiza nas seguintes; protegido contra criação concorrente para o mesmo usuário por lock pessimista em `users` (`UserRepository.findByEmailForUpdate`)
- Campos obrigatórios no PUT: `idioma`, `tema`, `notificacoesEmail`, `notificacoesPush` (Bean Validation `@NotNull`); idioma/tema fora dos enums retornam `400`
- Identificação do dono é feita exclusivamente por `Authentication.getName()`; e-mail é normalizado para lowercase antes da consulta
- A FK `preferencias_usuario.user_id` usa `ON DELETE CASCADE` para que a remoção física de um usuário (cenário de teste e cleanup) leve junto suas preferências
- `dataCriacao`/`criadoPor` são registrados na criação e `dataAtualizacao`/`alteradoPor` em cada atualização ([auditoria](#auditoria-de-criação-e-alteração))

## Locking otimista

Dez entidades editáveis têm `@Version` (coluna `version` da `V40`): `Paciente`, `Profissional`, `Anamnese`,
`AvaliacaoFisioterapeutica`, `PlanoTratamento`, `SessaoPilates`, `EvolucaoSessao`, `Reavaliacao`, `User` e
`PreferenciasUsuario` — além de `Aula`, que já tinha desde a `V34`. Sem ela, duas recepcionistas editando o mesmo
paciente se sobrescreviam em silêncio e a alteração de uma se perdia sem aviso.

- O update compara a `version` enviada pelo cliente com a do registro (`VersaoGuard`) antes de alterar qualquer
  campo. Divergência é `409` `concurrent-modification` e nada é gravado.
- Mesmo com a versão certa, duas requisições simultâneas ainda podem passar pela checagem ao mesmo tempo; o
  `UPDATE ... WHERE version = ?` do Hibernate barra a segunda no flush, com o mesmo `409`.
- **Modo legado temporário:** update sem `version` não é checado contra o que o cliente viu — é o comportamento de
  antes, mantido para o frontend atual seguir funcionando até passar a enviar a versão. A proteção da janela
  leitura → flush continua valendo. Quando o frontend estiver enviando em todas as telas, o modo legado deve ser
  removido e a versão, tornada obrigatória.
- Toda escrita na linha incrementa a versão, inclusive as que não passam pelo `PUT`: ativar/inativar paciente ou
  profissional, realizar/cancelar sessão, troca de senha (que mexe em `users`). Um formulário aberto antes dessas
  ações recebe `409` ao salvar. Realizar/cancelar sessão é um UPDATE em massa, que não passa pelo `@Version`: a
  query incrementa a versão explicitamente, e a resposta relê a sessão para já devolver a versão nova.
- `ConfiguracaoFiscal` nasceu sem o modo legado: a versão é exigida desde a [#302](#configuração-fiscal). A nota de cada
  pagamento também (#303). No registro manual de NFSE, a colisão de versão repete a gravação, que continua idempotente.
- `Pagamento` ficou de fora: suas transições já são protegidas por regras de status e constraints.

## Relatório financeiro consolidado

`GET /api/relatorios/financeiro` (#108) fecha o período do estúdio — antes feito à mão, fora do sistema. É do
`ADMIN` e do `FINANCEIRO`, a mesma área do relatório de repasse por profissional.

- **Período:** `inicio` e `fim` obrigatórios, inclusivos, até 366 dias (o teto do relatório de pagamento do
  profissional, que este chama por baixo). Período sem movimento retorna zeros, não erro.
- **Receita (regime de caixa):** soma de `valor` dos pagamentos `PAGO` com `dataPagamento` no período — o mesmo
  critério do `receitaMesAtual` e dos indicadores do dashboard. Não filtra paciente ativo: o dinheiro entrou. O
  critério de competência (`periodoInicio`/`periodoFim` do pagamento) foi descartado porque o fechamento do estúdio é
  do caixa, e um pacote pago em janeiro para aulas de fevereiro entra em janeiro.
- **Repasses:** a soma dos relatórios de pagamento por profissional no mesmo período, sem cálculo próprio — o
  consolidado bate, por construção, com a soma dos individuais. Vale a regra deles: aulas `realizada = true` com
  `data` no período, de pacientes ativos, com o percentual **atual** do profissional. Profissional inativo entra se
  teve aula com repasse; quem não teve fica de fora da lista.
- **Receita e repasse olham datas diferentes:** a receita vai pelo dia em que o dinheiro entrou, o repasse pelo dia
  da aula. Um pacote pago no fim de um mês tem a receita naquele mês e o repasse espalhado pelos meses das aulas — o
  resultado de um mês isolado pode oscilar, mesmo com a soma do ano correta.
- **Inadimplência:** pagamentos em aberto (`PENDENTE` ou `VENCIDO`) com `dataVencimento` no período e anterior a hoje
  (no fuso do estúdio, `app.fuso-horario`). O `PENDENTE` já vencido entra porque o scheduler que o marca como
  `VENCIDO` só roda com a aplicação acordada. É foto do momento da consulta: um vencido que foi pago depois deixa de
  aparecer, e a cobrança vira receita no mês do pagamento.
- **Resultado líquido:** `receita − repasses`. Pode ser negativo. A inadimplência é informativa e não entra na conta,
  porque não é dinheiro em caixa.
- PDF e XLSX reusam o cálculo do JSON; o XLSX tem as abas `Resumo` e `Repasses`.

## Relatório de pacientes

`GET /api/relatorios/pacientes` (#230) é o relatório de cadastro do estúdio, da recepção (`ADMIN` e `RECEPCAO`).
Não muda a listagem `GET /pacientes`, que continua servindo a tela de cadastro.

- **Situação:** `ATIVOS` por padrão; `TODOS` é a única forma de ver ativos e inativos juntos.
- **Pendências:** CPF, e-mail ou telefone ausentes ou em branco, data de nascimento ausente e, só para paciente
  ativo, falta de plano ativo — paciente inativo sem plano não é pendência. `cadastroIncompleto=true` traz quem tem
  ao menos uma delas.
- **Sem plano ativo:** `semPlanoAtivo=true` traz só pacientes ativos sem plano com `ativo = true`, qualquer que seja a
  `situacao`. São os que estão desatualizados ou não estão sendo cobrados.
- **Plano:** o plano ativo do paciente; se a base tiver dois ativos, vale o de início mais recente.
- **Profissional:** o da próxima aula não realizada (data a partir de hoje, no fuso `app.fuso-horario`) que tenha
  profissional definido. Aulas sem profissional são puladas. `profissionalId` filtra pelo **fisioterapeuta padrão** (#245) ou, para
  quem não tem esse padrão, pelo profissional das próximas aulas. Cada item traz também `profissionalPadrao` (`id`, `nome`).
- **Aniversariantes:** `mesNascimento` compara só o mês da data de nascimento; quem não tem a data fica de fora.
- **Idade:** anos completos na data da consulta.
- **Teto:** sem paginação, porque o volume do estúdio é pequeno. Acima de 5.000 linhas, a resposta é `400`, o mesmo
  teto dos demais relatórios sem paginação.
- PDF e XLSX reusam o JSON, com as mesmas linhas e totais. A coluna Profissional mostra o que a tela mostra: o
  padrão e, quando o das próximas aulas é outro, `Padrão (próximas aulas: Outro)`; sem padrão,
  `Outro (próximas aulas, sem padrão)`. Assim a linha filtrada sempre exibe o profissional do filtro.
## Relatório de recebimentos

`GET /api/relatorios/recebimentos` (#231) é a lista de "quem pagou" no período, para conferir o caixa e conciliar com
o extrato (PIX/dinheiro). `GET /pagamentos` não serve para isso porque filtra por vencimento. É do `ADMIN` e do
`FINANCEIRO`, a mesma área do relatório financeiro.

- **Critério:** pagamentos `PAGO` com `dataPagamento` no período, sem filtrar paciente ativo: o mesmo critério da
  `receita` do relatório financeiro e dos indicadores do dashboard. Sem filtros, o total do relatório é igual à
  receita do financeiro no mesmo período. `PENDENTE` e `VENCIDO` nunca aparecem.
- **Período:** `inicio` e `fim` obrigatórios, inclusivos, até 366 dias. Acima de 5.000 linhas a consulta é recusada
  com `400`, como nas demais respostas sem paginação.
- **Forma "não informada":** pagamento confirmado sem `formaPagamento` (a forma só passou a ser registrada na
  confirmação com a #215, e os confirmados na migração do seufisio não a têm) entra como `NAO_INFORMADA`, que também
  pode ser usada como filtro.
- **Filtros:** `formaPagamento` e `pacienteId` restringem as linhas e os totais. Com filtro, o total deixa de ser a
  receita do período e passa a ser o da seleção.
- PDF e XLSX reusam o cálculo do JSON; o XLSX tem as abas `Resumo` e `Recebimentos`.

## Relatório de frequência e faltas

`GET /api/relatorios/frequencia` (#233) mostra, por paciente e período, as aulas previstas, realizadas e as faltas,
para a recepção agir quando um aluno começa a faltar. É do `ADMIN` e da `RECEPCAO`.

- **O que é falta:** a `Aula` só registra `realizada` sim ou não; não há status de falta nem de reposição. Uma aula
  com data **anterior a hoje** (fuso do estúdio) e `realizada = false` conta como falta. A aula de hoje e as futuras
  ainda podem ser realizadas e não entram em nenhuma conta, nem como prevista.
- **Previstas e taxa:** previstas são as aulas do período até ontem; taxa de presença é realizadas / previstas, em
  percentual com 1 casa decimal (`HALF_UP`). Paciente sem aula prevista no período não aparece. Pacientes inativos com
  aulas no período aparecem.
- **Filtros:** `profissionalId` conta só as aulas daquele profissional (aulas sem profissional ficam de fora);
  `pacienteId` restringe ao paciente; `taxaMaxima` (0–100) traz só quem está **abaixo** do valor, comparando a razão
  exata, sem o arredondamento (75 não inclui quem tem exatamente 75%).
- **Ordem:** menor presença primeiro, depois mais faltas, nome e id.
- **Limites:** período de até 366 dias; acima de 5.000 linhas, `400`.
- **Dados da migração:** as aulas de out–nov/2026 foram marcadas como realizadas em lote na virada do seufisio, então
  a frequência só é confiável a partir de 25/11/2026.
- **Aula reservada (#263):** fica fora do relatório. O paciente avisou a ausência e pagou a reserva: ela não é presença
  nem falta.

## Relatório de aulas sem evolução

`GET /api/relatorios/aulas-sem-evolucao` (#234) aponta as aulas que já aconteceram e estão sem evolução no prontuário. A
agenda e o repasse ficam na **aula** (`Aula`), e o prontuário na **sessão** (`SessaoPilates`) com a sua evolução
(`EvolucaoSessao`); desde a #246 a sessão pode estar vinculada à aula
(ver [Aula × Sessão × Atendimento](#aula--sessão--atendimento)). É só do `ADMIN`: o profissional ainda não pode ver as
próprias aulas porque `User` e `Profissional` não têm vínculo.

- **Situações (#293):** `REALIZADA_SEM_EVOLUCAO` é a aula marcada como realizada; `NAO_MARCADA` é a não realizada, de
  paciente ativo, cujo horário já terminou (`horario` + `app.agenda.duracao-aula-minutos`, no fuso do estúdio; sem
  horário, a partir do dia seguinte). Registrar o atendimento já marca a aula como realizada (#246), então olhar só as
  realizadas escondia a aula que ninguém registrou. O relatório só aponta: nada é marcado sozinho.
- **Em dia:** aulas com evolução ÷ (com evolução + pendentes), arredondado para baixo, para 100% só aparecer sem
  pendência. Feriado, reservada e `NAO_VEM` ficam fora das linhas e dos totais.
- **Correspondência aula ↔ sessão:** a aula com sessão vinculada (#246) usa o vínculo: conta como "com evolução" só se
  a sessão **dela** tem `EvolucaoSessao` — outra sessão do paciente no mesmo dia, evoluída, não a tira do relatório.
  A aula sem vínculo (anterior à #246, ou que a V50 não vinculou) cai para o casamento antigo: conta como "com
  evolução" quando existe ao menos uma sessão **avulsa** do **mesmo paciente** na **mesma data** com
  `EvolucaoSessao`. Vale qualquer sessão avulsa do dia, de qualquer profissional e status, e o horário não é
  comparado; a sessão vinculada a outra aula é dessa aula e não conta.
- **Aula de feriado** (#244) não entra: ela conta como realizada, mas não teve atendimento a evoluir.
- **Aula reservada** (#263) também não entra: o paciente estava ausente, não houve atendimento.
- **Só a evolução estruturada conta:** o campo legado `sessoes_pilates.evolucao` (texto livre, fora do contrato REST)
  é ignorado. Sessão sem `EvolucaoSessao` não basta.
- **Entram também** aulas realizadas de paciente inativo (o controle do prontuário vale para o período em que ele frequentou) e
  aulas sem profissional, que formam no resumo o grupo `Sem profissional`.
- **Período:** `inicio` e `fim` obrigatórios, inclusivos, até 366 dias. Acima de 5.000 linhas a consulta é recusada
  com `400`.
- **Filtros:** `profissionalId` restringe linhas e resumo às aulas desse profissional; `situacao`, só as linhas.
- Aulas de out–nov/2026 foram marcadas como realizadas em lote na virada do seufisio e as que não tinham evolução
  correspondente aparecem aqui (as 28 da Camila, por exemplo).

## Relatório de planos sem cobrança

`GET /api/relatorios/planos-sem-cobranca` (#292) aponta o que falta lançar. Com a geração automática
[desligada](#scheduler-processos-automáticos) (#271), a renovação esquecida tira o paciente da agenda e da cobrança sem
aviso. É da área de cobrança (`ADMIN`, `RECEPCAO` e `FINANCEIRO`).

- **Base:** planos ativos de pacientes ativos, um por linha. O plano que só começa depois da antecedência não entra.
- **Cobertura:** o maior `periodoFim` entre as cobranças de pacote do **paciente**, em qualquer plano e status. Assim,
  quem trocou de plano no meio do período não aparece (#266), e a cobrança em aberto conta como lançada: ela é da
  inadimplência. O complemento (#263) não cobre.
- **Situações**, com hoje no fuso do estúdio: `SEM_COBRANCA` (nenhuma cobrança de pacote), `ENCERRADO` (cobertura
  terminou antes de hoje) e `A_ENCERRAR` (termina entre hoje e hoje + `dias`, inclusive).
- **Início sugerido:** o maior entre o dia seguinte à cobertura e o `dataInicio` do plano.
- **Ordem:** pela situação, na sequência acima; depois o fim mais antigo, o nome e o id.

## Relatório de ocupação da grade

`GET /api/relatorios/ocupacao` (#235) é a grade semanal que orienta a venda de horários e o uso da lista de espera.
É do `ADMIN` e da `RECEPCAO`.

- **Base:** as aulas da semana (segunda a domingo da data pedida), as mesmas da agenda (paciente ativo), não os
  planos. Agrupam-se por data, horário e profissional. **Ocupação** = alunos distintos da célula; **vagas** =
  `app.agenda.capacidade-por-horario` − ocupação, nunca negativas.
- **Sem profissional ou sem horário:** a célula aparece, para nenhuma aula sumir da grade, mas não conta vaga
  (`capacidade` e `vagas` nulas). Sem profissional a aula não ocupa a agenda de ninguém, como na checagem de
  capacidade (#106); sem horário não há horário a vender.
- **Disponibilidade:** a mesma regra de `GET /profissionais/{id}/disponibilidades/verificar`. Profissional sem faixas
  cadastradas está disponível em qualquer horário. Com faixas, a célula está dentro quando alguma faixa do mesmo dia da
  semana contém o horário de início da aula (`horaInicio <= horario < horaFim`). Fora dela, a célula mostra a
  ocupação, mas oferece `0` vaga e não soma capacidade nos totais.
- **Agenda do profissional bloqueada** (#274): a célula cujo horário cai num bloqueio do próprio profissional (avulso ou
  recorrente, dia inteiro ou faixa `horaInicio <= horario < horaFim`) vem com `bloqueada: true`, oferece `0` vaga e não
  soma capacidade, como a que está fora da disponibilidade. Os bloqueios do estúdio não entram nessa conta.
- **Lista de espera:** conta as entradas ativas de pacientes ativos (as mesmas de `GET /lista-espera`) do mesmo dia
  da semana cuja faixa contém o horário da célula (`horaInicio <= horario < horaFim`). Célula sem horário conta `0`.
- **Lotado:** ocupação maior ou igual à capacidade.
- A grade só mostra horários que têm aula na semana: horários livres da disponibilidade, sem nenhum aluno, não viram
  células.

## Indicadores do dashboard

`GET /dashboard/indicadores` e `GET /dashboard/aulas-por-profissional` (#202) são restritos a `ADMIN`; o `GET /dashboard/resumo` é da equipe toda, com a `receitaMesAtual` só para `ADMIN` e `FINANCEIRO`.

- A janela de `indicadores` tem `meses` meses (padrão 12, de 1 a 24, fora disso `400`) e termina no mês atual, que entra na série. Todo mês da janela aparece nas três séries, com zero quando não houve movimento.
- **Receita:** soma de `valor` dos pagamentos `PAGO`, pelo mês de `dataPagamento` — o mesmo critério do `receitaMesAtual` do resumo.
- **Aulas:** `realizadas` conta `realizada = true` e `agendadas` conta `realizada = false`, pelo mês de `data` — o mesmo par do resumo. Ocupação = realizadas / (realizadas + agendadas).
- **Pacientes:** `novos` conta por `dataCadastro` e `inativados` por `dataInativacao`. Pacientes sem essas datas (anteriores à `V41`) não entram em nenhum mês; um paciente reativado deixa de contar como evasão. A API grava a data do dia ao criar e ao inativar, então uma importação pelo `scripts/import_seufisio.py` põe todos os pacientes no mês da carga; o `scripts/gerar_sql_datas_seufisio.py` restaura depois as datas reais de cadastro e de inativação do seufisio (ver [Datas de cadastro e de inativação](importacao-seufisio.md#datas-de-cadastro-e-de-inativação)). Na migração de novembro de 2026 as datas foram restauradas, e a série bate mês a mês com o seufisio.
- **Ranking por profissional:** aulas `realizada = true` entre `inicio` e `fim` (inclusive), do maior total para o menor e, no empate, por nome. Sem os dois parâmetros, usa o mês atual; com só um, período invertido ou acima de 366 dias, `400`. Profissional inativo aparece se teve aulas; aula sem profissional fica de fora.
- Diferente das demais consultas de aulas, os indicadores **não** excluem pacientes inativos: no histórico, a inativação de hoje apagaria aulas que aconteceram.

## Auditoria de criação e alteração

Autor e momento da criação e da última alteração são gravados automaticamente pelo Spring Data Auditing (#109), na
superclasse `EntidadeAuditavel`. Nenhum service preenche esses campos, e o que o cliente enviar neles é ignorado.

- **Entidades auditadas:** pacientes, profissionais, planos, pagamentos, aulas, lista de espera, bloqueios de agenda,
  NFS-e emitidas, configuração fiscal e os dados clínicos (anamnese, avaliação fisioterapêutica, análise postural, plano de tratamento,
  sessão, evolução de sessão e reavaliação).
- **Fora da auditoria:** registros técnicos (`users`, preferências, refresh e reset tokens), a foto da análise
  postural (a análise em si é auditada) e os contatos de cobrança, que já guardam `registradoPor`/`registradoEm` e
  nunca são alterados.
- **Autor:** o e-mail do usuário autenticado. Processos sem usuário — os schedulers de cobrança — gravam `system`.
- **Fuso:** as datas de auditoria saem no horário do estúdio (`app.fuso-horario`, padrão `America/Sao_Paulo`), não no
  da JVM, que roda em UTC no container. Valores gravados antes dessa correção — inclusive os `data_criacao` herdados das
  tabelas clínicas — ficam no fuso em que foram gravados: sem backfill, porque não há como saber o fuso de cada linha.
- `dataCriacao`/`criadoPor` não mudam depois da criação. `dataAtualizacao`/`alteradoPor` ficam nulos até a primeira
  alteração e passam a refletir a última.
- Só alterações que mudam a linha contam: um `PUT` sem nenhum campo diferente não atualiza `dataAtualizacao`. A
  substituição da foto da análise postural conta como alteração da análise.
- Registros anteriores à `V43` ficam com autor nulo, e os das tabelas que não tinham timestamp também ficam sem
  `dataCriacao`: não há como saber quem os criou, nem quando.
- É só autoria: o que mudou em cada alteração não é guardado. Um histórico de valores (Hibernate Envers) seria um
  passo separado.

## Scheduler (processos automáticos)

| Cron (default) | Horário | Ação | Propriedade |
|---|---|---|---|
| `0 0 6 * * *` | 06:00 todo dia | Marca como `VENCIDO` pagamentos `PENDENTE` com `dataVencimento` passada | `app.cobranca.cron-vencidos` (env `APP_COBRANCA_CRON_VENCIDOS`) |
| `-` (desligado, #271) | 07:00 todo dia quando ligado (`0 0 7 * * *`) | Gera cobranças futuras para planos ativos quando faltam ≤ 7 dias para o fim do período atual; a renovação começa no dia seguinte ao `periodoFim` anterior e termina na última aula do novo pacote (#243). Só pacotes contam: o complemento de aula convertida (#263) é ignorado. A primeira cobrança de um plano sem cobranças segue a regra abaixo (#266) | `app.cobranca.cron-cobrancas-futuras` (env `APP_COBRANCA_CRON_COBRANCAS_FUTURAS`) |

**Geração automática desligada (#271).** Depois da virada do seufisio, a clínica prefere lançar a próxima cobrança à
mão quando o pacote acaba, acertando pacote, valor e reserva com o paciente antes. Por isso o padrão de
`app.cobranca.cron-cobrancas-futuras` é `-`, e nenhuma renovação nasce sozinha: a recepção lança pelo
`POST /pagamentos`, informando o `periodoInicio`. A subida registra no log se a geração está ligada ou desligada. O
código continua: definir `APP_COBRANCA_CRON_COBRANCAS_FUTURAS` com um cron (ex.: `0 0 7 * * *`) a religa, com as regras
abaixo. A marcação de `VENCIDO` continua ligada e não aceita `-`.

**Primeira cobrança de um plano (#266).** Antes, o plano ativo sem nenhuma cobrança recebia uma começando no dia do
scheduler, o que cobrava duas vezes o mês de quem trocava de plano (o caso real: dezembro pago no plano antigo e
cobrado de novo no novo a partir de 02/12). Agora o início é o maior entre:

- o `dataInicio` do plano;
- o dia seguinte ao último `periodoFim` das cobranças de **pacote** do paciente em **outros** planos, em qualquer
  status — o período já cobrado no plano antigo continua dele;
- hoje, no fuso do estúdio (`app.fuso-horario`): nada retroativo.

Esse início é ajustado para o primeiro dia de aula do plano a partir dele, e a cobrança só é gerada quando faltam 7
dias ou menos, a mesma antecedência da renovação. A renovação de quem já tem cobrança não mudou.

O vencimento das cobranças geradas pelo scheduler é definido por `app.cobranca.vencimento-dias` (env
`APP_COBRANCA_VENCIMENTO_DIAS`, default `10`), somado ao início do período. O tamanho padrão de página nas
listagens paginadas é controlado por `spring.data.web.pageable.default-page-size`, alimentado pela env
`APP_PAGINACAO_TAMANHO_PADRAO` (default `10`).

As alterações feitas pelos schedulers são gravadas com autor `system` ([auditoria](#auditoria-de-criação-e-alteração)).

## Ver também

- [`api.md`](api.md) — contrato REST e comportamento por endpoint
- [`arquitetura.md`](arquitetura.md#tratamento-de-erros) — mapeamento de exceções para status HTTP
- [`context.md`](context.md) — modelo de dados e decisões de design
