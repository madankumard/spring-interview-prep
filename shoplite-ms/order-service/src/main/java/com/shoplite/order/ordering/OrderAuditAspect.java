package com.shoplite.order.ordering;

import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Aspect
@Component
@Order(2)
public class OrderAuditAspect {

    private static final Logger log = LoggerFactory.getLogger(OrderAuditAspect.class);

    @Pointcut("execution(* com.shoplite.order.ordering.OrderPlacementSaga.placeOrder(..))")
    void placeOrder() {
    }

    @Pointcut("execution(* com.shoplite.order.payment.PaymentGateway.charge(..))")
    void paymentCharge() {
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

    @AfterReturning(pointcut = "paymentCharge()", returning = "receipt")
    public void auditCharge(JoinPoint joinPoint, String receipt) {
        log.info("AUDIT charge via {}: {}",
                joinPoint.getTarget().getClass().getSimpleName(), receipt);
    }

    @AfterThrowing(pointcut = "placeOrder()", throwing = "ex")
    public void auditFailure(JoinPoint joinPoint, Exception ex) {
        log.warn("AUDIT {} failed: {} - {}",
                joinPoint.getSignature().toShortString(),
                ex.getClass().getSimpleName(), ex.getMessage());
    }

    @After("placeOrder()")
    public void auditDone(JoinPoint joinPoint) {
        log.info("AUDIT {} finished", joinPoint.getSignature().toShortString());
    }
}