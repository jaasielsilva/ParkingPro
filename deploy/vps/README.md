# Produção: https://parkingpro.erpcorporativo.cloud

## Como publicar
`git push` na `main`. A esteira (`.github/workflows/ci.yml`) roda testes e varreduras; se tudo passar, o job
**deploy** envia o commit ao servidor, que faz backup do banco, reconstrói e confere o site. Falhou em qualquer
etapa, a produção não muda (se falhar já no servidor, veja o log do job).

## No servidor (`ssh root@187.77.245.121`, pasta `/opt/parkingpro`)
| Tarefa | Comando |
|---|---|
| Abrir / fechar o cadastro de contas | `bash deploy/vps/cadastro.sh abrir` / `fechar` |
| Configurar envio real de e-mail | `bash deploy/vps/configurar-email.sh` |
| Ligar o WhatsApp de piloto (WAHA, numero descartavel) / desligar | `bash deploy/vps/configurar-waha.sh` / `... desligar`; depois, na tela Atendimento > Canal do WhatsApp, **Conectar número** (o QR aparece na própria tela e o token do webhook é criado sozinho). `waha-sessao.sh` fica só como alternativa manual |
| Backup agora | `bash deploy/vps/backup.sh` (diário às 03:30, em `/var/backups/parkingpro`) |
| Logs | `docker compose -p parkingpro logs -f backend` |

Sem SMTP configurado, os e-mails ficam no Mailpit: `ssh -L 8027:127.0.0.1:8027 root@187.77.245.121` e abra
http://localhost:8027.

Painel do WAHA (alternativa manual ao QR da tela): `ssh -L 3040:127.0.0.1:3040 root@187.77.245.121` e abra http://localhost:3040/dashboard (usuario e senha em `WAHA_DASHBOARD_*` no `.env`). O WAHA nao tem porta publica.

## Cuidados
- O `.env` do servidor tem a chave do MFA e da fila de e-mail: guarde uma cópia fora dele.
- Os backups ficam no próprio servidor: copie para fora periodicamente.
- A chave de deploy do GitHub só consegue publicar, mas publicar equivale a rodar código como root.
- Volta de versão: `git revert` do commit e `git push`. Scripts de banco não voltam sozinhos.
