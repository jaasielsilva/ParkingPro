# ADR 0006 - PWA com service worker próprio

## Contexto
O app precisa ser instalável em Android e iPhone. O `ngsw` do Angular confere o hash do `index.html`, mas aqui o
nginx grava um nonce da CSP diferente em cada resposta, o que o faria entrar em modo degradado.

## Decisão
Service worker pequeno em `frontend/public/sw.js`: cache só de arquivos estáticos e uma tela "sem conexão".
Nunca guarda HTML nem `/api` (dados pessoais).

## Consequências
Sem uso offline dos dados. Versões novas chegam na próxima navegação, sem aviso de atualização. A instalação em
celular exige o app publicado com HTTPS.
