package com.devterse.terselog.api.config;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QueryDslConfig {

    // 생성자 주입(EntityManager 빈)이 아니라 @PersistenceContext로 받는다. 실제 서버 기동 때는 필터 등록 빈(SecurityConfig의
    // jwtAuthenticationFilterRegistration, ServletContextInitializer)이 일반 빈보다 먼저 만들어지며 UserRepository → UserRepositoryImpl(JPAQueryFactory)까지 끌려 나오는데, 그때는 EntityManager 빈이 아직 없어
    // 기동이 실패했다(#44, MOCK 환경 @SpringBootTest는 통과). @PersistenceContext는 EntityManagerFactory에서 공유 EntityManager를 직접 만든다
    @PersistenceContext
    private EntityManager em;

    @Bean
    public JPAQueryFactory jpaQueryFactory() {
        return new JPAQueryFactory(em);
    }
}
