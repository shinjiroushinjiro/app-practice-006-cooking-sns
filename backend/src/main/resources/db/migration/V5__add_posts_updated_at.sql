-- 投稿を直した日時。一度も直していない投稿は空のまま。画面には出さない
-- 一度動かしたら、このファイルは直さない。変える時は、新しい番号のファイルを足す

alter table posts add column updated_at timestamptz;
