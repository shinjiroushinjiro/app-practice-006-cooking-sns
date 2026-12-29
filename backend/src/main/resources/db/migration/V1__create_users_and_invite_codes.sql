-- 利用者と招待コードの表。項目の意味は、要件定義書の 10 章の ER 図
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

create table users (
	id bigint generated always as identity primary key,
	login_id text not null unique,
	-- 元に戻せない形にしたパスワード
	password_hash text not null,
	name text not null,
	-- 一言は空でもよい
	bio text not null default '',
	-- 空なら、全員同じ絵を出す
	icon_path text,
	is_teacher boolean not null default false,
	is_suspended boolean not null default false,
	-- 続けてパスワードを間違えた回数と、いつまでログインを断るか
	failed_count integer not null default 0,
	locked_until timestamptz,
	created_at timestamptz not null default now()
);

create table invite_codes (
	id bigint generated always as identity primary key,
	-- 元に戻せない形にした招待コード
	code_hash text not null unique,
	created_at timestamptz not null,
	-- この時刻ちょうどから使えない
	expires_at timestamptz not null
);
