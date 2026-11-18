# Painel de contas do LumeStarTV

Cadastro de contas (usuário e senha), vencimento, data de pagamento, prazo para reativar e até 3 aparelhos por conta.
Só precisa do Python 3 (nada para instalar). O banco é o arquivo `painel.db`, criado ao lado do script.

## Rodar no computador (teste na rede de casa)
1. Abra o terminal nesta pasta e rode `python painel.py`.
2. No navegador, abra `http://localhost:8080/admin` e crie o administrador (só na primeira vez).
3. Na TV, na tela **Entrar**, toque em **Servidor…** e digite o IP do computador com a porta, por exemplo `192.168.2.106:8080`.

Conta de teste criada na primeira execução: usuário `sbj1994`, senha `1994`, vencendo em 30 dias. Troque a senha no painel antes de liberar para clientes.

## Online
Para clientes em outros lugares, o painel precisa ficar num servidor na internet **com HTTPS** (senha nunca deve trafegar sem criptografia).
Rode o mesmo `painel.py` atrás de um proxy com certificado (ex.: Caddy) e use o endereço `https://...` no campo Servidor do app.

## Na Cloudflare (desde 17/11/2026)
O painel agora roda na Cloudflare (pasta `worker/painel`, banco D1 `lumestar-painel`), sempre no ar e com HTTPS, sem depender deste computador.
Este `painel.py` fica só como cópia de segurança: **não use os dois ao mesmo tempo** (os bancos não se sincronizam).
