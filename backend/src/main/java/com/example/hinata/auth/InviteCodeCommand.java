package com.example.hinata.auth;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import com.example.hinata.auth.InviteCodeService.NewInviteCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 招待コードを作るコマンド。invite-code を指定して起動した時だけ動き、コードを 1 回だけ画面に出して終わる。
 * 普段の起動では動かない。設定は application-invite-code.properties。
 */
@Component
@Profile("invite-code")
public class InviteCodeCommand {

	private static final Logger log = LoggerFactory.getLogger(InviteCodeCommand.class);

	private static final DateTimeFormatter JAPAN_TIME = DateTimeFormatter.ofPattern("M月d日 HH:mm")
		.withZone(ZoneId.of("Asia/Tokyo"));

	private final InviteCodeService service;

	public InviteCodeCommand(InviteCodeService service) {
		this.service = service;
	}

	@EventListener
	void run(ApplicationReadyEvent event) {
		NewInviteCode created = service.create();
		log.atInfo().addKeyValue("event", "invite_code_created").log("招待コードを作った");
		// ログに残さないように、画面にだけ直接出す。文字の形は、画面に出るログと同じ UTF-8 にそろえる
		PrintStream screen = new PrintStream(System.out, true, StandardCharsets.UTF_8);
		screen.println();
		screen.println("招待コード: " + created.code());
		screen.println(JAPAN_TIME.format(created.expiresAt()) + " に使えなくなります。前のコードは、もう使えません。");
		screen.println("この画面にしか出ません。先生に渡したら、画面を閉じてください。");
		screen.println();
		event.getApplicationContext().close();
	}

}
