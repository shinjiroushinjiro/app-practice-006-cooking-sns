-- refresh token の記録。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table refresh_tokens (
	id bigint generated always as identity primary key,
	-- 利用者を消した時は、その人の記録も消す
	user_id bigint not null references users (id) on delete cascade,
	-- token はそのまま保存せず、hash にする
	token_hash text not null unique,
	expires_at timestamptz not null,
	-- 無効にした時刻。空なら使える
	revoked_at timestamptz
);

create index refresh_tokens_user_id on refresh_tokens (user_id);
