-- Flyway が、表の手順書を全部確かめた後に、毎回動かす。新しい表を足した時も、権限を書き忘れない
-- API の利用者（hinata_app）に渡すのは、行の読む・書く・直す・消すだけ。利用者は backend/db/create-app-user.sh で作る
do $$
begin
	-- API の起動と招待コードの命令が重なると、権限の書き換えがぶつかって失敗するので、1 つずつ順番に動かす
	-- 番号は、ほかのロックと区別できれば何でもよい（ここでは Issue の番号）
	perform pg_advisory_xact_lock(150);
	grant usage on schema public to hinata_app;
	grant select, insert, update, delete on all tables in schema public to hinata_app;
	-- 表の記録は、API から見えないままにする
	revoke all on flyway_schema_history from hinata_app;
end
$$;
