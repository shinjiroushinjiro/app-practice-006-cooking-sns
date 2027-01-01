-- 投稿を見た人の表。1 人が 1 つの投稿に 1 行だけ。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table post_views (
	-- 投稿や利用者を消した時は、見た記録も消す
	post_id bigint not null references posts (id) on delete cascade,
	user_id bigint not null references users (id) on delete cascade,
	-- いつ見たかは使わないので、残さない
	primary key (post_id, user_id)
);
