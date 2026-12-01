-- Fase 0 (linha de base): o que cada aparelho consegue (Android, arquitetura, RAM, WebView, PiP) e como o app se comporta nele
-- (abertura a frio, aberturas, fechamentos sozinhos e travamentos). Nada de conta, lista ou senha.
alter table instalacao add column cap text;
alter table instalacao add column aberturas integer default 0;
alter table instalacao add column quedas integer default 0;
alter table instalacao add column anrs integer default 0;
