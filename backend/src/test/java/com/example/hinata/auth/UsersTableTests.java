package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

/** 利用者の表の決まり。入れた行は、テストごとに元に戻す。 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class UsersTableTests {

	@Autowired
	private JdbcClient db;

	@Test
	void 登録したばかりの人は先生でも停止中でもなく間違いは0回() {
		addUser("hana");

		Map<String, Object> user = db.sql("select * from users").query().singleRow();
		assertThat(user).containsEntry("is_teacher", false)
			.containsEntry("is_suspended", false)
			.containsEntry("failed_count", 0)
			.containsEntry("locked_until", null)
			.containsEntry("bio", "")
			.containsEntry("icon_path", null);
		assertThat(user.get("created_at")).isNotNull();
	}

	@Test
	void 同じログインIDは2人に使えない() {
		addUser("hana");

		assertThatThrownBy(() -> addUser("hana")).isInstanceOf(DuplicateKeyException.class);
	}

	private void addUser(String loginId) {
		db.sql("insert into users (login_id, password_hash, name) values (?, 'dummy', 'はな（架空）')").param(loginId).update();
	}

}
