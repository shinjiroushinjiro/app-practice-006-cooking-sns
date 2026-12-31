package com.example.hinata.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * アプリにある API を自動で取り出し、異常な入力を送って、サーバーが失敗（500 番台）しないことを確かめる。
 * 後から足した API も、ここに書き足さなくても試される。
 * 文字数などの欄ごとの決まりは分からないので、機能ごとのテストで確かめる。
 */
@Import(AbnormalInputTests.FragileController.class)
class AbnormalInputTests extends PostApiTestSupport {

	/** 住所・検索の条件・フォームに入れる値。順に、桁あふれ、負、0、小数、文字、空、NUL、見えない文字、SQL 風、長い、極端な日付。 */
	private static final List<String> TEXTS = List.of("9223372036854775808", "-1", "0", "1.5", "abc", "", "a\u0000b",
			"\u200B", "' or 1=1 --", "あ".repeat(1000), "+999999999-01-01");

	/** JSON の欄に入れる値（JSON の書き方のまま）。D83C は、絵文字の半分だけの壊れた文字。 */
	private static final List<String> JSON_VALUES = List.of("null", "\"\"", "123", "9223372036854775808", "-1", "true",
			"[]", "{\"a\":\"b\"}", "\"a\\u0000b\"", "\"\\u200B\"", "\"\\ud83c\"", "\"' or 1=1 --\"",
			"\"" + "a".repeat(1000) + "\"", "\"+999999999-01-01\"");

	private static final List<String> BROKEN_BODIES = List.of("", "null", "[]", "{", "{}", "\"a\"", "1", "\u0000");

	/** ほかの欄に入れる、断られにくい値。試す欄まで確かめが進むようにする。 */
	private static final String FILLER = "abc12345";

	@Autowired
	private RequestMappingHandlerMapping mapping;

	/** 1 つの API。 */
	private record Api(RequestMethod method, String path, boolean multipart, HandlerMethod handler) {
	}

	/** 送る物 1 つ。type が null なら本文なし。 */
	private record Attempt(String path, String type, byte[] body, String note) {
	}

	@Test
	void どのAPIも異常な入力でサーバーが失敗しない() throws Exception {
		List<Api> apis = apis(type -> type != FragileController.class);
		assertThat(apis).extracting(Api::path).contains("/api/auth/login", "/api/posts", "/api/images/{id}");
		// 欄の名前を取り出せていないと、試したことにならない
		assertThat(apis.stream().flatMap(api -> attempts(api).stream()).map(Attempt::note))
			.contains("before=「-1」", "loginId=「-1」", "inviteCode=「-1」", "dishName=「-1」", "body=「-1」");

		List<String> failed = new ArrayList<>();
		for (Api api : apis) {
			failed.addAll(failuresOf(api));
		}

		assertThat(failed).as("500 番台になった入力").isEmpty();
	}

	/** 上のテストが、住所・検索の条件・JSON・フォームのどこの失敗も見つけられること。 */
	@Test
	void わざと失敗する窓口は4つとも見つけられる() throws Exception {
		List<Api> apis = apis(type -> type == FragileController.class);
		assertThat(apis).hasSize(4);

		for (Api api : apis) {
			assertThat(failuresOf(api)).as(api.path()).isNotEmpty();
		}
	}

	private List<Api> apis(Predicate<Class<?>> wanted) {
		return mapping.getHandlerMethods()
			.entrySet()
			.stream()
			// Spring が持つ失敗の窓口（/error）は除く
			.filter(entry -> entry.getValue().getBeanType().getName().startsWith("com.example.hinata."))
			.filter(entry -> wanted.test(entry.getValue().getBeanType()))
			.flatMap(entry -> {
				var info = entry.getKey();
				boolean multipart = info.getConsumesCondition()
					.getConsumableMediaTypes()
					.contains(MediaType.MULTIPART_FORM_DATA);
				// 方法を決めていない窓口は、GET と POST で試す
				var methods = info.getMethodsCondition().getMethods().isEmpty()
						? List.of(RequestMethod.GET, RequestMethod.POST) : info.getMethodsCondition().getMethods();
				return methods.stream()
					.flatMap(method -> info.getPatternValues()
						.stream()
						.map(path -> new Api(method, path, multipart, entry.getValue())));
			})
			.toList();
	}

	private List<String> failuresOf(Api api) throws Exception {
		List<String> failed = new ArrayList<>();
		for (Attempt attempt : attempts(api)) {
			HttpRequest.Builder request = HttpRequest.newBuilder(uri(attempt.path()))
				.method(api.method().name(), (attempt.type() == null) ? BodyPublishers.noBody()
						: BodyPublishers.ofByteArray(attempt.body()));
			if (attempt.type() != null) {
				request.header("Content-Type", attempt.type());
			}
			int status = send(request, bearer(hana)).statusCode();
			String name = api.method() + " " + api.path() + " " + attempt.note();
			if (status >= 500) {
				failed.add(status + " " + name);
			}
			// ログインで断られていると、入力を試したことにならない（ログインの窓口の 401 は、ID の間違い）
			if (!api.path().startsWith("/api/auth/")) {
				assertThat(status).as(name).isNotEqualTo(401);
			}
		}
		return failed;
	}

