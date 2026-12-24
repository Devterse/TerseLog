package com.devterse.terselog.api.config;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QueryDslConfig {

    // 생성자 주입(EntityManager 빈)이 아니라 @PersistenceContext로 받는다. #44 당시 실제 서버 기동 때 필터 등록 빈(JWT 필터의
    // FilterRegistrationBean, ServletContextInitializer. 지금은 필터를 빈으로 두지 않아 없다)이 일반 빈보다 먼저 만들어지며 UserRepository → UserRepositoryImpl(JPAQueryFactory)까지
    // 끌려 나왔는데, 그때는 EntityManager 빈이 아직 없어 기동이 실패했다(MOCK 환경 @SpringBootTest는 통과). @PersistenceContext는 EntityManagerFactory에서
    // 공유 EntityManager를 직접 만들어, 다른 필터 등록 빈이 같은 경로를 끌어와도 기동 순서에 영향받지 않는다
    @PersistenceContext
    private EntityManager em;

    @Bean
    public JPAQueryFactory jpaQueryFactory() {
        return new JPAQueryFactory(em);
    }
}
