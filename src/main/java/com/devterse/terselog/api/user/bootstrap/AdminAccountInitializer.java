package com.devterse.terselog.api.user.bootstrap;

import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.dto.request.UserJoin;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 기동 시 활성 관리자가 없으면 {@link AdminAccountProperties}(ADMIN_* 환경변수) 값으로 첫 관리자를 만든다.
 * <ul>
 *   <li>활성 관리자가 있으면 만들지 않는다(ADMIN_* 값이 있으면 무시하고 제거를 권한다).</li>
 *   <li>관리자가 없고 값도 모두 없으면 경고만 남기고 기동한다.</li>
 *   <li>값 일부 누락·형식 오류(회원가입 규칙 UserJoin)·같은 아이디·이메일·닉네임 회원 존재는 {@code app.admin.fail-on-invalid}가
 *       true면 기동 실패, false면 경고 후 관리자 없이 기동한다. 같은 아이디의 기존 회원을 관리자로 올리지 않는다.</li>
 * </ul>
 * 로그·예외에는 값(아이디·이메일·비밀번호)을 넣지 않고 환경변수 이름과 새 관리자 id만 남긴다.
 * 여러 인스턴스가 동시에 기동하면 한쪽의 저장이 유니크 제약으로 실패하므로, 트랜잭션 밖에서 잡아 관리자가 생겼는지 다시 확인한다.
 */
@Slf4j
@Component
public class AdminAccountInitializer implements ApplicationRunner {

    // UserJoin 필드 이름 → 환경변수 이름(검증 실패를 값 없이 알리기 위해)
    private static final Map<String, String> ENV_BY_FIELD = Map.of(
            "username", AdminAccountProperties.USERNAME_ENV,
            "email", AdminAccountProperties.EMAIL_ENV,
            "nickname", AdminAccountProperties.NICKNAME_ENV,
            "password", AdminAccountProperties.PASSWORD_ENV);

    private final AdminAccountProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;
    private final TransactionTemplate transactionTemplate;

    public AdminAccountInitializer(AdminAccountProperties properties, UserRepository userRepository,
                                   PasswordEncoder passwordEncoder, Validator validator,
                                   PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.validator = validator;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (activeAdminExists()) {
            if (properties.hasAnyValue()) {
                log.info("활성 관리자가 있어 ADMIN_* 설정을 무시합니다. 관리자 생성용 값(특히 ADMIN_PASSWORD)은 환경에서 제거하세요");
            }
            return;
        }
        if (!properties.hasAnyValue()) {
            log.warn("활성 관리자가 없습니다. 첫 관리자를 만들려면 ADMIN_USERNAME, ADMIN_EMAIL, ADMIN_NICKNAME, ADMIN_PASSWORD를 설정하고 다시 기동하세요");
            return;
        }
        if (!properties.hasAllValues()) {
            reject("관리자 설정 일부가 비어 있습니다: " + String.join(", ", properties.missingEnvNames()));
            return;
        }
        UserJoin request = UserJoin.builder()
                .username(properties.getUsername())
                .email(properties.getEmail())
                .nickname(properties.getNickname())
                .password(properties.getPassword())
                .build();
        List<String> invalid = invalidEnvNames(validator.validate(request));
        if (!invalid.isEmpty()) {
            reject("관리자 설정이 회원가입 규칙에 맞지 않습니다: " + String.join(", ", invalid));
            return;
        }
        createAdmin(request);
    }

    private void createAdmin(UserJoin request) {
        CreateResult result;
        try {
            result = transactionTemplate.execute(status -> createIfAbsent(request));
        } catch (DataIntegrityViolationException e) {
            // 다른 인스턴스가 같은 값으로 먼저 만들었을 수 있다. 롤백된 트랜잭션 밖에서 다시 확인한다
            if (activeAdminExists()) {
                log.info("다른 인스턴스가 관리자를 먼저 만들어 관리자 생성을 건너뜁니다");
                return;
            }
            reject("관리자 저장이 기존 회원과 충돌했습니다(아이디·이메일·닉네임 중복)");
            return;
        }
        if (result.conflicts() != null) {
            reject("관리자 설정이 기존 회원과 겹칩니다(기존 회원을 관리자로 올리지 않음): " + String.join(", ", result.conflicts()));
        } else if (result.userId() != null) {
            log.info("첫 관리자를 만들었습니다: userId={}. 관리자 생성용 값(특히 ADMIN_PASSWORD)은 환경에서 제거하세요", result.userId());
        }
    }

    // 트랜잭션 안에서 관리자 존재를 다시 확인하고, 겹치는 회원이 없으면 만든다
    private CreateResult createIfAbsent(UserJoin request) {
        if (activeAdminExists()) {
            log.info("다른 인스턴스가 관리자를 먼저 만들어 관리자 생성을 건너뜁니다");
            return new CreateResult(null, null);
        }
        List<String> conflicts = new ArrayList<>();
        if (userRepository.existsByUsername(request.getUsername())) {
            conflicts.add(AdminAccountProperties.USERNAME_ENV);
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            conflicts.add(AdminAccountProperties.EMAIL_ENV);
        }
        if (userRepository.existsByNickname(request.getNickname())) {
            conflicts.add(AdminAccountProperties.NICKNAME_ENV);
        }
        if (!conflicts.isEmpty()) {
            return new CreateResult(null, conflicts);
        }
        User admin = User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .nickname(request.getNickname())
                .password(passwordEncoder.encode(request.getPassword()))
                .roles(Set.of(Role.ADMIN))
                .emailVerified(true)   // 운영자가 환경변수로 직접 지정한 주소다
                .build();
        return new CreateResult(userRepository.saveAndFlush(admin).getId(), null);
    }

    private boolean activeAdminExists() {
        return userRepository.existsByRolesContainingAndDeletedFalse(Role.ADMIN);
    }

    // 검증 실패 필드를 환경변수 이름으로 바꾼다(입력값과 검증 메시지는 넣지 않는다)
    private static List<String> invalidEnvNames(Set<ConstraintViolation<UserJoin>> violations) {
        return violations.stream()
                .map(violation -> ENV_BY_FIELD.getOrDefault(violation.getPropertyPath().toString(), violation.getPropertyPath().toString()))
                .distinct()
                .sorted()
                .toList();
    }

    private void reject(String reason) {
        if (properties.isFailOnInvalid()) {
            throw new IllegalStateException(reason);
        }
        log.warn("{}. 관리자를 만들지 않고 기동합니다", reason);
    }

    /** 새 관리자 id(만들었을 때) 또는 겹친 환경변수 이름(겹쳤을 때). 둘 다 null이면 다른 인스턴스가 먼저 만들어 건너뛴 경우 */
    private record CreateResult(Long userId, List<String> conflicts) {
    }
}
