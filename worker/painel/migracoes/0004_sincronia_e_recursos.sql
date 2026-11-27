-- 0.13.1: diário de sincronização por conta (♥, Visto, Continuar assistindo) e o que cada conta pode usar.
create table if not exists sincronia(conta_id integer primary key, diario text, atualizado text, aparelho text);
alter table conta add column pode_baixar integer default 1;
alter table conta add column pode_4k integer default 1;
