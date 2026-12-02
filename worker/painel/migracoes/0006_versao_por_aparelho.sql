-- Lite ou full por aparelho: o usuário escolhe no app (nivel_pedido) e o administrador pode fixar no painel (nivel_painel).
-- Vazio = automático. O painel vale mais que a escolha do usuário.
alter table instalacao add column nivel_pedido text default '';
alter table instalacao add column nivel_painel text default '';
alter table instalacao add column nivel_atual text default '';
