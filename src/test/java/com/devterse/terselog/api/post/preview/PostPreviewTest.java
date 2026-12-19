package com.devterse.terselog.api.post.preview;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 미리보기(PostPreview.from)가 마크다운 기호를 걷어낸 일반 텍스트인지 확인한다. */
class PostPreviewTest {

    private static String preview(String markdown) {
        return PostPreview.from(markdown);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "'# 제목'                       | 제목",
            "'###### 작은 제목'               | 작은 제목",
            "'> 인용문'                      | 인용문",
            "'> > 중첩 인용'                  | 중첩 인용",
            "'- 항목'                        | 항목",
            "'* 항목'                        | 항목",
            "'1. 첫째'                       | 첫째",
            "'- [x] 완료한 일'                | 완료한 일",
            "'**굵게** 와 __굵게__'            | 굵게 와 굵게",
            "'*기울임* 과 _기울임_'            | 기울임 과 기울임",
            "'~~취소선~~'                     | 취소선",
            "'`code` 사용'                   | code 사용",
            "'[링크 글자](https://a.com) 끝'   | 링크 글자 끝",
            "'[참조][ref] 끝'                 | 참조 끝",
            "'<https://a.com> 주소'           | https://a.com 주소",
            "'앞 ![설명](https://api.x.com/images/a.png) 뒤' | 앞 뒤",
            "'\\*별표\\* 그대로'               | *별표* 그대로",
            "'snake_case_name 유지'           | snake_case_name 유지",
            "'2 * 3 * 4 계산'                 | 2 * 3 * 4 계산",
    })
    @DisplayName("줄 앞·글자 사이 마크다운 기호를 걷어낸다")
    void stripsMarkdown(String markdown, String expected) {
        assertThat(preview(markdown)).isEqualTo(expected);
    }

    @Test
    @DisplayName("코드 블록은 통째로 빼고, 닫히지 않은 코드 블록(앞부분만 읽은 경우)은 끝까지 뺀다")
    void removesFencedCode() {
        assertThat(preview("소개\n```java\nint a = 1;\n```\n다음 문단")).isEqualTo("소개 다음 문단");
        assertThat(preview("소개\n~~~\ncode\n~~~\n끝")).isEqualTo("소개 끝");
        assertThat(preview("소개\n```java\nint a = 1; // 잘린 앞부분")).isEqualTo("소개");
    }

    @Test
    @DisplayName("구분선·setext 밑줄·표 구분 줄을 빼고 표 칸은 공백으로 나눈다")
    void removesRulesAndTables() {
        assertThat(preview("위\n\n---\n\n아래")).isEqualTo("위 아래");
        assertThat(preview("제목\n===\n본문")).isEqualTo("제목 본문");
        assertThat(preview("| 이름 | 값 |\n|:---|---:|\n| a | 1 |")).isEqualTo("이름 값 a 1");
    }

    @Test
    @DisplayName("끝이 잘린 이미지·링크(앞부분만 읽은 경우)에서 주소를 남기지 않는다")
    void handlesTruncatedLinks() {
        assertThat(preview("글 ![사진](https://api.example.com/ima")).isEqualTo("글");
        assertThat(preview("글 [문서](https://docs.exa")).isEqualTo("글 문서");
    }

    @Test
    @DisplayName("참조 링크 정의 줄은 뺀다")
    void removesLinkDefinitions() {
        assertThat(preview("본문 [a][1]\n\n[1]: https://a.com")).isEqualTo("본문 a");
    }

    @Test
    @DisplayName("원시 HTML은 렌더링(html: false)처럼 글자 그대로 둔다(미리보기는 일반 텍스트로 출력)")
    void keepsRawHtmlAsText() {
        assertThat(preview("<script>alert(1)</script> 글")).isEqualTo("<script>alert(1)</script> 글");
    }

    @Test
    @DisplayName("본문이 이미지·코드 블록뿐이면 미리보기는 빈 문자열이다")
    void onlyImagesAndCode() {
        assertThat(preview("![a](https://x.com/a.png)\n```\ncode\n```")).isEmpty();
    }

    @Test
    @DisplayName("결과는 100자(코드 포인트) 이하이고 경계의 이모지는 반으로 잘리지 않는다")
    void limitsToMaxLengthByCodePoint() {
        String result = preview("a".repeat(99) + "😀😀");

        assertThat(result).isEqualTo("a".repeat(99) + "😀");
        assertThat(result.codePointCount(0, result.length())).isEqualTo(PostPreview.MAX_LENGTH);
    }

    @Test
    @DisplayName("본문 앞 1,000자(코드 포인트)만 읽는다: 경계의 이모지는 포함되고 그 뒤는 무시한다")
    void readsOnlyFirstSourceLength() {
        String content = "가".repeat(PostPreview.SOURCE_LENGTH - 1) + "😀" + "나";
        // 코드 블록이 앞부분 안에서 열리면 끝까지 빼므로, 경계 뒤의 글이 결과에 섞이지 않는지 공백으로 확인한다
        assertThat(preview(" ".repeat(PostPreview.SOURCE_LENGTH) + "뒤")).isEmpty();
        assertThat(preview(content)).isEqualTo("가".repeat(PostPreview.MAX_LENGTH));
        assertThat(preview(" ".repeat(PostPreview.SOURCE_LENGTH - 1) + "😀뒤")).isEqualTo("😀");
    }

    @Test
    @DisplayName("코드 블록으로 시작하는 본문은 코드 뒤 글을 미리보기로 쓰고, 코드뿐이면 빈 문자열이다")
    void startsWithCodeBlock() {
        assertThat(preview("```\ncode\n```\n설명")).isEqualTo("설명");
        assertThat(preview("```\ncode")).isEmpty();
    }
}
