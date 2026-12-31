-- 保存した投稿（ピン止め）の表。保存している間だけ行がある。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table pins (
	-- 投稿や利用者を消した時は、保存も消す
	user_id bigint not null references users (id) on delete cascade,
	post_id bigint not null references posts (id) on delete cascade,
	created_at timestamptz not null default now(),
	-- 1 人が、1 つの投稿に 1 回。その人の分を、投稿の番号の順に読むのにも使う
	primary key (user_id, post_id)
);

-- 投稿を消した時に、その投稿の保存を探すため
create index pins_post_id on pins (post_id);
