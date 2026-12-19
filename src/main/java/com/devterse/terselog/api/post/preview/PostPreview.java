package com.devterse.terselog.api.post.preview;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 게시글 목록 미리보기를 만든다. 본문(마크다운 원문)에서 기호를 걷어낸 일반 텍스트의 앞부분이다. 렌더링이 아니라 기호를 걷어내는 근사치다.
 * <p>
 * 미리보기는 글 등록·수정 때 {@code Post}가 한 번 만들어 {@code tb_post.preview}에 저장하고, 목록은 그 컬럼만 읽는다
 * (목록 요청마다 정규식을 돌리지 않게). 생성 규칙을 바꾸면 기존 글의 미리보기는 새 마이그레이션으로 다시 계산해야 한다
 * ({@code db.migration.V8__backfill_post_preview} 참고).
 * <p>
 * 본문은 마크다운 원문으로 저장하고 XSS는 프론트가 렌더링할 때 막는다(markdown-it {@code html: false} → DOMPurify → v-html).
 * 미리보기는 프론트가 일반 텍스트({@code {{ }}})로 출력하므로 여기서 HTML을 거르지 않는다.
 * 원시 HTML 태그는 렌더링에서도 글자 그대로 보이므로 미리보기에서도 지우지 않는다.
 * <p>
 * 입력은 본문 앞부분({@link #SOURCE_LENGTH}자)만 쓰므로, 닫히지 않은 코드 블록·링크도 처리한다.
 */
public final class PostPreview {

    public static final int MAX_LENGTH = 100;   // 미리보기 최대 글자 수(코드 포인트 기준). tb_post.preview VARCHAR(100)
    // 미리보기 계산에 쓰는 본문 앞부분 길이(코드 포인트 수). 마크다운 기호·이미지 주소·코드 블록을 걷어낸 뒤에도
    // MAX_LENGTH가 남도록 여유를 두고, 본문 전체(최대 10,000자)에 정규식을 돌리지 않게 상한을 둔다.
    // 앞부분이 코드 블록·이미지로만 채워져 있으면 미리보기가 MAX_LENGTH보다 짧거나 비어 있을 수 있다
    public static final int SOURCE_LENGTH = MAX_LENGTH * 10;

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    // 코드 블록(``` 또는 ~~~)은 통째로 뺀다. 닫는 줄이 없으면(앞부분만 읽은 경우) 끝까지 뺀다
    private static final Pattern FENCED_CODE = Pattern.compile("(?ms)^[ \\t]*(`{3,}|~{3,}).*?(?:^[ \\t]*\\1[ \\t]*$|\\z)");
    // 구분선(---, ***, ___), setext 제목 밑줄(===), 표 구분 줄(|---|:--:|)
    private static final Pattern RULE_LINE = Pattern.compile("(?m)^[ \\t]*(?:(?:[-*_][ \\t]*){3,}|=+|\\|?[ \\t]*:?-+:?[ \\t]*(?:\\|[ \\t]*:?-+:?[ \\t]*)+\\|?)[ \\t]*$");
    // 줄 앞 기호: 인용(>), 제목(#), 목록(-, *, +, 1.), 할 일([ ], [x])
    private static final Pattern LINE_PREFIX = Pattern.compile(
            "(?m)^[ \\t]*(?:>[ \\t]?)*(?:#{1,6}[ \\t]+|[-*+][ \\t]+(?:\\[[ xX]\\][ \\t]+)?|\\d{1,9}[.)][ \\t]+)?");
    private static final Pattern TABLE_PIPE = Pattern.compile("[ \\t]*\\|[ \\t]*");
    // 이미지: ![alt](url) — 미리보기에 주소를 보이지 않게 통째로 뺀다. 끝이 잘린 이미지도 뺀다
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]\\n]*\\](?:\\([^)\\n]*(?:\\)|$)|\\[[^\\]\\n]*\\])");
    // 링크: [글자](url), [글자][ref] → 글자. 끝이 잘린 링크(앞부분만 읽은 경우)도 글자만 남긴다
    private static final Pattern LINK = Pattern.compile("\\[([^\\]\\n]*)\\](?:\\([^)\\n]*(?:\\)|$)|\\[[^\\]\\n]*\\])");
    // 참조 링크 정의 줄: [ref]: url
    private static final Pattern LINK_DEFINITION = Pattern.compile("(?m)^[ \\t]*\\[[^\\]\\n]+\\]:[ \\t]*\\S.*$");
    // 자동 링크: <https://...> → 주소
    private static final Pattern AUTOLINK = Pattern.compile("<((?:https?|mailto):[^>\\s]+)>");
    private static final Pattern INLINE_CODE = Pattern.compile("(`+)(.+?)\\1");
    // 강조: **x**, __x__, *x*, _x_, ~~x~~. 밑줄은 단어 안(snake_case)에서는 강조가 아니다
    private static final Pattern STRONG = Pattern.compile("(\\*\\*|__)(?=\\S)(.+?)(?<=\\S)\\1");
    private static final Pattern EMPHASIS_STAR = Pattern.compile("\\*(?=\\S)(.+?)(?<=\\S)\\*");
    private static final Pattern EMPHASIS_UNDERSCORE = Pattern.compile("(?<![\\p{L}\\p{N}_])_(?=\\S)(.+?)(?<=\\S)_(?![\\p{L}\\p{N}_])");
    private static final Pattern STRIKETHROUGH = Pattern.compile("~~(?=\\S)(.+?)(?<=\\S)~~");
    // 역슬래시 이스케이프(\*, \#, \[ 등). 다른 규칙이 기호로 보지 않게 먼저 사용자 영역 문자로 숨겼다가 마지막에 기호로 되돌린다
    private static final Pattern ESCAPE = Pattern.compile("\\\\([\\\\`*_{}\\[\\]()#+\\-.!|>~])");
    private static final char ESCAPE_BASE = '\uE000';   // 숨긴 ASCII 기호 = ESCAPE_BASE + 기호 코드(U+E000~U+E07F)
    private static final Pattern HIDDEN_ESCAPE = Pattern.compile("[\uE000-\uE07F]");

    private PostPreview() {
    }

    /**
     * 본문 앞 {@link #SOURCE_LENGTH}자(코드 포인트)에서 마크다운 기호를 걷어내고, 줄바꿈·연속 공백을 한 칸으로 줄여
     * 앞 {@link #MAX_LENGTH}자(코드 포인트)를 돌려준다. 이모지 등 서로게이트 쌍은 반으로 자르지 않는다.
     * 앞부분 자르기는 예전 목록 쿼리의 DB {@code SUBSTRING(content, 1, 1000)}(utf8mb4, 코드 포인트 단위)과 같은 결과다.
     */
    public static String from(String content) {
        String text = WHITESPACE.matcher(toPlainText(headCodePoints(content, SOURCE_LENGTH))).replaceAll(" ").strip();
        return headCodePoints(text, MAX_LENGTH);
    }

    // 앞 maxCodePoints개 코드 포인트까지 자른다(이하이면 그대로)
    private static String headCodePoints(String text, int maxCodePoints) {
        // char 수 >= 코드 포인트 수이므로 char 수가 이하이면 셀 필요가 없다
        if (text.length() <= maxCodePoints || text.codePointCount(0, text.length()) <= maxCodePoints) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, maxCodePoints));
    }

    private static String toPlainText(String markdown) {
        String text = FENCED_CODE.matcher(markdown).replaceAll(" ");
        text = ESCAPE.matcher(text).replaceAll(m -> String.valueOf((char) (ESCAPE_BASE + m.group(1).charAt(0))));
        text = RULE_LINE.matcher(text).replaceAll(" ");
        text = LINK_DEFINITION.matcher(text).replaceAll(" ");
        text = LINE_PREFIX.matcher(text).replaceAll("");
        text = TABLE_PIPE.matcher(text).replaceAll(" ");
        text = IMAGE.matcher(text).replaceAll(" ");
        text = LINK.matcher(text).replaceAll("$1");
        text = AUTOLINK.matcher(text).replaceAll("$1");
        text = INLINE_CODE.matcher(text).replaceAll("$2");
        text = STRONG.matcher(text).replaceAll("$2");
        text = EMPHASIS_STAR.matcher(text).replaceAll("$1");
        text = EMPHASIS_UNDERSCORE.matcher(text).replaceAll("$1");
        text = STRIKETHROUGH.matcher(text).replaceAll("$1");
        return HIDDEN_ESCAPE.matcher(text).replaceAll(m -> Matcher.quoteReplacement(
                String.valueOf((char) (m.group().charAt(0) - ESCAPE_BASE))));
    }
}
