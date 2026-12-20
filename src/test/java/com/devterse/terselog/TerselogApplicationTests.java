package com.devterse.terselog;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 실제 내장 서버(RANDOM_PORT)로 기동한다. 기본 MOCK 환경은 서블릿 컨테이너를 띄우지 않아, 보안 필터 체인이 먼저 만들어지는
 * 실제 기동 순서의 빈 생성 문제를 잡지 못한다(#44: UserRepositoryImpl → QueryDslConfig의 EntityManager 주입 실패가
 * 전체 테스트를 통과한 채 main에 들어갔다).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TerselogApplicationTests {

    @Test
    @DisplayName("실제 내장 서버로 MariaDB·Redis와 함께 정상 기동한다")
    void contextLoads() {
    }

}
