package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;

/** API が使う DB の利用者は、行の読み書きだけができ、表や利用者を変えられない。 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AppUserPermissionTests {

	/** 権限が足りない時の、PostgreSQL の番号。 */
	private static final String NO_PERMISSION = "42501";

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcClient ownerDb;

	/** API と同じつなぎ方。 */
	private JdbcClient app;

	@BeforeEach
	void connectAsApp() {
		this.app = JdbcClient.create(this.dataSource);
	}

	@Test
	void APIは専用の利用者でつなぎ強い権限を持たない() {
		assertThat(this.app.sql("select current_user").query(String.class).single()).isEqualTo("hinata_app");
		assertThat(this.app.sql("""
				select rolsuper or rolcreaterole or rolcreatedb or rolreplication or rolbypassrls
				from pg_roles where rolname = current_user
				""").query(Boolean.class).single()).isFalse();
		assertThat(this.app.sql("select count(*) from pg_auth_members where member = current_user::regrole")
			.query(Integer.class)
			.single()).isZero();
	}

	@Test
	void アプリの表は全部読み書きできるが持ち主ではない() {
		List<String> tables = this.app.sql("""
				select tablename from pg_tables where schemaname = 'public' and tablename <> 'flyway_schema_history'
				""").query(String.class).list();
		assertThat(tables).contains("users", "posts", "announcements");

		for (String table : tables) {
			for (String action : List.of("select", "insert", "update", "delete")) {
				assertThat(allowed(table, action)).as(table + " の " + action).isTrue();
			}
			for (String action : List.of("truncate", "references", "trigger")) {
				assertThat(allowed(table, action)).as(table + " の " + action).isFalse();
			}
		}
		assertThat(this.app.sql("select count(*) from pg_tables where tableowner = current_user")
			.query(Integer.class)
			.single()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "create table test_new (id int)", "create temporary table test_new (id int)",
			"drop table posts", "alter table users add column test int",
			"truncate posts cascade", "create role test_role", "select * from flyway_schema_history",
			"delete from flyway_schema_history" })
	void 表や利用者や表の記録には手を出せない(String sql) {
		assertThatThrownBy(() -> this.app.sql(sql).update()).rootCause()
			.isInstanceOfSatisfying(SQLException.class, (ex) -> assertThat(ex.getSQLState()).isEqualTo(NO_PERMISSION));
	}

	/** API の起動と、招待コードを作る命令が重なった時。 */
	@Test
	void 権限を渡す処理が同時に動いても失敗しない() throws Exception {
		String grants = new ClassPathResource("db/migration/afterMigrate.sql").getContentAsString(StandardCharsets.UTF_8);
		Callable<Void> repeat = () -> {
			for (int i = 0; i < 50; i++) {
				this.ownerDb.sql(grants).update();
			}
			return null;
		};
		try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
			for (Future<Void> result : threads.invokeAll(List.of(repeat, repeat))) {
				result.get();
			}
		}
	}

	private boolean allowed(String table, String action) {
		return this.app.sql("select has_table_privilege(current_user, 'public.' || quote_ident(?), ?)")
			.params(table, action)
			.query(Boolean.class)
			.single();
	}

}
