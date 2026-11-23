-- 0.12.11: lista de servidores (um ativo) e atualização do app por aparelho (código + chave)
create table if not exists servidor(id integer primary key, nome text, endereco text, criado text);
create table if not exists instalacao(id integer primary key, aparelho text unique, chave text, chave_nova text, nome text, versao text, conta text, primeiro text, visto text, liberado integer default 1, ip text, baixou text);
