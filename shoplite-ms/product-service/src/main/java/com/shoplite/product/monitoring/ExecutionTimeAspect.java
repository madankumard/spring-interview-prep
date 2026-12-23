package com.shoplite.product.monitoring;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Aspect
@Component
@Order(1)
public class ExecutionTimeAspect {

    private static final Logger log = LoggerFactory.getLogger(ExecutionTimeAspect.class);

    private final MeterRegistry meterRegistry;
    public ExecutionTimeAspect(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Pointcut("within(com.shoplite..*)")
    void isShopLite(){
    }

    @Around("isShopLite() && @annotation(logExecutionTime)")
    public Object time(ProceedingJoinPoint joinPoint, LogExecutionTime logExecutionTime) throws Throwable {
        long start = System.nanoTime();
        String outcome = "success";
        try{
            return joinPoint.proceed();
        }catch (Throwable ex){
            outcome = "error";
            throw ex;
        }finally {
            long nanos = System.nanoTime() - start;
            long ms = TimeUnit.NANOSECONDS.toMillis(nanos);
            String className = joinPoint.getSignature().getDeclaringType().getSimpleName();
            String method = joinPoint.getSignature().getName();

            Timer.builder("shoplite.method.execution")
                    .description("Execution time of methods annotated with @LogExecutionTime")
                    .tag("class", className)
                    .tag("method", method)
                    .tag("outcome", outcome)
                    .register(meterRegistry)
                    .record(nanos, TimeUnit.NANOSECONDS);

            if (ms > logExecutionTime.warnAboveMs()) {
                log.warn("SLOW {}.{} took {} ms (threshold {} ms, outcome={})",
                        className, method, ms, logExecutionTime.warnAboveMs(), outcome);
            } else {
                log.debug("{}.{} took {} ms (outcome={})", className, method, ms, outcome);
            }
        }
    }
}
