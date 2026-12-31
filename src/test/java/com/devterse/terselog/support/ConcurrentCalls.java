package com.devterse.terselog.support;

import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.user.constants.Role;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** 동시성 테스트용 실행 헬퍼. 요청마다 스레드 하나로 로그인한 뒤, 모두 준비되면 한꺼번에 출발시킨다. */
public final class ConcurrentCalls {

    /** {@link #runForCodes}에서 성공한 요청의 결과 */
    public static final String OK = "OK";

    private static final long READY_TIMEOUT_SECONDS = 10;
    private static final long RESULT_TIMEOUT_SECONDS = 60;

    private ConcurrentCalls() {
    }

    /** 요청 하나: 로그인 회원 id·역할과 실행할 작업 */
    public record Call(Long userId, Role role, Runnable action) {
    }

    /** 요청 순서대로 던진 예외를 돌려준다(성공이면 null). 데드락·무한 대기면 TimeoutException으로 실패한다. */
    public static List<Throwable> run(List<Call> calls) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            CountDownLatch ready = new CountDownLatch(calls.size());
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Throwable>> futures = new ArrayList<>();
            for (Call call : calls) {
                futures.add(pool.submit(() -> execute(call, ready, start)));
            }
            if (!ready.await(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("모든 스레드가 준비되지 않아 동시에 출발시킬 수 없다");
            }
            start.countDown();
            List<Throwable> results = new ArrayList<>();
            for (Future<Throwable> future : futures) {
                results.add(future.get(RESULT_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    /** {@link #run}의 결과를 "OK", 응답 코드(a013 등), 또는 "OTHER:예외클래스:메시지"로 바꿔 돌려준다. */
    public static List<String> runForCodes(List<Call> calls) throws Exception {
        return run(calls).stream().map(ConcurrentCalls::toCode).toList();
    }

    private static Throwable execute(Call call, CountDownLatch ready, CountDownLatch start) {
        try {
            TestAuth.login(call.userId(), call.role());   // SecurityContext는 스레드마다 따로다
            ready.countDown();
            start.await();
            call.action().run();
            return null;
        } catch (Throwable t) {
            return t;
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String toCode(Throwable error) {
        if (error == null) {
            return OK;
        }
        if (error instanceof CustomException e) {
            return e.getCodeData().getCode();
        }
        return "OTHER:" + error.getClass().getName() + ":" + error.getMessage();
    }
}
