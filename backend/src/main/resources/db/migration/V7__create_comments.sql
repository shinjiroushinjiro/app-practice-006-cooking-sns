-- 投稿に書いたコメントの表。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table comments (
	id bigint generated always as identity primary key,
	-- 投稿や利用者を消した時は、コメントも消す
	post_id bigint not null references posts (id) on delete cascade,
	user_id bigint not null references users (id) on delete cascade,
	body text not null,
	created_at timestamptz not null default now()
);

-- 1 つの投稿のコメントを、古い順に読むため
create index comments_post_id on comments (post_id, id);
-- 利用者を消した時に、その人のコメントを探すため
create index comments_user_id on comments (user_id);
