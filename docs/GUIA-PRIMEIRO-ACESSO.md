# ParkingPro: primeiro acesso, passo a passo

Cenário: você administra um estacionamento com 30 vagas, o **Estacionamento Centro**, e tem mensalistas que pagam por Pix ou transferência.

Faça os passos **na ordem**. Cada um depende do anterior.

```
Conta → Estacionamento → Vagas → Clientes → Cobranças → Pagamentos → Acompanhamento
```

Tempo estimado do primeiro cadastro com 3 clientes: cerca de 15 minutos.

---

## Passo 0: criar a conta e entrar

1. Na tela de login, clique em **Criar conta**.
2. Preencha nome, organização, e-mail e senha (10 a 72 caracteres).
3. Abra o e-mail de confirmação e clique no link. No ambiente local ele chega em http://localhost:8025.
4. Volte e entre com e-mail e senha.

A primeira conta da organização é **Administrador**.

> Recomendado: em **Configurações**, ative a verificação em duas etapas e guarde os códigos de recuperação.

Para dar acesso a outra pessoa: **Configurações** → **Equipe** → **Convidar pessoa**. Ela recebe um link, que vale 48 horas, e cria a própria senha.

| Papel | O que pode |
|---|---|
| Operador | vagas, atendimento e lista de clientes com dados mascarados |
| Financeiro | também cobranças, recebimentos, clientes e relatórios |
| Administrador | tudo, inclusive emitir, cancelar e cuidar da equipe |

Os passos 1, 2 e 4 são do **Administrador**. Os passos 3, 5 e 6 também podem ser feitos pelo **Financeiro**.

## Passo 1: cadastrar o estacionamento

Menu **Estacionamentos** → **Novo estacionamento**.

| Campo | Exemplo |
|---|---|
| Nome | Estacionamento Centro |
| CNPJ | opcional |
| Situação | Ativo |

Se você tem mais de um estacionamento, cadastre todos agora.

## Passo 2: criar as vagas

Menu **Estacionamentos** → **Ver mapa**, na linha do estacionamento.

**Se o mapa já mostra 30 vagas, pule este passo.** O botão **Criar vagas** acrescenta vagas novas às que já existem.

1. Em **Novas vagas**, digite `30`.
2. Clique em **Criar vagas**.

Para marcar uma vaga, clique nela e escolha **Livre**, **Ocupada** ou **Reservada**, ou vincule um mensalista. Essa marcação é manual: o sistema não detecta a entrada do carro.

## Passo 3: cadastrar os mensalistas

Menu **Clientes** → **Novo cliente**.

| Nome | CPF | Placa | Mensalidade | Vencimento |
|---|---|---|---|---|
| João Teste | 529.982.247-25 | ABC1D23 | 150,00 | dia 10 |
| Maria Teste | 111.444.777-35 | DEF4G56 | 200,00 | dia 10 |
| Carlos Teste | 123.456.789-09 | GHI7J89 | 180,00 | dia 5 |

Atenção:

- **O CPF ou CNPJ é o que identifica o pagamento.** Cadastre o de quem paga. O sistema confere os dígitos e recusa número errado.
- O vencimento vai do dia 1 ao 28.
- Ainda não há importação de clientes por planilha: o cadastro é um a um.

## Passo 4: gerar as cobranças do mês

Menu **Cobranças**.

1. Confira o mês no topo.
2. Clique em **Emitir** (o botão mostra o mês).
3. Confira quantas cobranças serão criadas, o total e os cadastros a revisar. Depois confirme.

Cada cliente ativo recebe uma cobrança. **Sem este passo nenhum pagamento é reconhecido.**

Pode clicar de novo sem medo: quem já tem cobrança no mês não recebe outra. Use isso quando cadastrar um cliente no meio do mês.

## Passo 5: registrar os pagamentos

### Opção A: importar a planilha (Pix e transferências)

1. No extrato do banco, separe os recebimentos do mês.
2. No Excel, monte três colunas: `documento`, `valor`, `data`.
3. Salve como **CSV (separado por ponto e vírgula)**.
4. Menu **Cobranças** → aba **Pagamentos e conferência** → **Escolher arquivo CSV**.

```
documento;valor;data
529.982.247-25;150,00;10/12/2026
111.444.777-35;210,00;10/12/2026
999.999.999-99;180,00;05/12/2026
```

> No Excel, formate a coluna `documento` como **Texto** antes de digitar. Senão ele apaga os zeros do começo do CPF.

Resultado esperado:

| Linha | O que acontece |
|---|---|
| João, 150,00 | baixa automática |
| Maria, 210,00 | vai para conferência (valor diferente) |
| CPF 999.999.999-99 | vai para conferência (não cadastrado) |

### Opção B: baixa manual (dinheiro ou maquininha)

Menu **Cobranças** → clique no cliente → **Registrar recebimento**.

Não use as duas opções para o mesmo pagamento. Se a planilha trouxer um valor igual ao de uma baixa manual do mesmo cliente, com até 5 dias de diferença, a linha vai para conferência como possível repetição.

## Passo 6: resolver a conferência

Menu **Cobranças** → aba **Pagamentos e conferência** → **Para conferir** → **Conferir**.

- **Confirmar:** escolha o cliente e a cobrança em aberto, de qualquer mês. Se o valor for diferente ou o pagador for outra pessoa, escreva o motivo. Aceitar a diferença quita a cobrança inteira.
- **Rejeitar:** quando o pagamento não é de mensalidade ou está errado.

Antes de rejeitar, confira o extrato. Importar a mesma linha de novo não traz o pagamento de volta: ela é tratada como repetida.

Se um parente ou uma empresa pagou pelo cliente, busque o cliente, escolha a cobrança e explique no motivo.

Um pagamento confirmado não pode ser desfeito pelo sistema. Confira antes de confirmar.

## Passo 7: acompanhar

| Onde | Para quê |
|---|---|
| **Início** | vagas, recebido no mês e pendências |
| **Sino**, no topo | pagamentos para conferir, pedidos no atendimento e cobranças que venceram ontem |
| **Cobranças** → filtro **Vencidas** | quem cobrar |
| **Relatórios** | exportar cobranças e pagamentos para o contador |

---

## Rotina depois de configurado

| Quando | O que fazer |
|---|---|
| Início do mês | emitir as cobranças |
| Todo dia ou toda semana | importar os pagamentos e resolver a conferência |
| Após o vencimento | filtrar **Vencidas** e cobrar |
| Fim do mês | exportar os relatórios |

## Se algo não funcionar

| Sintoma | Causa provável |
|---|---|
| Tudo caiu em conferência | as cobranças do mês não foram emitidas, ou os CPFs não estão cadastrados |
| "Documento inválido" na planilha | CPF sem os 11 dígitos (zero apagado pelo Excel ou CPF mascarado pelo banco) |
| "CPF ou CNPJ inválido" no cadastro | algum número foi digitado errado |
| Valor certo, mas não baixou | a mensalidade já estava paga, ou o cliente está inativo |
| "Já importado" | a linha já foi processada antes |
