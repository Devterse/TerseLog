package com.devterse.terselog.api.post.dto.response;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 게시글 본문(마크다운 원문)에서 목록 미리보기용 일반 텍스트를 뽑는다. 렌더링이 아니라 기호를 걷어내는 근사치다.
 * <p>
 * 본문은 마크다운 원문으로 저장하고 XSS는 프론트가 렌더링할 때 막는다(markdown-it {@code html: false} → DOMPurify → v-html).
 * 미리보기는 프론트가 일반 텍스트({@code {{ }}})로 출력하므로 여기서 HTML을 거르지 않는다.
 * 원시 HTML 태그는 렌더링에서도 글자 그대로 보이므로 미리보기에서도 지우지 않는다.
 * <p>
 * 입력은 DB에서 자른 앞부분일 수 있어, 닫히지 않은 코드 블록·링크도 처리한다.
 */
final class MarkdownPlainText {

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

    private MarkdownPlainText() {
    }

    static String toPlainText(String markdown) {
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
