package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import com.example.hinata.TestcontainersConfiguration;
import com.example.hinata.auth.InviteCodeService.NewInviteCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 使い捨ての DB に本当に保存して、表の中身を読んで確かめる。 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InviteCodeServiceTests {

	@Autowired
	private InviteCodeService service;

	@Autowired
	private ObjectProvider<InviteCodeCommand> command;

	@Autowired
	private JdbcClient db;

	@BeforeEach
	void clearCodes() {
		db.sql("delete from invite_codes").update();
	}

	@Test
	void コードは見間違えにくい英数字8文字で毎回変わる() {
		List<String> codes = IntStream.range(0, 50).mapToObj(i -> service.create().code()).toList();

		assertThat(codes).doesNotHaveDuplicates().allMatch(code -> code.matches("[2-9A-HJKMNP-Z]{8}"));
	}

	@Test
	void 元のコードは保存せず元に戻せない形だけを残す() throws Exception {
		String code = service.create().code();

		String row = db.sql("select invite_codes::text from invite_codes").query(String.class).single();
		assertThat(row).doesNotContainIgnoringCase(code);
		byte[] sha256 = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
		assertThat(db.sql("select code_hash from invite_codes").query(String.class).single())
			.isEqualTo(HexFormat.of().formatHex(sha256));
	}

	@Test
	void 期限は作ってからちょうど1時間() {
		OffsetDateTime before = OffsetDateTime.now();
		NewInviteCode created = service.create();
		OffsetDateTime after = OffsetDateTime.now();

		Row row = rows().getFirst();
		assertThat(Duration.between(row.createdAt(), row.expiresAt())).isEqualTo(Duration.ofHours(1));
		// DB は 100 万分の 1 秒までなので、その分のずれは許す
		assertThat(row.createdAt()).isBetween(before.minusNanos(1000), after.plusNanos(1000));
		assertThat(Duration.between(created.expiresAt(), row.expiresAt()).abs()).isLessThan(Duration.ofNanos(1001));
	}

	@Test
	void 新しいコードを作ると前のコードはその時から使えない() {
		service.create();
		service.create();
		service.create();

		List<Row> rows = rows();
		assertThat(rows).hasSize(3);
		assertThat(rows.get(0).expiresAt()).isEqualTo(rows.get(1).createdAt());
		assertThat(rows.get(1).expiresAt()).isEqualTo(rows.get(2).createdAt());
		assertThat(rows.get(2).expiresAt()).isAfter(OffsetDateTime.now().plusMinutes(59));
	}

	@Test
	void 同時に作っても使えるコードは1つだけ() throws Exception {
		int people = 8;
		CyclicBarrier start = new CyclicBarrier(people);
		try (ExecutorService threads = Executors.newFixedThreadPool(people)) {
			List<Future<NewInviteCode>> results = IntStream.range(0, people).mapToObj(i -> threads.submit(() -> {
				start.await();
				return service.create();
			})).toList();
			for (Future<NewInviteCode> result : results) {
				result.get();
			}
		}

		OffsetDateTime now = OffsetDateTime.now();
		assertThat(rows()).noneMatch(row -> row.expiresAt().isBefore(row.createdAt()));
		assertThat(rows()).hasSize(people).filteredOn(row -> row.expiresAt().isAfter(now)).hasSize(1);
	}

	@Test
	void もう切れているコードの期限は書き換えない() {
		db.sql("""
				insert into invite_codes (code_hash, created_at, expires_at)
				values ('old', now() - interval '3 hours', now() - interval '2 hours')
				""").update();
		OffsetDateTime expiredAt = rows().getFirst().expiresAt();

		service.create();

		assertThat(rows().getFirst().expiresAt()).isEqualTo(expiredAt);
	}

	@Test
	void 新しいコードの保存に失敗したら前のコードはそのまま使える() {
		service.create();
		// 前のコードを止めることはできて、新しいコードの保存だけが失敗する状態を作る
		db.sql("""
				alter table invite_codes add constraint only_for_test
				check (expires_at < created_at + interval '30 minutes') not valid
				""").update();
		try {
			assertThatThrownBy(service::create).isInstanceOf(DataIntegrityViolationException.class);
		}
		finally {
			db.sql("alter table invite_codes drop constraint only_for_test").update();
		}

		assertThat(rows()).singleElement()
			.satisfies(row -> assertThat(row.expiresAt()).isAfter(OffsetDateTime.now().plusMinutes(59)));
	}

	@Test
	void 文字にした時に元のコードが出ない() {
		NewInviteCode created = service.create();

		assertThat(created.toString()).doesNotContain(created.code());
	}

	@Test
	void 普段の起動ではコマンドは動かない() {
		assertThat(command.getIfAvailable()).isNull();
	}

	private List<Row> rows() {
		return db.sql("select created_at, expires_at from invite_codes order by id").query(Row.class).list();
	}

	record Row(OffsetDateTime createdAt, OffsetDateTime expiresAt) {
	}

}
