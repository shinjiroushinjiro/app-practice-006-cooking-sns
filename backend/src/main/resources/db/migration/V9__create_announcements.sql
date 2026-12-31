-- お知らせの表。書けるのは先生だけ。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table announcements (
	-- 小さい順が、書いた順
	id bigint generated always as identity primary key,
	user_id bigint not null references users (id) on delete cascade,
	body text not null,
	-- 日本の日付で、この日の終わりまで上に固定する。固定しない時は空
	pinned_until date,
	created_at timestamptz not null default now()
);

-- 固定中の物を探すため（固定した物だけを入れる）
create index announcements_pinned_until on announcements (pinned_until) where pinned_until is not null;
