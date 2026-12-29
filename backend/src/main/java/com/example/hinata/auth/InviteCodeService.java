package com.example.hinata.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 招待コードを作る役と、使えるかを確かめる役。使えるコードは、いつも一番新しい 1 つだけ。
 * 元のコードは、作った時に 1 回返すだけで、どこにも保存しない。
 */
@Service
public class InviteCodeService {

	/** 見間違えやすい 0 と O、1 と I と L は使わない。 */
	private static final String LETTERS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

	private static final int LENGTH = 8;

	private static final Duration VALID_FOR = Duration.ofHours(1);

	private final SecureRandom random = new SecureRandom();

	private final InviteCodeMapper mapper;

	public InviteCodeService(InviteCodeMapper mapper) {
		this.mapper = mapper;
	}

	/** 前のコードを止めて、新しいコードを作る。途中で失敗したら、前のコードはそのまま使える。 */
	@Transactional
	public NewInviteCode create() {
		String code = randomCode();
		// 同時に作っても、使えるコードが 2 つ残らないようにする。時刻は、順番が来てから読む
		mapper.lock();
		OffsetDateTime now = OffsetDateTime.now();
		OffsetDateTime expiresAt = now.plus(VALID_FOR);
		mapper.expireAll(now);
		mapper.insert(hash(code), now, expiresAt);
		return new NewInviteCode(code, expiresAt);
	}

	/** 今、登録に使えるコードか。小文字で打たれた物も、大文字に直して比べる。 */
	public boolean isUsable(String code) {
		return mapper.existsUsable(hash(code.toUpperCase(Locale.ROOT)), OffsetDateTime.now());
	}

	private String randomCode() {
		StringBuilder code = new StringBuilder();
		for (int i = 0; i < LENGTH; i++) {
			code.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
		}
		return code.toString();
	}

	/** 元に戻せない形にする。同じコードからは、いつも同じ文字ができるので、後で比べられる。 */
	private String hash(String code) {
		try {
			MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(sha256.digest(code.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** 作ったばかりのコード。うっかり記録に書いても元のコードが出ないように、文字にした時は隠す。 */
	public record NewInviteCode(String code, OffsetDateTime expiresAt) {

		@Override
		public String toString() {
			return "NewInviteCode[code=(隠した), expiresAt=" + expiresAt + "]";
		}

	}

}
