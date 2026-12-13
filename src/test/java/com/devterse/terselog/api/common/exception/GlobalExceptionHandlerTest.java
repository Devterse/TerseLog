package com.devterse.terselog.api.common.exception;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.orm.jpa.JpaSystemException;
import java.sql.SQLException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    static class Body {
        @NotBlank(message = "이름은 필수입니다")
        public String name;
    }

    public static class Query {
        private int page;
        public int getPage() { return page; }
        public void setPage(int page) { this.page = page; }
    }

    @RestController
    static class DummyController {
        @org.springframework.web.bind.annotation.GetMapping("/query")
        public void query(@Valid Query query) {
        }

        @PostMapping("/conflict")
        public void conflict() {
            throw new DataIntegrityViolationException("could not execute statement",
                    new RuntimeException("Duplicate entry 'x' for key 'UK_secret_constraint' SQL [insert into tb_user]"));
        }

        @PostMapping("/conflict-input")
        public void conflictInput() {
            SQLException sql = new SQLException("Duplicate entry 'secret@example.com' for key 'uk_user_email'", "23000", 1062);
            throw new DataIntegrityViolationException("could not execute statement [Duplicate entry 'secret@example.com'] [insert into tb_user]",
                    new org.hibernate.exception.ConstraintViolationException("could not execute statement", sql,
                            "insert into tb_user (email) values ('secret@example.com')",
                            org.hibernate.exception.ConstraintViolationException.ConstraintKind.UNIQUE, "uk_user_email"));
        }

        @PostMapping("/optimistic")
        public void optimistic() {
            throw new ObjectOptimisticLockingFailureException("com.devterse.terselog.api.user.entity.User", 1L);
        }

        @PostMapping("/deadlock")
        public void deadlock() {
            throw new CannotAcquireLockException("could not execute statement",
                    new SQLException("Deadlock found when trying to get lock", "40001", 1213));
        }

        @PostMapping("/too-large")
        public void tooLarge() {
            throw new MaxUploadSizeExceededException(5 * 1024 * 1024);
        }

        @PostMapping("/not-multipart")
        public void notMultipart() {
            throw new MultipartException("Current request is not a multipart request");
        }

        @PostMapping("/jpa-1020")
        public void jpa1020() {
            throw new JpaSystemException(new RuntimeException("jpa", new SQLException("Record has changed since last read", "HY000", 1020)));
        }

        @PostMapping("/jpa-other")
        public void jpaOther() {
            throw new JpaSystemException(new RuntimeException("jpa", new SQLException("other", "HY000", 1213)));
        }

        @PostMapping("/boom")
        public void boom() {
            throw new IllegalStateException("secret-input-xyz");
        }

        @org.springframework.web.bind.annotation.GetMapping("/param")
        public void param(@org.springframework.web.bind.annotation.RequestParam("page") int page) {
        }

        @PostMapping("/not-multipart-secret")
        public void notMultipartSecret() {
            throw new MultipartException("secret-input-xyz", new IllegalArgumentException("secret-input-xyz"));
        }

        @PostMapping("/body")
        public void body(@RequestBody Body body) {
        }

        @PostMapping("/valid")
        public void valid(@Valid @RequestBody Body body) {
        }
    }

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new DummyController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator)
                .build();
    }

    @Test
    @DisplayName("DataIntegrityViolationException이면 409, 코드 1003이고 DB 상세는 노출하지 않는다")
    void dataIntegrityViolation_409() throws Exception {
        mockMvc.perform(post("/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("1003"))
                .andExpect(content().string(not(containsString("UK_secret_constraint"))))
                .andExpect(content().string(not(containsString("Duplicate"))))
                .andExpect(content().string(not(containsString("insert into"))));
    }

    @Test
    @DisplayName("제약 위반 로그에는 예외 클래스명·제약 이름·SQL 오류 코드만 남고 입력값·SQL은 남지 않는다")
    void dataIntegrityViolation_logHasNoInput(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        mockMvc.perform(post("/conflict-input")).andExpect(status().isConflict());

        org.assertj.core.api.Assertions.assertThat(output.getAll())
                .contains("uk_user_email", "1062")
                .doesNotContain("secret@example.com", "insert into", "Duplicate entry");
    }

    @Test
    @DisplayName("@Valid 검증 실패면 400, 코드 1001이고 ValidationError 목록을 반환한다")
    void validationFailure_400() throws Exception {
        mockMvc.perform(post("/valid").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"))
                .andExpect(jsonPath("$.data[0].field").value("name"))
                .andExpect(jsonPath("$.data[0].message").value("이름은 필수입니다"));
    }

    @Test
    @DisplayName("낙관적 락 실패면 409, 코드 1003이다")
    void optimisticLock_409() throws Exception {
        mockMvc.perform(post("/optimistic"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("1003"));
    }

    @Test
    @DisplayName("데드락·락 획득 실패면 409, 코드 1003이고 DB 상세는 노출하지 않는다")
    void pessimisticLock_409() throws Exception {
        mockMvc.perform(post("/deadlock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("1003"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Deadlock"))));
    }

    @Test
    @DisplayName("업로드 크기 초과면 413, 코드 i012이다")
    void maxUploadSize_413() throws Exception {
        mockMvc.perform(post("/too-large"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("i012"));
    }

    @Test
    @DisplayName("깨진 JSON이면 400, 코드 1000이고 로그에는 요청 본문 값이 남지 않는다")
    void malformedJson_400_noBodyInLog(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        mockMvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"SecretPassw0rd\", broken"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"))
                .andExpect(content().string(not(containsString("SecretPassw0rd"))));

        org.assertj.core.api.Assertions.assertThat(output.getAll())
                .contains("요청 본문을 읽을 수 없습니다")
                .doesNotContain("SecretPassw0rd");
    }

    @Test
    @DisplayName("multipart가 아닌 업로드 요청이면 400, 코드 1000이다")
    void multipart_400() throws Exception {
        mockMvc.perform(post("/not-multipart"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"));
    }

    @Test
    @DisplayName("원인이 MariaDB 1020인 JpaSystemException이면 409, 코드 1003이다")
    void jpaSystem_1020_409() throws Exception {
        mockMvc.perform(post("/jpa-1020"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("1003"));
    }

    @Test
    @DisplayName("그 밖의 JpaSystemException이면 500이다")
    void jpaSystem_other_500() throws Exception {
        mockMvc.perform(post("/jpa-other"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("2000"));
    }

    @Test
    @DisplayName("지원하지 않는 HTTP 메서드면 405, 본문 code 1004, status 405이다")
    void methodNotAllowed_405() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/valid"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Allow", org.hamcrest.Matchers.containsString("POST")))
                .andExpect(jsonPath("$.code").value("1004"))
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @DisplayName("지원하지 않는 Content-Type이면 415, 본문 code 1005, status 415이다")
    void unsupportedMediaType_415() throws Exception {
        mockMvc.perform(post("/valid").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("1005"))
                .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    @DisplayName("404 계열 ErrorResponse는 1002/404, 대응 코드가 없는 4xx는 1000/400으로 본문 status가 HTTP 상태와 일치한다")
    void errorResponse_mapping() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();

        var notFound = handler.handleException(new org.springframework.web.servlet.resource.NoResourceFoundException(
                org.springframework.http.HttpMethod.GET, "/nope", "/nope"));
        org.assertj.core.api.Assertions.assertThat(notFound.getStatusCode().value()).isEqualTo(404);
        org.assertj.core.api.Assertions.assertThat(notFound.getBody().getCode()).isEqualTo("1002");
        org.assertj.core.api.Assertions.assertThat(notFound.getBody().getStatus()).isEqualTo(404);

        var other = handler.handleException(new org.springframework.web.ErrorResponseException(
                org.springframework.http.HttpStatus.NOT_ACCEPTABLE));
        org.assertj.core.api.Assertions.assertThat(other.getStatusCode().value()).isEqualTo(400);
        org.assertj.core.api.Assertions.assertThat(other.getBody().getCode()).isEqualTo("1000");
        org.assertj.core.api.Assertions.assertThat(other.getBody().getStatus()).isEqualTo(400);

        var server = handler.handleException(new org.springframework.web.ErrorResponseException(
                org.springframework.http.HttpStatus.BAD_GATEWAY));
        org.assertj.core.api.Assertions.assertThat(server.getStatusCode().value()).isEqualTo(500);
        org.assertj.core.api.Assertions.assertThat(server.getBody().getCode()).isEqualTo("2000");
    }

    @Test
    @DisplayName("쿼리 파라미터 타입 변환 실패(?page=abc)면 400, 고정 메시지만 노출하고 클래스명은 없다")
    void bindingFailure_fixedMessage() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/query").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1001"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.data[0].field").value("page"))
                .andExpect(jsonPath("$.data[0].message").value(com.devterse.terselog.api.common.dto.ValidationError.BINDING_FAILURE_MESSAGE))
                .andExpect(content().string(not(containsString("java.lang"))))
                .andExpect(content().string(not(containsString("NumberFormatException"))));
    }

    // 로그 줄(첫 줄)만 추린다. 스택 트레이스에는 예외 메시지가 나올 수 있어 줄 단위로 검증한다
    private static String lineContaining(String all, String marker) {
        return java.util.Arrays.stream(all.split("\\R")).filter(l -> l.contains(marker)).findFirst().orElse("");
    }

    @Test
    @DisplayName("500은 코드 2000이고 로그 줄에 고정 문구와 클래스명만 있고 예외 메시지 원문은 없다")
    void unhandled_500_logLineHasNoMessage(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        mockMvc.perform(post("/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("2000"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(content().string(not(containsString("secret-input-xyz"))));

        String line = lineContaining(output.getAll(), "처리되지 않은 예외");
        org.assertj.core.api.Assertions.assertThat(line)
                .contains("[2000] 처리되지 않은 예외: java.lang.IllegalStateException")
                .doesNotContain("secret-input-xyz");
        org.assertj.core.api.Assertions.assertThat(output.getAll()).contains("IllegalStateException");   // 스택은 남는다
    }

    @Test
    @DisplayName("@RequestParam 타입 불일치는 400, 1000이고 로그에 파라미터 이름·기대 타입만 있고 입력값은 없다")
    void typeMismatch_logHasNoInput(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/param").param("page", "secret-input-xyz"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(content().string(not(containsString("secret-input-xyz"))));

        org.assertj.core.api.Assertions.assertThat(output.getAll())
                .contains("parameter=page")
                .doesNotContain("secret-input-xyz");
    }

    @Test
    @DisplayName("Multipart 오류 로그에는 원인 클래스명만 있고 메시지 원문은 없다")
    void multipart_logHasNoMessage(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        mockMvc.perform(post("/not-multipart-secret"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("1000"));

        org.assertj.core.api.Assertions.assertThat(output.getAll())
                .contains("IllegalArgumentException")
                .doesNotContain("secret-input-xyz");
    }
}
