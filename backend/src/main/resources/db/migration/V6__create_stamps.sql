-- 投稿に押したスタンプの表。押している間だけ行がある。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table stamps (
	-- 投稿や利用者を消した時は、スタンプも消す
	post_id bigint not null references posts (id) on delete cascade,
	user_id bigint not null references users (id) on delete cascade,
	-- 応援・いいね・おいしそう
	kind text not null check (kind in ('cheer', 'like', 'yummy')),
	-- 1 人が、1 つの投稿に、各 1 回
	primary key (post_id, user_id, kind)
);
