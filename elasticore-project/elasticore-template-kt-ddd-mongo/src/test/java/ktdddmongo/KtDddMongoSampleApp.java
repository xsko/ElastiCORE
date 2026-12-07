package ktdddmongo;

import io.elasticore.sample.ktdddmongo.shop.domain.event.OrderCancelledEvent;
import io.elasticore.springboot3.outbox.OutboxEnvelope;
import io.elasticore.springboot3.outbox.OutboxPublisher;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.data.mongodb.repository.config.EnableMongoRepositories;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Boot configuration for the tests: the generated shop and billing over
 * MongoDB, a publisher the outbox relay sends to, and a listener a test arms
 * to refuse a commit after the outbox has recorded an event.
 */
@SpringBootApplication(scanBasePackages = {"io.elasticore.sample.ktdddmongo", "ktdddmongo"})
@EnableMongoRepositories(basePackages = "io.elasticore.sample.ktdddmongo")
public class KtDddMongoSampleApp {

    /** What the outbox relay sent, in order. */
    public static class SentMessages implements OutboxPublisher {
        public final List<OutboxEnvelope> sent = new CopyOnWriteArrayList<OutboxEnvelope>();

        @Override
        public void publish(OutboxEnvelope envelope) {
            sent.add(envelope);
        }
    }

    @Bean
    public SentMessages sentMessages() {
        return new SentMessages();
    }

    /**
     * Refuses the commit of a transaction that cancelled an order, while armed - after the
     * outbox recorded what was raised before the cancellation.
     */
    @Component
    public static class CommitRefuser {
        public static volatile boolean armed;

        @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
        public void on(OrderCancelledEvent event) {
            if (armed) throw new IllegalStateException("refused at commit: " + event.getOrderId());
        }
    }
}
