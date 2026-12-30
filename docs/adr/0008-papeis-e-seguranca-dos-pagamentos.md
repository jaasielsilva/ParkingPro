# ADR 0008 — Papéis e segurança dos pagamentos

**Status:** aceita · **Data:** 2026-12-29 · Complementa o [ADR 0005](0005-conciliacao-por-planilha.md)

## Contexto
Qualquer usuário logado via o cadastro completo dos clientes e dava baixa. Duas pessoas podiam conferir o mesmo pagamento ao mesmo tempo, e nada no banco impedia dois pagamentos confirmados para a mesma mensalidade. Antes de cobrar por um provedor de pagamento, isso precisa estar fechado.

## Decisão
**Papéis** (fixos; a autorização é do servidor, `SecurityConfig` + `@PreAuthorize`)

| Papel | Pode |
|---|---|
| `USER` (operador) | Vagas, atendimento e lista de clientes com documento e telefone mascarados. No painel, só a ocupação |
| `FINANCEIRO` | O mesmo, mais cobranças, recebimentos, conferência, cadastro de clientes e relatórios |
| `ADMIN` | Tudo, inclusive estacionamentos, emitir e cancelar cobranças, equipe, canal do WhatsApp, auditoria e pedidos de privacidade |

- O script `017` converte quem era `USER` em `FINANCEIRO`, para ninguém perder acesso. O administrador reduz para operador na tela Equipe.
- A pessoa entra por convite: recebe um link de uso único (48 h) e cria a própria senha. Mudar o papel ou desativar encerra as sessões dela, porque o papel viaja no token. Ninguém altera o próprio acesso.

**Pagamentos**
- `pagamento` tem `@Version`: de duas conferências simultâneas, uma recebe 409.
- O banco garante no máximo um pagamento `CONFIRMADO` por mensalidade (índice único filtrado, script `016`). Se já houver repetidos, o script mantém o primeiro e devolve os outros à conferência, sem apagar nada.
- `chave_externa` é única por conta. Hoje é o hash da linha da planilha; depois será o número da cobrança no provedor. A primeira ocorrência de uma linha usa o hash de documento + valor + data; a segunda linha igual no mesmo arquivo (dois Pix no mesmo dia) acrescenta `#2`, e assim por diante. Assim os dois entram e o reenvio do arquivo continua sem duplicar.
- Pagamento rejeitado guarda a chave, então reimportar a linha não o traz de volta. Para corrigir uma rejeição (engano, ou pagador cadastrado depois), o financeiro usa "Devolver à conferência" (`POST /pagamentos/{id}/reabrir`), que fica na auditoria.
- Valor diferente ou documento de outro pagador só é aceito com motivo. A diferença fica em `pagamento.ajuste`, o motivo em `observacao`, e a auditoria registra os dois fatos sem dados pessoais.
- Linha de planilha igual a uma baixa manual do mesmo cliente e valor, com até 5 dias de distância, vai para conferência como possível repetição.
- Cancelar cobrança exige motivo e só vale para cobrança em aberto.
- O usuário de runtime tem `DENY DELETE` em `pagamento` e `mensalidade`: registro financeiro não se apaga.

**Dados pessoais**
- CPF e CNPJ são validados pelo dígito verificador, inclusive o CNPJ alfanumérico. Documento antigo com dígito errado é aceito até alguém corrigi-lo.
- Listas saem mascaradas. Abrir a ficha completa, exportar CSV e exportar os dados do titular ficam na auditoria.
- A eliminação a pedido do titular apaga placa, telefone e e-mail, inativa o cadastro e libera a vaga. Nome, documento e histórico ficam, pela guarda fiscal: a pessoa continua identificável. Exige não ter cobrança em aberto.

## Consequências
- Se o `016` encontrar repetidos, o total recebido de meses passados diminui até a conferência ser resolvida. Confira a fila depois de aplicar.
- Aceitar uma diferença quita a mensalidade inteira. Não há saldo parcial nem estorno de pagamento confirmado.
- Papéis continuam fixos, sem permissões por estacionamento.
- No atendimento, o operador vê a mensalidade contratada, mas não o total em aberto. Ele também não busca clientes por CPF/CNPJ: por tentativas, descobriria os dígitos mascarados.
- Linha de planilha sem data é recusada: assumir "hoje" faria o reenvio do arquivo dar baixa em outra mensalidade.
- A conta sempre mantém ao menos um administrador ativo.
