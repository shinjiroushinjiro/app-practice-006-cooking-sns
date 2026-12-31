package com.example.hinata.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.example.hinata.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * API を足した時に、要件定義書の「API の一覧」への書き忘れを見つける。
 * 一覧には、これから作る物も載っているので、「一覧にあるのに、まだ無い」は失敗にしない。
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ApiListTests {

	private static final Path REQUIREMENTS = Path.of("..", "docs", "requirements.md");

	private static final String HEADING = "### API の一覧";

	/** 表の 1 列目。「?」より後ろ（検索の条件など）は比べない */
	private static final Pattern ROW = Pattern.compile("^\\| `([A-Z]+ /[^?`]*)[^`]*` \\|");

	@Autowired
	private RequestMappingHandlerMapping mapping;

	@Test
	void 作ったAPIは全部_要件定義書の一覧に載っている() throws IOException {
		List<String> made = madeApis();
		List<String> listed = listedApis();

		// どちらかを読めていないと、比べたことにならない
		assertThat(made).as("アプリにある API").contains("POST /api/auth/login");
		assertThat(listed).as("要件定義書の「%s」の表", HEADING).isNotEmpty();

		assertThat(made.stream().filter(api -> !listed.contains(api)))
			.as("docs/requirements.md の「%s」に無い API（表に行を足す）", HEADING)
			.isEmpty();
	}

	private List<String> madeApis() {
		return mapping.getHandlerMethods()
			.entrySet()
			.stream()
			// Spring が持つ失敗の窓口（/error）は除く
			.filter(entry -> entry.getValue().getBeanType().getName().startsWith("com.example.hinata."))
			.flatMap(entry -> names(entry.getKey()))
			.sorted()
			.toList();
	}

	private static Stream<String> names(RequestMappingInfo info) {
		Set<String> paths = info.getPatternValues();
		var methods = info.getMethodsCondition().getMethods();
		if (methods.isEmpty()) {
			// GET や POST を決めていない窓口は、一覧に書けない形なので、見逃さずに失敗させる
			return paths.stream().map(path -> "（方法の指定なし） " + path);
		}
		return methods.stream().flatMap(method -> paths.stream().map(path -> method + " " + path));
	}

	private static List<String> listedApis() throws IOException {
		return Files.readAllLines(REQUIREMENTS)
			.stream()
			.dropWhile(line -> !line.equals(HEADING))
			.skip(1)
			.takeWhile(line -> !line.startsWith("#"))
			.map(ROW::matcher)
			.filter(Matcher::find)
			.map(row -> row.group(1))
			.toList();
	}

}
