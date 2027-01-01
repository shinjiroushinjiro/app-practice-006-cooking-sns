#!/bin/sh
# API が使う DB の利用者（hinata_app）を作る。何度動かしてもよく、動かすとパスワードが APP_DB_PASSWORD に変わる
# 表を触る権限は、Flyway が表を作った後に渡す（src/main/resources/db/migration/afterMigrate.sql）
# DB の入れ物の中で、表を作る利用者として動かす。パスワードは、画面にも命令の引数にも出さない
set -e
: "${APP_DB_PASSWORD:?APP_DB_PASSWORD を設定してください}"

psql -v ON_ERROR_STOP=1 --no-psqlrc --quiet --single-transaction \
	--username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
\getenv app_password APP_DB_PASSWORD
select 'create role hinata_app login' where not exists (select from pg_roles where rolname = 'hinata_app') \gexec
alter role hinata_app password :'app_password';
-- 一時的な表も作れないようにする（初めの設定では、だれでも作れて、ディスクを使い切れる）
select format('revoke temporary on database %I from public', current_database()) \gexec
SQL
echo "hinata_app を用意しました"
