package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.example.hinata.BackendApplication;
import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;

/** 本物と同じように、コマンドとして起動して確かめる（DB だけは使い捨て）。 */
@ExtendWith(OutputCaptureExtension.class)
class InviteCodeCommandTests {

	@Test
	void コードを画面に1回だけ出して終わりログには残さない(CapturedOutput output) throws Exception {
		Path logFile = Path.of(System.getProperty("logging.file.name"));
		int linesBefore = Files.exists(logFile) ? Files.readAllLines(logFile).size() : 0;

		ConfigurableApplicationContext context = SpringApplication.from(BackendApplication::main)
			.with(TestcontainersConfiguration.class)
			.run("--spring.profiles.active=invite-code")
			.getApplicationContext();

		Matcher shown = Pattern.compile("招待コード: ([2-9A-HJKMNP-Z]{8})\\R").matcher(output.getOut());
		assertThat(shown.find()).isTrue();
		String code = shown.group(1);
		assertThat(output.getAll()).containsOnlyOnce(code);
		assertThat(output.getOut()).containsPattern("\\d+月\\d+日 \\d{2}:\\d{2} に使えなくなります");
		// 用が済んだら終わり、呼び出しも受け付けない
		assertThat(context.isActive()).isFalse();
		assertThat(context.getEnvironment().getProperty("local.server.port")).isIn(null, "-1");

		List<String> newLines = Files.readAllLines(logFile).stream().skip(linesBefore).toList();
		assertThat(newLines).filteredOn(line -> line.contains("\"invite_code_created\"")).hasSize(1);
		assertThat(newLines).noneMatch(line -> line.contains(code));
	}

}
