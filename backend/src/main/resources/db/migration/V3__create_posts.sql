-- 投稿の表。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table posts (
	id bigint generated always as identity primary key,
	-- 利用者を消した時は、その人の投稿も消す
	user_id bigint not null references users (id) on delete cascade,
	dish_name text not null,
	body text not null,
	created_at timestamptz not null default now()
);

create index posts_user_id on posts (user_id);
