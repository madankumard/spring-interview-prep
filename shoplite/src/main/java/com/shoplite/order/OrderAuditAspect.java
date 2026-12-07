package com.shoplite.order;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class OrderAuditAspect {

    private static final Logger log = LoggerFactory.getLogger(OrderAuditAspect.class);

    @Pointcut("execution(* com.shoplite.order.OrderService.placeOrder(..))")
    void placeOrder() {
    }

    @Before("placeOrder() && args(request)")
    public void auditAttempt(JoinPoint joinPoint, PlaceOrderRequest request) {
        log.info("AUDIT {} attempt: customer={}, lines={}",
                joinPoint.getSignature().toShortString(),
                request.customerEmail(), request.items().size());
    }

    @AfterReturning(pointcut = "placeOrder()", returning = "order")
    public void auditSuccess(OrderResponse order) {
        log.info("AUDIT order {} placed: customer={}, total={}, status={}",
                order.id(), order.customerEmail(), order.total(), order.status());
    }

    @AfterThrowing(pointcut = "placeOrder()", throwing = "ex")
    public void auditFailure(JoinPoint joinPoint,Exception ex) {
        log.warn("AUDIT {} failed: {} - {}",
                joinPoint.getSignature().toShortString(),
                ex.getClass().getSimpleName(), ex.getMessage());
    }

    @After("placeOrder()")
    public void auditDone(JoinPoint joinPoint) {
        log.info("AUDIT {} finished", joinPoint.getSignature().toShortString());
    }
}