	private static List<Attempt> attempts(Api api) {
		List<Attempt> attempts = new ArrayList<>();
		String path = api.path().replaceAll("\\{[^}]+}", "1");
		if (api.path().contains("{")) {
			for (String text : TEXTS) {
				String changed = Stream.of(api.path().split("/"))
					.map(part -> part.startsWith("{") ? encode(text) : part)
					.collect(Collectors.joining("/"));
				attempts.add(new Attempt(changed, null, null, "住所=" + show(text)));
			}
		}
		for (String name : names(api, RequestParam.class)) {
			for (String text : TEXTS) {
				attempts.add(new Attempt(path + "?" + name + "=" + encode(text), null, null, name + "=" + show(text)));
			}
		}
		if (api.method() == RequestMethod.GET) {
			return attempts;
		}
		for (String type : List.of("application/json", "text/plain", "application/x-www-form-urlencoded",
				"multipart/form-data", Form.CONTENT_TYPE)) {
			for (String body : BROKEN_BODIES) {
				attempts.add(new Attempt(path, type, body.getBytes(StandardCharsets.UTF_8), type + " 本文=" + show(body)));
			}
		}
		List<String> jsonNames = names(api, RequestBody.class);
		for (String name : jsonNames) {
			for (String value : JSON_VALUES) {
				attempts.add(new Attempt(path, "application/json", json(jsonNames, name, value),
						name + "=" + show(value)));
			}
		}
		if (api.multipart()) {
			List<String> formNames = names(api, ModelAttribute.class);
			for (String name : formNames) {
				for (String text : TEXTS) {
					Form form = new Form().photo(PHOTO);
					formNames.forEach(each -> form.text(each, each.equals(name) ? text : FILLER));
					attempts.add(new Attempt(path, Form.CONTENT_TYPE, form.finished(), name + "=" + show(text)));
				}
			}
		}
		return attempts;
	}

	/** その印が付いた引数の、欄の名前。まとめて受け取る形（record）なら、中の欄の名前。 */
	private static List<String> names(Api api, Class<? extends java.lang.annotation.Annotation> mark) {
		List<String> names = new ArrayList<>();
		for (MethodParameter parameter : api.handler().getMethodParameters()) {
			if (!parameter.hasParameterAnnotation(mark)) {
				continue;
			}
			if (parameter.getParameterType().isRecord()) {
				Arrays.stream(parameter.getParameterType().getRecordComponents())
					.forEach(component -> names.add(component.getName()));
			}
			else {
				RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
				parameter.initParameterNameDiscovery(new DefaultParameterNameDiscoverer());
				names.add((param != null && !param.name().isEmpty()) ? param.name() : parameter.getParameterName());
			}
		}
		return names;
	}

	private static byte[] json(List<String> names, String target, String value) {
		Map<String, String> fields = new LinkedHashMap<>();
		names.forEach(name -> fields.put(name, name.equals(target) ? value : "\"" + FILLER + "\""));
		return fields.entrySet()
			.stream()
			.map(field -> "\"" + field.getKey() + "\":" + field.getValue())
			.collect(Collectors.joining(",", "{", "}"))
			.getBytes(StandardCharsets.UTF_8);
	}

	private static String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
	}

	/** 失敗の一覧で読めるように、長い物は縮め、見えない文字は番号にする。 */
	private static String show(String text) {
		String shown = text.replace("\u0000", "(NUL)").replace("\u200B", "(U+200B)");
		return (shown.length() > 40) ? shown.substring(0, 10) + "…（" + shown.length() + " 文字）" : "「" + shown + "」";
	}

	/** 入力を確かめずに使い、500 になる窓口。このテストの中だけにある。 */
	@RestController
	static class FragileController {

		@GetMapping("/api/fragile-test/path/{id}")
		long path(@PathVariable String id) {
			return Long.parseLong(id);
		}

		@GetMapping("/api/fragile-test/query")
		long query(@RequestParam(required = false) String number) {
			return Long.parseLong(number);
		}

		@PostMapping("/api/fragile-test/json")
		int json(@RequestBody Input input) {
			return refuseNul(input);
		}

		@PostMapping(path = "/api/fragile-test/form", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
		int form(@ModelAttribute Input input) {
			return refuseNul(input);
		}

		/** 2 つ目の欄に NUL がある時だけ失敗する（ほかの欄が正しい時にしか見つからない形）。 */
		private static int refuseNul(Input input) {
			if (FILLER.equals(input.first()) && input.second() != null && input.second().contains("\u0000")) {
				throw new IllegalStateException();
			}
			return 0;
		}

		record Input(String first, String second) {
		}

	}

}
