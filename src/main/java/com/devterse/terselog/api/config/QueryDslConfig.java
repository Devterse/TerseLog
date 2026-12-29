package com.devterse.terselog.api.config;

import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class QueryDslConfig {

    // 생성자로 EntityManager 빈을 받지 않는다. 서블릿 필터 등록 빈이 리포지토리를 끌어오면 EntityManager 빈보다 먼저 만들어져
    // 실제 서버 기동이 실패한다(MOCK 환경 @SpringBootTest는 통과해 놓치기 쉽다). @PersistenceContext는 그 순서에 영향받지 않는다
    @PersistenceContext
    private EntityManager em;

    @Bean
    public JPAQueryFactory jpaQueryFactory() {
        return new JPAQueryFactory(em);
    }
}
