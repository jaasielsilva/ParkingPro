# ParkingPro: primeiro acesso, passo a passo

Cenário: você administra um estacionamento com 30 vagas, o **Estacionamento Centro**, e tem mensalistas que pagam por Pix ou transferência.

Faça os passos **na ordem**. Cada um depende do anterior.

```
Conta → Empresa → Vagas → Clientes → Mensalidades → Pagamentos → Acompanhamento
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

## Passo 1: cadastrar o estacionamento

Menu **Empresas** → **Nova empresa**.

| Campo | Exemplo |
|---|---|
| Nome | Estacionamento Centro |
| CNPJ | opcional |
| Situação | Ativa |

Se você tem mais de um estacionamento, cadastre todos agora.

## Passo 2: criar as vagas

Menu **Mapa de Vagas**.

**Se o mapa já mostra 30 vagas, pule este passo.** O botão **Criar vagas** acrescenta vagas novas às que já existem.

1. Escolha o estacionamento no topo.
2. Em **Novas vagas**, digite `30`.
3. Clique em **Criar vagas**.

Para marcar uma vaga, clique nela e escolha **Livre**, **Ocupada** ou **Reservada**. Essa marcação é manual: o sistema não detecta a entrada do carro.

## Passo 3: cadastrar os mensalistas

Menu **Clientes** → **Novo cliente**.

| Nome | CPF | Placa | Mensalidade | Vencimento |
|---|---|---|---|---|
| João Teste | 111.111.111-11 | ABC1D23 | 150,00 | dia 10 |
| Maria Teste | 222.222.222-22 | DEF4G56 | 200,00 | dia 10 |
| Carlos Teste | 333.333.333-33 | GHI7J89 | 180,00 | dia 5 |

Atenção:

- **O CPF ou CNPJ é o que identifica o pagamento.** Cadastre o de quem paga. Depois de salvo ele não pode ser alterado.
- O vencimento vai do dia 1 ao 28.
- Ainda não há importação de clientes por planilha: o cadastro é um a um.

## Passo 4: gerar as cobranças do mês

Menu **Mensalidades**.

1. Confira o mês no topo.
2. Clique em **Gerar mensalidades do mês**.

Cada cliente ativo recebe uma cobrança. **Sem este passo nenhum pagamento é reconhecido.**

Pode clicar de novo sem medo: quem já tem cobrança no mês não recebe outra. Use isso quando cadastrar um cliente no meio do mês.

## Passo 5: registrar os pagamentos

### Opção A: importar a planilha (Pix e transferências)

1. No extrato do banco, separe os recebimentos do mês.
2. No Excel, monte três colunas: `documento`, `valor`, `data`.
3. Salve como **CSV (separado por ponto e vírgula)**.
4. Menu **Pagamentos** → **Escolher arquivo CSV**.

```
documento;valor;data
111.111.111-11;150,00;10/12/2026
222.222.222-22;210,00;10/12/2026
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

Menu **Mensalidades** → botão **Dar baixa** na linha do cliente.

Não use as duas opções para o mesmo pagamento.

## Passo 6: resolver a conferência

Menu **Pagamentos** → **Aguardando conferência**.

- **Confirmar:** escolha a mensalidade em **Quitar mensalidade…**. Só aparece quando o CPF é de um cliente cadastrado com cobrança em aberto no mês atual.
- **Rejeitar:** quando o pagamento não é de mensalidade ou está errado.

Antes de rejeitar, confira o extrato. Importar a mesma linha de novo não traz o pagamento de volta: ela é tratada como repetida.

Se um parente ou uma empresa pagou pelo cliente, hoje não dá para vincular. Rejeite o pagamento e use **Dar baixa** na mensalidade do cliente, anotando o motivo.

## Passo 7: acompanhar

| Onde | Para quê |
|---|---|
| **Dashboard** | vagas, recebido no mês e pendências |
| **Mensalidades** → filtro **Vencidas** | quem cobrar |
| **Relatórios** | exportar mensalidades e pagamentos para o contador |

---

## Rotina depois de configurado

| Quando | O que fazer |
|---|---|
| Início do mês | gerar as mensalidades |
| Todo dia ou toda semana | importar os pagamentos e resolver a conferência |
| Após o vencimento | filtrar **Vencidas** e cobrar |
| Fim do mês | exportar os relatórios |

## Se algo não funcionar

| Sintoma | Causa provável |
|---|---|
| Tudo caiu em conferência | as mensalidades do mês não foram geradas, ou os CPFs não estão cadastrados |
| "Documento inválido" | CPF sem os 11 dígitos (zero apagado pelo Excel ou CPF mascarado pelo banco) |
| Valor certo, mas não baixou | a mensalidade já estava paga, ou o cliente está inativo |
| "Já importado" | a linha já foi processada antes |
