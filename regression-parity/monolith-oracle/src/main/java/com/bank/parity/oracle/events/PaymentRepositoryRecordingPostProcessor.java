package com.bank.parity.oracle.events;

import com.bank.payment.domain.Payment;
import com.bank.payment.domain.PaymentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/**
 * The payment context's own in-memory adapter ({@code InMemoryPaymentRepositoryAdapter}) is monolith code
 * and stays untouched. With the parity recorder on, it is wrapped in a JDK proxy of {@link PaymentRepository}
 * whose {@code save} hands the saved aggregate's event list to the recorder as basis {@code registered}
 * (the monolith publishes and clears nothing for payments, F7). Every other method passes through.
 */
@Configuration
@ConditionalOnProperty(prefix = "oracle.parity-endpoints", name = "enabled", havingValue = "true")
public class PaymentRepositoryRecordingPostProcessor {

    static final String AGGREGATE_TYPE = "Payment";

    /** Static: a BeanPostProcessor must not pull its configuration class into early initialisation. */
    @Bean
    static BeanPostProcessor paymentRepositoryRecorder(ObjectProvider<OracleEventRecorder> recorder) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!(bean instanceof PaymentRepository target)) {
                    return bean;
                }
                return Proxy.newProxyInstance(PaymentRepository.class.getClassLoader(),
                        new Class<?>[]{PaymentRepository.class}, (proxy, method, args) -> {
                            try {
                                Object result = method.invoke(target, args);
                                if ("save".equals(method.getName()) && result instanceof Payment saved) {
                                    recorder.ifAvailable(r -> r.recordRegistered(AGGREGATE_TYPE,
                                            saved.getId().getValue(), saved.getDomainEvents()));
                                }
                                return result;
                            } catch (InvocationTargetException e) {
                                throw e.getCause();
                            }
                        });
            }
        };
    }
}
