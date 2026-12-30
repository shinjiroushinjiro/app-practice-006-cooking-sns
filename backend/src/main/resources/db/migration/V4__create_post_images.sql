-- 投稿の写真の表。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table post_images (
	id bigint generated always as identity primary key,
	-- 投稿を消した時は、写真の行も消す（ファイルは、消す機能を作る時にアプリが消す）
	post_id bigint not null references posts (id) on delete cascade,
	-- 保存先のフォルダーの中のファイル名（サーバーが決める）
	path text not null,
	position int not null check (position between 1 and 4),
	unique (post_id, position)
);
